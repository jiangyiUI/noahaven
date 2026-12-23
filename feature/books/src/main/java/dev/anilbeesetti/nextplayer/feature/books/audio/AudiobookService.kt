package dev.anilbeesetti.nextplayer.feature.books.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.anilbeesetti.nextplayer.core.ui.R as CoreUiR
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenComponent
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenPreparePhase
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 听书后台播放服务：
 * - mediaPlayback 类型前台服务 + MediaStyle 通知（关联进程内 [MediaSession]），
 *   与音乐播放一样被系统媒体会话收集：控制中心媒体卡片、锁屏、蓝牙耳机 / 车机按键均可控制；
 * - 播放期间持有 PARTIAL_WAKE_LOCK，熄屏后 CPU 不休眠，朗读继续；
 * - 请求音频焦点：视频 / 音乐开始播放会抢走焦点，永久丢失时按需求直接结束听书，
 *   瞬时丢失（导航提示等）暂停，焦点回来后恢复；
 * - 耳机拔出（ACTION_AUDIO_BECOMING_NOISY）自动暂停。
 *
 * 播放本身由进程级 [AudiobookController] + AudioTrack 完成，本服务只做保活、系统媒体集成。
 */
class AudiobookService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var wakeLock: PowerManager.WakeLock? = null
    private var noisyReceiver: BroadcastReceiver? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var focusListener: AudioManager.OnAudioFocusChangeListener? = null

    // 系统媒体会话：控制中心 / 锁屏 / 蓝牙媒体卡片的数据源。
    private var mediaSession: MediaSession? = null

    // 书籍封面解码缓存（按 文件路径 + 修改时间 失效），避免朗读句高频更新时重复解码。
    private var coverBitmap: Bitmap? = null
    private var coverCacheKey: String? = null
    private var metadataKey: String? = null

    // 因瞬时焦点丢失而暂停：焦点恢复时只恢复这种暂停，不恢复用户手动暂停。
    private var pausedByTransientFocus = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // 系统在进程重建后直接拉起服务时，单例可能尚未初始化，这里兜底。
        AudiobookSession.init(applicationContext)
        createChannel()
        // 先创建并激活媒体会话，首条通知就能关联其 token，系统媒体卡片立即出现。
        val session = ensureMediaSession()
        val initialState = AudiobookSession.state.value
        updatePlaybackState(initialState)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(initialState, session.sessionToken),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            },
        )
        registerNoisyReceiver()
        requestAudioFocus()

        serviceScope.launch {
            AudiobookSession.state.collectLatest { state ->
                if (state.sessionActive) {
                    // 封面解码放 IO，避免朗读状态高频刷新时阻塞主线程。
                    val cover = withContext(Dispatchers.IO) { loadCoverBitmap() }
                    updateMetadata(cover)
                    updatePlaybackState(state)
                    val manager = getSystemService(NotificationManager::class.java)
                    manager?.notify(
                        NOTIFICATION_ID,
                        buildNotification(state, mediaSession?.sessionToken),
                    )
                    updateWakeLock(state.isPlaying)
                } else {
                    // 用户停止 / 全书读完：注销媒体会话、撤掉通知并结束服务。
                    mediaSession?.isActive = false
                    releaseWakeLock()
                    abandonAudioFocus()
                    ServiceCompat.stopForeground(
                        this@AudiobookService,
                        ServiceCompat.STOP_FOREGROUND_REMOVE,
                    )
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 任何 action 入口都保证先进入前台（startForegroundService 的 5s 约束）。
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(AudiobookSession.state.value, mediaSession?.sessionToken),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                },
            )
        }
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> AudiobookSession.controller.togglePlay()
            ACTION_PREVIOUS -> AudiobookSession.controller.seekPreviousChunk()
            ACTION_NEXT -> AudiobookSession.controller.seekNextChunk()
            ACTION_STOP -> AudiobookSession.controller.stop()
            else -> Unit
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { noisyReceiver?.let { unregisterReceiver(it) } }
        noisyReceiver = null
        releaseWakeLock()
        abandonAudioFocus()
        mediaSession?.run {
            isActive = false
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    // ---------------- 通知栏 ----------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "听书朗读播放控制"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(state: AudiobookState, token: MediaSession.Token?): Notification {
        val meta = AudiobookSession.meta
        val title = meta?.title?.takeIf { it.isNotBlank() } ?: "听书"
        val statusText = when {
            state.chunkText.isNotBlank() -> state.chunkText
            state.isPlaying -> "正在朗读"
            state.isPaused -> "已暂停"
            // Qwen 旁路引擎的下载 / 校验 / 解压 / 加载进度独立于 Kokoro ModelStatus，
            // 同样必须先于通用「正在准备语音…」展示具体阶段与百分比。
            state.qwenStatus is QwenStatus.Preparing -> qwenStatusText(state.qwenStatus)
            // 下载 / 校验 / 解压 / 引擎加载期间 isPreparing 也为 true，
            // 必须先于通用「正在准备语音…」判断，通知才能展示具体阶段与百分比。
            state.modelStatus is ModelStatus.Downloading ->
                state.modelStatus.stage.shortStatus(state.modelStatus.percent)
            state.isPreparing -> "正在准备语音…"
            else -> "听书"
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder
            .setSmallIcon(CoreUiR.drawable.ic_headset)
            .setContentTitle(title)
            .setContentText(statusText)
            .setOngoing(state.isPlaying || state.isPreparing)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(buildOpenAppIntent())
            // 关键：MediaStyle 关联媒体会话 token，通知被系统识别为媒体通知，
            // 同时该会话成为控制中心 / 锁屏系统媒体卡片（与音乐卡片同一套机制）的数据源。
            .setStyle(
                Notification.MediaStyle().apply {
                    if (token != null) setMediaSession(token)
                    // 紧凑视图显示 上一句 / 播放暂停 / 下一句，和音乐媒体卡片按钮排布一致。
                    setShowActionsInCompactView(0, 1, 2)
                },
            )

        // 添加顺序即紧凑视图索引：上一句(0)、播放/暂停(1)、下一句(2)、停止(3)。
        addNotificationAction(
            builder,
            CoreUiR.drawable.ic_skip_prev,
            "上一句",
            ACTION_PREVIOUS,
            REQUEST_PREVIOUS,
        )
        addNotificationAction(
            builder,
            if (state.isPlaying) CoreUiR.drawable.ic_pause else CoreUiR.drawable.ic_play,
            if (state.isPlaying) "暂停" else "播放",
            ACTION_PLAY_PAUSE,
            REQUEST_PLAY_PAUSE,
        )
        addNotificationAction(
            builder,
            CoreUiR.drawable.ic_skip_next,
            "下一句",
            ACTION_NEXT,
            REQUEST_NEXT,
        )
        addNotificationAction(
            builder,
            CoreUiR.drawable.ic_close,
            "停止",
            ACTION_STOP,
            REQUEST_STOP,
        )
        return builder.build()
    }

    /** Qwen 准备阶段在通知栏 / 系统媒体卡片上的短状态文案。 */
    private fun qwenStatusText(status: QwenStatus.Preparing): String {
        val componentLabel = when (status.component) {
            QwenComponent.BRIDGE -> "运行桥接"
            QwenComponent.TALKER -> "主语音模型"
            QwenComponent.CODEC -> "音频编解码器"
        }
        return when (status.phase) {
            QwenPreparePhase.DOWNLOAD -> "Qwen3 下载 · $componentLabel ${status.percent}%"
            QwenPreparePhase.VERIFY -> "正在校验 Qwen3 组件（$componentLabel）…"
            QwenPreparePhase.EXTRACT -> "正在解压 Qwen3 运行桥接…"
            QwenPreparePhase.LOAD -> "正在加载 Qwen3 引擎，首次可能较久…"
        }
    }

    private fun addNotificationAction(
        builder: Notification.Builder,
        iconRes: Int,
        title: String,
        action: String,
        requestCode: Int,
    ) {
        // minSdk 24，Notification.Action.Builder + Icon 均为 API 23+，可直接使用。
        val mediaAction = Notification.Action.Builder(
            Icon.createWithResource(this, iconRes),
            title,
            buildServiceIntent(action, requestCode),
        ).build()
        builder.addAction(mediaAction)
    }

    // ---------------- 系统媒体会话（控制中心 / 锁屏 / 蓝牙 / 车机） ----------------

    private fun ensureMediaSession(): MediaSession {
        mediaSession?.let { return it }
        val session = MediaSession(this, SESSION_TAG).apply {
            @Suppress("DEPRECATION")
            setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
            )
            // 系统媒体卡片、蓝牙耳机 / 车机 / 锁屏的按键回调，统一转发给听书控制器。
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    AudiobookSession.controller.resume()
                }

                override fun onPause() {
                    AudiobookSession.controller.pause()
                }

                override fun onSkipToPrevious() {
                    AudiobookSession.controller.seekPreviousChunk()
                }

                override fun onSkipToNext() {
                    AudiobookSession.controller.seekNextChunk()
                }

                override fun onStop() {
                    AudiobookSession.controller.stop()
                }
            })
            // 点击系统媒体卡片本体打开 App。
            setSessionActivity(buildOpenAppIntent())
            isActive = true
        }
        mediaSession = session
        return session
    }

    private fun updatePlaybackState(state: AudiobookState) {
        val session = mediaSession ?: return
        val sessionState = when {
            state.isPlaying -> PlaybackState.STATE_PLAYING
            state.isPaused -> PlaybackState.STATE_PAUSED
            state.isPreparing ||
                state.modelStatus is ModelStatus.Downloading ||
                state.qwenStatus is QwenStatus.Preparing ->
                PlaybackState.STATE_BUFFERING
            else -> PlaybackState.STATE_NONE
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_STOP
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                // 听书是实时语音流，没有可拖动的音轨进度，位置传 UNKNOWN。
                .setState(
                    sessionState,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (state.isPlaying) 1f else 0f,
                )
                .build(),
        )
    }

    private fun updateMetadata(cover: Bitmap?) {
        val session = mediaSession ?: return
        val meta = AudiobookSession.meta
        val title = meta?.title?.takeIf { it.isNotBlank() } ?: "听书"
        val artist = meta?.author?.takeIf { it.isNotBlank() } ?: "听书朗读"
        val coverPath = meta?.coverFile?.absolutePath
        val coverModified = meta?.coverFile?.lastModified() ?: 0L
        // 书名 / 作者 / 封面不变时不重复 setMetadata（朗读句刷新频率高）。
        val key = "$title|$artist|$coverPath|$coverModified|${cover != null}"
        if (key == metadataKey) return
        metadataKey = key

        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, title)
            .putString(MediaMetadata.METADATA_KEY_AUTHOR, artist)
        if (cover != null) {
            builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
            builder.putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, cover)
        }
        session.setMetadata(builder.build())
    }

    /** 采样解码书籍封面到最大边 [COVER_MAX_PX]，避免原图过大占用媒体会话 / 通知内存。 */
    private fun loadCoverBitmap(): Bitmap? {
        val file = AudiobookSession.meta?.coverFile?.takeIf { it.exists() }
        if (file == null) {
            coverBitmap = null
            coverCacheKey = null
            return null
        }
        val key = "${file.absolutePath}:${file.lastModified()}"
        if (key == coverCacheKey) return coverBitmap
        val decoded = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            var largest = maxOf(bounds.outWidth, bounds.outHeight)
            while (largest / sample > COVER_MAX_PX) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()
        coverCacheKey = key
        coverBitmap = decoded
        return decoded
    }

    private fun buildServiceIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, AudiobookService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildOpenAppIntent(): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // ---------------- 熄屏保活 ----------------

    private fun updateWakeLock(playing: Boolean) {
        runCatching {
            if (playing) {
                val lock = wakeLock ?: run {
                    val powerManager = getSystemService(POWER_SERVICE) as PowerManager
                    powerManager.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        WAKE_LOCK_TAG,
                    ).apply { setReferenceCounted(false) }.also { wakeLock = it }
                }
                // 不带超时获取：长时朗读（>1 小时）不会被系统自动释放；
                // 暂停 / 停止 / onDestroy 都会显式 release，服务销毁路径无泄漏。
                if (!lock.isHeld) lock.acquire()
            } else {
                wakeLock?.let { if (it.isHeld) it.release() }
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
    }

    // ---------------- 音频焦点 / 耳机拔出 ----------------

    private fun requestAudioFocus() {
        val manager = getSystemService(AudioManager::class.java) ?: return
        audioManager = manager
        val listener = AudioManager.OnAudioFocusChangeListener { focusChange ->
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    // 音乐 / 视频等其他播放器长期占用焦点：按互斥要求直接结束听书。
                    pausedByTransientFocus = false
                    AudiobookSession.controller.stop()
                }

                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (AudiobookSession.state.value.isPlaying) {
                        pausedByTransientFocus = true
                        AudiobookSession.controller.pause()
                    }
                }

                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (pausedByTransientFocus) {
                        pausedByTransientFocus = false
                        AudiobookSession.controller.resume()
                    }
                }

                else -> Unit
            }
        }
        focusListener = listener

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(listener)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                listener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            )
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        val listener = focusListener
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            } else if (listener != null) {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(listener)
            }
        }
        focusRequest = null
        focusListener = null
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    AudiobookSession.controller.pause()
                }
            }
        }
        noisyReceiver = receiver
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    companion object {
        const val ACTION_START = "dev.anilbeesetti.nextplayer.audiobook.START"
        const val ACTION_PLAY_PAUSE = "dev.anilbeesetti.nextplayer.audiobook.PLAY_PAUSE"
        const val ACTION_PREVIOUS = "dev.anilbeesetti.nextplayer.audiobook.PREVIOUS"
        const val ACTION_NEXT = "dev.anilbeesetti.nextplayer.audiobook.NEXT"
        const val ACTION_STOP = "dev.anilbeesetti.nextplayer.audiobook.STOP"

        private const val CHANNEL_ID = "audiobook_playback"
        private const val CHANNEL_NAME = "听书播放"
        private const val NOTIFICATION_ID = 41028

        private const val SESSION_TAG = "NextPlayerAudiobook"
        private const val COVER_MAX_PX = 512

        private const val REQUEST_PLAY_PAUSE = 1001
        private const val REQUEST_PREVIOUS = 1002
        private const val REQUEST_NEXT = 1003
        private const val REQUEST_STOP = 1004
        private const val REQUEST_OPEN_APP = 1005

        private const val WAKE_LOCK_TAG = "NextPlayer:AudiobookPlayback"
    }
}
