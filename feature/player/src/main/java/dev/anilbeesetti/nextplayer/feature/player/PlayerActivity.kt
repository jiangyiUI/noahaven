package dev.anilbeesetti.nextplayer.feature.player

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.FileProvider
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.anilbeesetti.nextplayer.core.common.extensions.getInitialDirectoryUri
import dev.anilbeesetti.nextplayer.core.common.extensions.getMediaContentUri
import dev.anilbeesetti.nextplayer.core.common.service.registerForSuspendActivityResult
import dev.anilbeesetti.nextplayer.core.data.repository.PlaylistRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.ui.R as coreUiR
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.feature.player.R
import dev.anilbeesetti.nextplayer.feature.player.extensions.OpenDocumentAtInitialUri
import dev.anilbeesetti.nextplayer.feature.player.extensions.OpenMultipleDocumentsAtInitialUri
import dev.anilbeesetti.nextplayer.feature.player.extensions.uriToSubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderMode
import dev.anilbeesetti.nextplayer.feature.player.service.CustomCommands
import dev.anilbeesetti.nextplayer.feature.player.service.MusicPlaybackSession
import dev.anilbeesetti.nextplayer.feature.player.service.PlayerService
import dev.anilbeesetti.nextplayer.feature.player.service.addAudioTrack
import dev.anilbeesetti.nextplayer.feature.player.service.addSubtitleTrack
import dev.anilbeesetti.nextplayer.feature.player.service.decoderServiceState
import dev.anilbeesetti.nextplayer.feature.player.service.retainPlaybackUriPermissions
import dev.anilbeesetti.nextplayer.feature.player.service.setAudioDecoderMode
import dev.anilbeesetti.nextplayer.feature.player.service.setHdrEnabled
import dev.anilbeesetti.nextplayer.feature.player.service.setVideoDecoderMode
import dev.anilbeesetti.nextplayer.feature.player.service.startBackgroundPlayback
import dev.anilbeesetti.nextplayer.feature.player.service.stopPlayerSession
import dev.anilbeesetti.nextplayer.feature.player.service.tryDecoderFallback
import dev.anilbeesetti.nextplayer.feature.player.state.rememberMediaController
import dev.anilbeesetti.nextplayer.feature.player.subtitles.DualSubtitleFiles
import dev.anilbeesetti.nextplayer.feature.player.utils.PlayerApi
import dev.anilbeesetti.nextplayer.feature.player.utils.PlaylistPlaybackContract
import dev.anilbeesetti.nextplayer.feature.player.utils.toMediaQueue
import java.nio.charset.Charset
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf

private const val MUSIC_CORNER_RADIUS_DP = 36f
private const val MUSIC_TRANSITION_DURATION_MILLIS = 300L

internal fun shouldResumeExistingPlayback(
    returningFromBackground: Boolean,
    isRequestedUriCurrent: Boolean,
    hasExplicitPlaylist: Boolean,
    hasNextMediaItem: Boolean,
): Boolean = returningFromBackground ||
    (isRequestedUriCurrent && !hasExplicitPlaylist && hasNextMediaItem)

/**
 * 媒体通知点击使用不带 data/type 的 sessionActivity 唤起播放页；
 * 若当前仍在播放音乐，补回音频模式标记，避免落进视频播放器界面。
 */
internal fun resolvePlayerLaunchIntent(
    intent: Intent,
    hasActiveMusicSession: Boolean,
): Intent {
    if (intent.data != null || !hasActiveMusicSession) return intent
    val request = PlayerApi(intent)
    if (request.launchInBackground || request.audioOnly) return intent
    return Intent(intent).apply {
        setType("audio/*")
        putExtra(PlayerApi.API_MINIMIZE_ON_NAVIGATE_UP, true)
    }
}

@SuppressLint("UnsafeOptInUsageError")
class PlayerActivity : ComponentActivity() {

    private val playlistRepository: PlaylistRepository by inject()
    private val preferencesRepository: PreferencesRepository by inject()

    private val viewModel: PlayerViewModel by viewModel { parametersOf(playerOutput()) }
    val playerPreferences get() = viewModel.state.value.playerPreferences

    private val onWindowAttributesChangedListener =
        CopyOnWriteArrayList<Consumer<WindowManager.LayoutParams?>>()

    private var isPlaybackFinished = false
    private var currentSubtitleScaleMediaId: String? = null
    private var hasPlaybackStarted = false
    private var playbackFailed = false
    private var lastDuration = C.TIME_UNSET
    private var lastPosition = C.TIME_UNSET
    private var lastMediaUri: Uri? = null
    private var lastDecoder: DecoderMode? = null
    private var playInBackground: Boolean = false
    private var isIntentNew: Boolean = true
    private var backgroundLaunchAccepted = false
    private var activityCreated = false
    private var backgroundControllerFuture: ListenableFuture<MediaController>? = null
    private var cornerAnimator: ValueAnimator? = null
    private var playerCornerRadius = 0f

    private var mediaController by mutableStateOf<MediaController?>(null)
    private var playerApi by mutableStateOf(PlayerApi(Intent()))
    private var playbackRequestJob: Job? = null
    private var pendingGrantItems: List<MediaItem> = emptyList()
    private val playbackStateListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // setData 会清空 type，用 setDataAndType 保留音频模式标记
            intent.setDataAndType(
                mediaItem?.localConfiguration?.uri,
                intent.type,
            )
            isPlaybackFinished = false
            playbackFailed = false

            // 同一视频因添加字幕而重建 MediaItem 时保留缩放；切换到其他视频才恢复默认。
            val mediaId = mediaItem?.mediaId ?: return
            if (mediaId == currentSubtitleScaleMediaId) return
            currentSubtitleScaleMediaId = mediaId
            viewModel.onAction(
                PlayerAction.SetSubtitleScalePercent(
                    DEFAULT_SESSION_SUBTITLE_SCALE_PERCENT,
                ),
            )
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateKeepScreenOnFlag()
        }

        override fun onPlayerError(error: PlaybackException) {
            playbackFailed = true
            if (playerApi.suppressErrorMessage) {
                val controller = mediaController ?: return
                if (controller.hasNextMediaItem()) {
                    controller.seekToNextMediaItem()
                    controller.prepare()
                } else {
                    finishAndStopPlayerSession()
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                hasPlaybackStarted = true
                if (pendingGrantItems.isNotEmpty()) {
                    runCatching {
                        retainPlaybackUriPermissions(
                            intent,
                            pendingGrantItems,
                        )
                    }
                        .onSuccess { pendingGrantItems = emptyList() }
                        .onFailure {
                            Log.w(
                                "PlayerActivity",
                                "Unable to retain playback URI permissions",
                                it,
                            )
                        }
                }
            }
            if (playbackState == Player.STATE_ENDED) {
                isPlaybackFinished = mediaController?.playbackState == Player.STATE_ENDED
                finishAndStopPlayerSession()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                mediaController?.repeatMode == Player.REPEAT_MODE_OFF
            ) {
                isPlaybackFinished = true
                finishAndStopPlayerSession()
            }
        }
    }

    private val audioFileSuspendLauncher =
        registerForSuspendActivityResult(contract = OpenDocumentAtInitialUri())

    private val subtitleFileSuspendLauncher =
        registerForSuspendActivityResult(contract = OpenDocumentAtInitialUri())

    private val dualSubtitleFileSuspendLauncher =
        registerForSuspendActivityResult(contract = OpenMultipleDocumentsAtInitialUri())

    private val subtitleMimeTypes = arrayOf(
        MimeTypes.APPLICATION_SUBRIP,
        MimeTypes.APPLICATION_TTML,
        MimeTypes.TEXT_VTT,
        MimeTypes.TEXT_SSA,
        MimeTypes.BASE_TYPE_APPLICATION + "/octet-stream",
        MimeTypes.BASE_TYPE_TEXT + "/*",
        // 保留 LRC 等无标准 MIME 字幕的选择能力。
        "*/*",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchIntent = resolvePlayerLaunchIntent(
            intent = intent,
            hasActiveMusicSession = MusicPlaybackSession.active.value,
        )
        val request = PlayerApi(launchIntent)
        if (request.launchInBackground) {
            setTheme(R.style.NextPlayer_Background)
        } else if (request.audioOnly && request.minimizeOnNavigateUp) {
            setTheme(R.style.NextPlayer_Music)
        }
        super.onCreate(savedInstanceState)
        activityCreated = true
        playerApi = request
        if (request.launchInBackground && intent.data == null) {
            playbackFailed = true
            finish()
            return
        }
        isIntentNew = savedInstanceState?.getBoolean(
            "isIntentNew",
            true,
        ) ?: true
        hasPlaybackStarted = savedInstanceState?.getBoolean("hasPlaybackStarted") ?: false
        playbackFailed = savedInstanceState?.getBoolean("playbackFailed") ?: false
        lastDuration = savedInstanceState?.getLong(
            "lastDuration",
            C.TIME_UNSET,
        ) ?: C.TIME_UNSET
        lastPosition = savedInstanceState?.getLong(
            "lastPosition",
            C.TIME_UNSET,
        ) ?: C.TIME_UNSET
        lastMediaUri = savedInstanceState?.getString("lastMediaUri")?.let(Uri::parse)
        lastDecoder = savedInstanceState?.getString("lastDecoder")?.let { name ->
            DecoderMode.entries.find { it.name == name }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        window.setBackgroundDrawable(
            ColorDrawable(
                if (request.audioOnly && request.minimizeOnNavigateUp) {
                    Color.TRANSPARENT
                } else {
                    Color.BLACK
                },
            ),
        )

        viewModel.output = playerOutput()
        playerApi = request
        if (playerApi.launchInBackground) {
            connectBackgroundController()
            return
        }
        setContent {
            val player = rememberMediaController(
                onBeforeRelease = ::onControllerStopped,
                onExtrasChanged = { extras ->
                    viewModel.onAction(
                        PlayerAction.UpdateDecoderServiceState(extras.decoderServiceState()),
                    )
                },
            )
            LaunchedEffect(key1 = player) {
                if (player == null || !player.isConnected) return@LaunchedEffect
                mediaController = player
                viewModel.onAction(
                    PlayerAction.UpdateDecoderServiceState(
                        player.sessionExtras.decoderServiceState(),
                    ),
                )
                if (!playerApi.launchInBackground) player.addListener(playbackStateListener)
                updateKeepScreenOnFlag()
                startPlayback()
            }

            if (!playerApi.launchInBackground) {
                val preferences by preferencesRepository.applicationPreferences
                    .collectAsStateWithLifecycle()
                val darkTheme = if (playerApi.audioOnly) {
                    when (preferences.themeConfig) {
                        dev.anilbeesetti.nextplayer.core.model.ThemeConfig.SYSTEM ->
                            isSystemInDarkTheme()
                        dev.anilbeesetti.nextplayer.core.model.ThemeConfig.OFF -> false
                        dev.anilbeesetti.nextplayer.core.model.ThemeConfig.ON -> true
                    }
                } else {
                    true
                }
                NextPlayerTheme(
                    darkTheme = darkTheme,
                    highContrastDarkTheme = playerApi.audioOnly &&
                        preferences.useHighContrastDarkTheme,
                    appTheme = preferences.appTheme,
                ) {
                    MediaPlayerScreen(
                        viewModel = viewModel,
                        player = player,
                        api = playerApi,
                    )
                }
            }
        }
        if (request.resumeExistingPlayback && request.minimizeOnNavigateUp) {
            val initialRadius = MUSIC_CORNER_RADIUS_DP * resources.displayMetrics.density
            setPlayerCornerRadius(initialRadius)
            window.decorView.post {
                animatePlayerCorners(from = initialRadius, to = 0f)
            }
        }
    }

    private fun connectBackgroundController() {
        val future = MediaController.Builder(
            applicationContext,
            SessionToken(
                applicationContext,
                ComponentName(
                    applicationContext,
                    PlayerService::class.java,
                ),
            ),
        ).buildAsync()
        backgroundControllerFuture = future
        lifecycleScope.launch {
            try {
                mediaController = future.await()
                startPlayback()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                playbackFailed = true
                finish()
            }
        }
    }

    override fun onDestroy() {
        cornerAnimator?.cancel()
        cornerAnimator = null
        backgroundControllerFuture?.let {
            MediaController.releaseFuture(it)
            mediaController = null
        }
        backgroundControllerFuture = null
        super.onDestroy()
    }

    private fun playerOutput() = PlayerViewModel.Output(
        navigateUp = {
            if (playerApi.audioOnly && playerApi.minimizeOnNavigateUp) {
                playInBackground = true
                MusicPlaybackSession.request()
                animatePlayerCorners(
                    from = 0f,
                    to = MUSIC_CORNER_RADIUS_DP * resources.displayMetrics.density,
                )
                finish()
                overridePendingTransition(0, R.anim.music_player_minimize_exit)
            } else {
                finishAndStopPlayerSession()
            }
        },
        selectSubtitle = ::selectSubtitle,
        selectDualSubtitle = ::selectDualSubtitles,
        selectAudio = ::selectAudio,
        playInBackground = {
            playInBackground = true
            finish()
        },
        setVideoDecoderMode = { mode ->
            lifecycleScope.launch { mediaController?.setVideoDecoderMode(mode = mode) }
        },
        setAudioDecoderMode = { mode ->
            lifecycleScope.launch { mediaController?.setAudioDecoderMode(mode = mode) }
        },
        setHdrEnabled = { enabled -> mediaController?.setHdrEnabled(enabled) },
        tryDecoderFallback = { lifecycleScope.launch { mediaController?.tryDecoderFallback() } },
    )

    private suspend fun currentMediaDirectory(): Uri? {
        val uri = mediaController?.currentMediaItem?.localConfiguration?.uri ?: return null
        return withContext(Dispatchers.IO) { getInitialDirectoryUri(fileUri = uri) }
    }

    private fun selectSubtitle() {
        lifecycleScope.launch {
            val uri = subtitleFileSuspendLauncher.launch(
                OpenDocumentAtInitialUri.Input(
                    mimeTypes = subtitleMimeTypes,
                    initialUri = currentMediaDirectory(),
                ),
            ) ?: return@launch
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            snapshotFlow { mediaController }.filterNotNull().first().addSubtitleTrack(uri = uri)
        }
    }

    private fun selectDualSubtitles() {
        lifecycleScope.launch {
            try {
                addDualSubtitles()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                Log.e("PlayerActivity", "Dual subtitle failed", error)
                Toast.makeText(
                    this@PlayerActivity,
                    coreUiR.string.dual_subtitles_failed,
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private suspend fun addDualSubtitles() {
        val uris = dualSubtitleFileSuspendLauncher.launch(
            OpenMultipleDocumentsAtInitialUri.Input(
                mimeTypes = subtitleMimeTypes,
                initialUri = currentMediaDirectory(),
            ),
        ).distinct()
        if (uris.isEmpty()) return
        if (uris.size != 2) {
            Toast.makeText(
                this@PlayerActivity,
                coreUiR.string.dual_subtitles_need_two_files,
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        val controller = snapshotFlow { mediaController }.filterNotNull().first()
        val mediaId = controller.currentMediaItem?.mediaId ?: return
        val charset = playerPreferences.subtitleTextEncoding
            .takeIf(String::isNotBlank)
            ?.let { encoding -> runCatching { Charset.forName(encoding) }.getOrNull() }
        val mergedSubtitle = try {
            DualSubtitleFiles.merge(
                context = this@PlayerActivity,
                mediaId = mediaId,
                upperUri = uris[0],
                lowerUri = uris[1],
                charset = charset,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e("PlayerActivity", "Unable to merge dual subtitles", error)
            Toast.makeText(
                this@PlayerActivity,
                coreUiR.string.dual_subtitles_failed,
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        val subtitleUri = try {
            FileProvider.getUriForFile(
                this@PlayerActivity,
                "$packageName.fileprovider",
                mergedSubtitle,
            )
        } catch (error: Exception) {
            Uri.fromFile(mergedSubtitle)
        }
        controller.addSubtitleTrack(uri = subtitleUri)
        Toast.makeText(
            this@PlayerActivity,
            getString(coreUiR.string.dual_subtitles_added, mergedSubtitle.name),
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun selectAudio() {
        lifecycleScope.launch {
            val uri = audioFileSuspendLauncher.launch(
                OpenDocumentAtInitialUri.Input(
                    mimeTypes = arrayOf(
                        "audio/*",
                        "application/ogg",
                    ),
                    initialUri = currentMediaDirectory(),
                ),
            ) ?: return@launch
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                val controller = snapshotFlow { mediaController }.filterNotNull().first()
                if (!controller.addAudioTrack(uri = uri)) {
                    Toast.makeText(
                        this@PlayerActivity,
                        coreUiR.string.error_opening_audio,
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } catch (_: SecurityException) {
                Toast.makeText(
                    this@PlayerActivity,
                    coreUiR.string.error_opening_audio,
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun onControllerStopped() {
        playbackRequestJob?.cancel()
        mediaController?.run {
            lastDuration = duration
            lastPosition = currentPosition
            lastMediaUri = currentMediaItem?.localConfiguration?.uri
            lastDecoder = sessionExtras.decoderServiceState().videoMode
            viewModel.onAction(PlayerAction.UpdatePlayWhenReady(playWhenReady))
            removeListener(playbackStateListener)
            val shouldPlayInBackground =
                playInBackground || (playerApi.sticky ?: playerPreferences.autoBackgroundPlay)
            if (subtitleFileSuspendLauncher.isAwaitingResult ||
                dualSubtitleFileSuspendLauncher.isAwaitingResult ||
                audioFileSuspendLauncher.isAwaitingResult ||
                !shouldPlayInBackground
            ) {
                pause()
            }
            if (isInPictureInPictureMode) {
                finish()
                if (!shouldPlayInBackground) stopPlayerSession()
            }
        }
        mediaController = null
        updateKeepScreenOnFlag()
    }

    private fun startPlayback() {
        val controller = mediaController ?: return
        if (!isIntentNew &&
            (controller.currentMediaItem == null || controller.playbackState == Player.STATE_ENDED)
        ) {
            // Completion can happen while the activity's playback listener is detached.
            isPlaybackFinished = true
            finishAndStopPlayerSession()
            return
        }
        val uri = intent.data ?: return
        if (playerApi.audioOnly) {
            if (playerApi.minimizeOnNavigateUp) MusicPlaybackSession.request()
        } else {
            MusicPlaybackSession.clear()
        }

        if (isIntentNew) {
            currentSubtitleScaleMediaId = null
            viewModel.onAction(
                PlayerAction.SetSubtitleScalePercent(
                    DEFAULT_SESSION_SUBTITLE_SCALE_PERCENT,
                ),
            )
        }

        val returningFromBackground = !isIntentNew
        val currentUri = controller.currentMediaItem?.localConfiguration?.uri
        val hasExplicitPlaylist =
            playerApi.isApiAccess || intent.hasExtra(PlayerApi.API_PLAYLIST) ||
                intent.hasExtra(PlaylistPlaybackContract.EXTRA_PLAYLIST_ID)
        isIntentNew = false

        if (playerApi.resumeExistingPlayback && currentUri != null) {
            controller.prepare()
            return
        }

        if (shouldResumeExistingPlayback(
                returningFromBackground = returningFromBackground,
                isRequestedUriCurrent = currentUri.toString() == uri.toString(),
                hasExplicitPlaylist = hasExplicitPlaylist,
                hasNextMediaItem = controller.hasNextMediaItem(),
            )
        ) {
            controller.prepare()
            controller.playWhenReady = viewModel.state.value.playWhenReady
            return
        }

        playbackRequestJob?.cancel()
        playbackRequestJob = lifecycleScope.launch {
            playVideo(
                uri = uri,
                playlistId = intent.playlistIdOrNull(),
            )
        }
    }

    private suspend fun playVideo(uri: Uri, playlistId: Long?) = withContext(Dispatchers.Default) {
        val request = playerApi
        val savedQueue = playlistId
            ?.let { playlistRepository.getPlaylist(playlistId = it) }
            ?.toMediaQueue(selectedUri = uri.toString())

        if (playlistId != null) {
            val mediaItems = savedQueue?.mediaItems ?: listOf(
                MediaItem.Builder()
                    .setUri(uri)
                    .setMediaId(uri.toString())
                    .build(),
            )
            val startIndex = savedQueue?.startIndex ?: 0
            ensureActive()
            withContext(Dispatchers.Main) {
                startQueue(
                    request,
                    mediaItems,
                    startIndex,
                    C.TIME_UNSET,
                )
            }
            return@withContext
        }

        val mediaContentUri = if (request.isApiAccess ||
            request.audioOnly
        ) {
            null
        } else {
            getMediaContentUri(uri)
        }
        val explicitPlaylist = request.getPlaylist()
        // MediaStore 之外的视频（.nomedia 扫描结果、文件系统/OTG 来源的 file:// Uri，
        // 或新系统上 DATA 反查失败的 content Uri）会让 mediaContentUri 为 null。
        // 此时仍要用原 Uri 按所在文件夹补全连播队列，不能直接退化成只有当前一条，
        // 否则播放列表只有一项、"下一个"按钮永远是灰的。
        val queueSeedUri = mediaContentUri ?: uri
        val playlist = explicitPlaylist.takeIf { it.isNotEmpty() }
            ?: viewModel.getPlaylistFromUri(uri = queueSeedUri)
                .map { it.uriString }
                .toMutableList()
                .apply {
                    val seed = queueSeedUri.toString()
                    if (isNotEmpty() && !contains(seed)) {
                        add(
                            index = 0,
                            element = seed,
                        )
                    }
                }
                .takeIf { it.isNotEmpty() }
            ?: listOf(queueSeedUri.toString())

        val mediaItemIndexToPlay = playlist.indexOfFirst {
            it == (mediaContentUri ?: uri).toString()
        }.takeIf { it >= 0 } ?: 0

        val apiSubs = request.getSubs().map { subtitle ->
            uriToSubtitleConfiguration(
                uri = subtitle.uri,
                subtitleEncoding = playerPreferences.subtitleTextEncoding,
                isSelected = subtitle.isSelected,
                label = subtitle.name,
                filename = subtitle.filename,
                useMediaSourceForNetwork = true,
            )
        }
        val mediaItems = request.createMediaItems(
            playlist,
            mediaItemIndexToPlay,
            apiSubs,
        )
        ensureActive()

        withContext(Dispatchers.Main) {
            startQueue(
                request,
                mediaItems,
                mediaItemIndexToPlay,
                request.position?.toLong() ?: C.TIME_UNSET,
            )
        }
    }

    private suspend fun startQueue(
        request: PlayerApi,
        items: List<MediaItem>,
        index: Int,
        position: Long,
    ) {
        val controller = mediaController ?: return
        if (!request.launchInBackground) {
            // Wait until the service has accepted the queue before handing it the grants.
            pendingGrantItems = items
            controller.setMediaItems(
                items,
                index,
                position,
            )
            request.applyPlaybackSpeed(controller)
            controller.playWhenReady = viewModel.state.value.playWhenReady
            controller.prepare()
            return
        }
        // This explicit background launch must survive activity release even when sticky=false.
        playInBackground = true
        try {
            val result = controller.startBackgroundPlayback(
                items,
                index,
                position,
                request.playbackSpeed,
            )
            currentCoroutineContext().ensureActive()
            if (request !== playerApi) return
            if (result.resultCode == SessionResult.RESULT_SUCCESS) {
                try {
                    retainPlaybackUriPermissions(
                        intent,
                        items,
                    )
                } catch (error: Exception) {
                    controller.stopPlayerSession()
                    throw error
                }
                backgroundLaunchAccepted = true
                playbackFailed = false
                lastMediaUri = result.extras.getString(
                    CustomCommands.BACKGROUND_MEDIA_URI_KEY,
                )?.let(Uri::parse)
                lastPosition = result.extras.getLong(
                    CustomCommands.BACKGROUND_POSITION_KEY,
                    C.TIME_UNSET,
                )
                lastDuration = result.extras.getLong(
                    CustomCommands.BACKGROUND_DURATION_KEY,
                    C.TIME_UNSET,
                )
            } else {
                playbackFailed = true
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            playbackFailed = true
        }
        finish()
    }

    private fun Intent.playlistIdOrNull(): Long? = getLongExtra(
        PlaylistPlaybackContract.EXTRA_PLAYLIST_ID,
        Long.MIN_VALUE,
    ).takeUnless { it == Long.MIN_VALUE }

    override fun finish() {
        if (playerApi.shouldReturnResult) {
            val result = playerApi.getResult(
                isPlaybackFinished = isPlaybackFinished,
                duration = if (playerApi.launchInBackground) {
                    lastDuration
                } else {
                    mediaController?.duration
                        ?: lastDuration
                },
                position = if (playerApi.launchInBackground) {
                    lastPosition
                } else {
                    mediaController?.currentPosition
                        ?: lastPosition
                },
                uri = if (playerApi.launchInBackground) {
                    lastMediaUri ?: intent.data
                } else {
                    mediaController?.currentMediaItem?.localConfiguration?.uri ?: lastMediaUri
                        ?: intent.data
                },
                usedDecoder =
                    if (playerApi.launchInBackground) {
                        null
                    } else {
                        mediaController?.sessionExtras?.decoderServiceState()?.videoMode
                            ?: lastDecoder
                    },
            )
            setResult(
                when {
                    playbackFailed -> RESULT_FIRST_USER
                    backgroundLaunchAccepted -> RESULT_OK
                    mediaController?.playerError != null -> RESULT_FIRST_USER
                    hasPlaybackStarted || isPlaybackFinished -> RESULT_OK
                    else -> RESULT_CANCELED
                },
                result,
            )
        }
        super.finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.data != null) {
            val previousBackgroundMode = playerApi.launchInBackground
            playbackRequestJob?.cancel()
            setIntent(intent)
            playerApi = PlayerApi(intent)
            if (playerApi.launchInBackground) mediaController?.removeListener(playbackStateListener)
            isPlaybackFinished = false
            hasPlaybackStarted = false
            playbackFailed = false
            lastDuration = C.TIME_UNSET
            lastPosition = C.TIME_UNSET
            lastMediaUri = null
            lastDecoder = null
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            playInBackground = false
            backgroundLaunchAccepted = false
            isIntentNew = true
            if (activityCreated && previousBackgroundMode != playerApi.launchInBackground) {
                recreate()
            } else {
                startPlayback()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(
            "isIntentNew",
            isIntentNew,
        )
        outState.putBoolean(
            "hasPlaybackStarted",
            hasPlaybackStarted,
        )
        outState.putBoolean(
            "playbackFailed",
            playbackFailed,
        )
        outState.putLong(
            "lastDuration",
            mediaController?.duration ?: lastDuration,
        )
        outState.putLong(
            "lastPosition",
            mediaController?.currentPosition ?: lastPosition,
        )
        outState.putString(
            "lastMediaUri",
            (
                mediaController?.currentMediaItem?.localConfiguration?.uri
                    ?: lastMediaUri
                )?.toString(),
        )
        outState.putString(
            "lastDecoder",
            (
                mediaController?.sessionExtras?.decoderServiceState()?.videoMode
                    ?: lastDecoder
                )?.name,
        )
        super.onSaveInstanceState(outState)
    }

    private fun updateKeepScreenOnFlag() {
        if (!playerApi.launchInBackground && mediaController?.isPlaying == true) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun finishAndStopPlayerSession() {
        finish()
        mediaController?.stopPlayerSession()
    }

    private fun animatePlayerCorners(from: Float, to: Float) {
        cornerAnimator?.cancel()
        val contentView = findViewById<View>(android.R.id.content) ?: return
        setPlayerCornerRadius(from)
        cornerAnimator = ValueAnimator.ofFloat(from, to).apply {
            duration = MUSIC_TRANSITION_DURATION_MILLIS
            interpolator = AnimationUtils.loadInterpolator(
                this@PlayerActivity,
                R.interpolator.music_player_ease_in_out,
            )
            addUpdateListener { animation ->
                setPlayerCornerRadius(animation.animatedValue as Float)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    setPlayerCornerRadius(to)
                    cornerAnimator = null
                }

                override fun onAnimationCancel(animation: Animator) {
                    cornerAnimator = null
                }
            })
            start()
        }
        contentView.clipToOutline = true
    }

    private fun setPlayerCornerRadius(radius: Float) {
        playerCornerRadius = radius
        val contentView = findViewById<View>(android.R.id.content) ?: return
        if (radius <= 0f) {
            contentView.outlineProvider = ViewOutlineProvider.BACKGROUND
            contentView.clipToOutline = false
            return
        }
        contentView.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(
                    0,
                    0,
                    view.width,
                    view.height,
                    playerCornerRadius,
                )
            }
        }
        contentView.clipToOutline = true
        contentView.invalidateOutline()
    }

    override fun onWindowAttributesChanged(params: WindowManager.LayoutParams?) {
        super.onWindowAttributesChanged(params)
        for (listener in onWindowAttributesChangedListener) {
            listener.accept(value = params)
        }
    }

    fun addOnWindowAttributesChangedListener(listener: Consumer<WindowManager.LayoutParams?>) {
        onWindowAttributesChangedListener.add(listener)
    }

    fun removeOnWindowAttributesChangedListener(listener: Consumer<WindowManager.LayoutParams?>) {
        onWindowAttributesChangedListener.remove(listener)
    }
}
