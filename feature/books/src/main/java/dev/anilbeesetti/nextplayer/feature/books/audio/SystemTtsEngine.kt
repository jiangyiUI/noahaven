package dev.anilbeesetti.nextplayer.feature.books.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred

/** 系统 TTS 初始化 / 中文语音可用性状态；只服务于 [SystemTtsEngine] 这条独立通路。 */
sealed interface SystemTtsStatus {
    data object Initializing : SystemTtsStatus
    data class Ready(val languageLabel: String) : SystemTtsStatus
    data class Unavailable(val message: String) : SystemTtsStatus
}

internal sealed interface SystemSpeakResult {
    data object Done : SystemSpeakResult
    data object Interrupted : SystemSpeakResult
    data class Failed(val message: String?) : SystemSpeakResult
}

/**
 * Android 系统 TTS 薄封装。
 *
 * 与 Kokoro/Qwen 的 PCM + AudioTrack 通路完全解耦：这里直接把文本交给系统引擎播放，
 * 只通过 UtteranceProgressListener 通知整块开始 / 结束。因此高亮粒度天然是整个 TextChunk，
 * 不尝试做块内字符同步。
 */
internal class SystemTtsEngine(context: Context) {
    private val appContext = context.applicationContext
    private val utteranceSeq = AtomicInteger(0)
    private val lock = Any()

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    var status: SystemTtsStatus = SystemTtsStatus.Initializing
        private set

    private var pendingUtteranceId: String? = null
    private var pendingResult: CompletableDeferred<SystemSpeakResult>? = null
    private var prepareDeferred: CompletableDeferred<SystemTtsStatus>? = null

    /** 创建系统 TTS 并切换到中文；重复调用复用同一初始化结果，失败后允许重试。 */
    suspend fun prepare(): SystemTtsStatus {
        prepareDeferred?.let { deferred ->
            if (!deferred.isCompleted || status !is SystemTtsStatus.Unavailable) {
                return deferred.await()
            }
        }
        if (status is SystemTtsStatus.Unavailable) {
            prepareDeferred = null
            tts?.let { engine ->
                tts = null
                runCatching { engine.shutdown() }
            }
            status = SystemTtsStatus.Initializing
        }
        tts?.let { return status }

        val deferred = CompletableDeferred<SystemTtsStatus>()
        prepareDeferred = deferred

        val engine = try {
            TextToSpeech(appContext) { initStatus ->
                val current = tts
                if (current == null) {
                    status = SystemTtsStatus.Unavailable("系统 TTS 初始化失败")
                    deferred.complete(status)
                    return@TextToSpeech
                }

                if (initStatus != TextToSpeech.SUCCESS) {
                    status = SystemTtsStatus.Unavailable("系统 TTS 不可用（错误 $initStatus）")
                    deferred.complete(status)
                    return@TextToSpeech
                }

                val languageResult = current.setLanguage(Locale.CHINESE)
                status = when (languageResult) {
                    TextToSpeech.LANG_MISSING_DATA ->
                        SystemTtsStatus.Unavailable("系统缺少中文语音数据")

                    TextToSpeech.LANG_NOT_SUPPORTED ->
                        SystemTtsStatus.Unavailable("当前系统 TTS 不支持中文")

                    else -> {
                        val label = runCatching { current.defaultVoice?.name }
                            .getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: "系统中文语音"
                        SystemTtsStatus.Ready(label)
                    }
                }

                current.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        completePending(utteranceId, SystemSpeakResult.Failed(null))
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        completePending(
                            utteranceId,
                            SystemSpeakResult.Failed("系统朗读失败（$errorCode）"),
                        )
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        completePending(utteranceId, SystemSpeakResult.Interrupted)
                    }

                    override fun onDone(utteranceId: String?) {
                        completePending(utteranceId, SystemSpeakResult.Done)
                    }
                })

                deferred.complete(status)
            }
        } catch (error: Throwable) {
            status = SystemTtsStatus.Unavailable(error.message ?: "系统 TTS 初始化失败")
            deferred.complete(status)
            return status
        }

        tts = engine
        return deferred.await()
    }

    /** 朗读一整块文本；停止 / 被新朗读打断时返回 [SystemSpeakResult.Interrupted]。 */
    suspend fun speakAwait(text: String, speed: Float): SystemSpeakResult {
        val engine = tts
        if (engine == null) {
            return SystemSpeakResult.Failed("系统 TTS 尚未初始化")
        }
        if (text.isBlank()) return SystemSpeakResult.Done

        val result = CompletableDeferred<SystemSpeakResult>()
        val utteranceId = "audiobook-system-${utteranceSeq.incrementAndGet()}"
        synchronized(lock) {
            pendingResult?.complete(SystemSpeakResult.Interrupted)
            pendingUtteranceId = utteranceId
            pendingResult = result
        }

        val submitCode = runCatching {
            engine.setSpeechRate(speed.coerceIn(0.4f, 1.8f))
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }.getOrElse {
            completePending(utteranceId, SystemSpeakResult.Failed(it.message))
            TextToSpeech.ERROR
        }

        if (submitCode == TextToSpeech.ERROR) {
            completePending(utteranceId, SystemSpeakResult.Failed("系统 TTS 提交朗读失败"))
        }

        return result.await()
    }

    /** 立即打断当前朗读；用于暂停、停止、切句和切换引擎。 */
    fun stop() {
        runCatching { tts?.stop() }
        completePending(null, SystemSpeakResult.Interrupted)
    }

    fun shutdown() {
        stop()
        val engine = tts
        tts = null
        prepareDeferred = null
        status = SystemTtsStatus.Initializing
        runCatching { engine?.shutdown() }
    }

    private fun completePending(utteranceId: String?, result: SystemSpeakResult) {
        synchronized(lock) {
            val currentId = pendingUtteranceId
            if (utteranceId != null && currentId != null && utteranceId != currentId) return
            pendingUtteranceId = null
            val deferred = pendingResult
            pendingResult = null
            deferred?.complete(result)
        }
    }
}
