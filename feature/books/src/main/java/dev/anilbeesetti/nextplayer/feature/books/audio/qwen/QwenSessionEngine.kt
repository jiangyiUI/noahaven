package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import java.io.File

/**
 * 常驻会话版 Qwen 朗读引擎（方案 C）。
 *
 * 旧通路 [QwenTtsEngine] 每次合成要经 v7 桥接发起独立 native 请求。本类对应 native 侧的
 * qt_session_*：会话打开后 talker / codec 权重与后端只加载一次，连续朗读的每个 TextChunk
 * 都复用同一份模型、同一个 speaker 与同一个固定 seed。
 *
 * 注意：native 侧每个 feed 仍是一次「全新序列」（完整 prompt prefill、KV 自动回卷、codec 流重置、
 * 采样历史清空）。早期版本曾尝试跨 codec EOS 保留 talker KV 并拼接下一句 prompt tail，实测从
 * 第二句起出现重复音频与卡顿，且官方 / 生态长文本方案（vLLM-Omni 流式分句、固定 seed 的独立分句
 * 合成）均不支持这种跨 EOS 续 KV，故已移除。音色一致性由「模型常驻 + 固定 speaker + 固定 seed +
 * greedy Sub-talker」保证，而不是 KV 续读。
 *
 * native 库 libqwen3session.so 由 APK assets 释放到运行时目录后按路径 [System.load]，与 v7 桥接
 * （libqwen3_jni.so / libqwen3_checkpoint.so）互不影响，任何一步失败都应由调用方回退旧通路。
 */
class QwenSessionEngine {

    /** native 每产出一段 24 kHz 单声道 PCM 回调一次，返回 false 中止本句。 */
    interface ChunkSink {
        fun onChunk(pcm: FloatArray): Boolean
    }

    private val lock = Any()

    @Volatile
    private var handle: Long = 0L

    @Volatile
    private var session: Long = 0L

    @Volatile
    private var loadedTalkerPath: String? = null

    @Volatile
    private var sessionKey: String? = null

    val sampleRate: Int get() = SAMPLE_RATE

    val isLoaded: Boolean get() = handle != 0L

    /** 当前是否已有可续读的会话上下文（供日志 / 状态展示）。 */
    val hasSession: Boolean get() = session != 0L

    /**
     * 加载 native 会话库并打开主模型。同一个 talker 重复调用直接复用句柄；
     * 换音色只重建 session，不重载模型权重。
     */
    fun load(libFile: File, talker: File, codec: File) {
        synchronized(lock) {
            val talkerPath = talker.absolutePath
            if (handle != 0L && loadedTalkerPath == talkerPath) return
            releaseLocked()

            val start = SystemClock.elapsedRealtime()
            System.load(libFile.absolutePath)
            val opened = nativeInit(talkerPath, codec.absolutePath)
            check(opened != 0L) { "会话引擎打开失败：${nativeLastError()}" }
            handle = opened
            loadedTalkerPath = talkerPath
            Log.i(TAG, "session engine opened: openMs=${SystemClock.elapsedRealtime() - start} talker=$talkerPath")
        }
    }

    fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        if (session != 0L) {
            runCatching { nativeCloseSession(handle, session) }
            session = 0L
        }
        if (handle != 0L) {
            runCatching { nativeRelease(handle) }
            handle = 0L
        }
        sessionKey = null
        loadedTalkerPath = null
    }

    /**
     * 丢弃当前上下文但不重载模型：切音色、换说话人、用户拖动进度后重新开头时调用，
     * 下一句会重新做一次完整 prefill。
     */
    fun resetContext() {
        synchronized(lock) {
            if (session != 0L) {
                runCatching { nativeCloseSession(handle, session) }
                session = 0L
            }
            sessionKey = null
        }
    }

    private fun ensureSessionLocked(speaker: String, seed: Long) {
        val key = "$speaker|$seed"
        if (session != 0L && sessionKey == key) return
        if (session != 0L) {
            runCatching { nativeCloseSession(handle, session) }
            session = 0L
        }
        session = nativeOpen(
            handle,
            QwenCatalog.LANGUAGE,
            speaker,
            seed,
            QwenCatalog.MAX_NEW_TOKENS,
            QwenCatalog.TEMPERATURE,
            QwenCatalog.TOP_K,
            QwenCatalog.TOP_P,
            QwenCatalog.REPETITION_PENALTY,
            // 不能复用主 Talker 的 0.7/topP0.9：旧桥接明确关闭 Sub-talker 采样，
            // 否则声学 codebook 每帧随机，Serena 这类音色更容易变调并产生多余语气音。
            QwenCatalog.SUBTALKER_SESSION_TEMPERATURE,
            QwenCatalog.SUBTALKER_SESSION_TOP_K,
            QwenCatalog.SUBTALKER_SESSION_TOP_P,
        )
        check(session != 0L) { "会话创建失败：${nativeLastError()}" }
        sessionKey = key
    }

    /**
     * 合成一句并阻塞写轨，语义与 [QwenTtsEngine.synthesizeAndWrite] 一致：
     * 返回写入的帧数，[shouldContinue] 为 false 时抛 [QwenCancelledException]。
     */
    fun synthesizeAndWrite(
        text: String,
        speaker: String,
        audioTrack: AudioTrack,
        seed: Long,
        shouldContinue: () -> Boolean,
    ): Int {
        synchronized(lock) {
            val currentHandle = handle
            check(currentHandle != 0L) { "Qwen 会话引擎尚未加载" }
            ensureSessionLocked(speaker, seed)

            var frames = 0
            val startNanos = System.nanoTime()

            val sink = object : ChunkSink {
                override fun onChunk(pcm: FloatArray): Boolean {
                    if (!shouldContinue()) return false
                    if (pcm.isEmpty()) return true
                    // WRITE_BLOCKING 也可能只写部分数据（暂停 / 释放音轨），必须循环写满，
                    // 否则块尾丢失会形成句中爆音。音轨被其它线程释放时 write 抛异常，按取消处理。
                    var offset = 0
                    while (offset < pcm.size) {
                        if (!shouldContinue()) return false
                        val written = runCatching {
                            audioTrack.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
                        }.getOrDefault(-1)
                        if (written <= 0) return false
                        offset += written
                        frames += written
                    }
                    return shouldContinue()
                }
            }

            val status = try {
                nativeFeedStreaming(currentHandle, session, text, sink)
            } catch (t: Throwable) {
                Log.e(TAG, "session feed threw: speaker=$speaker frames=$frames", t)
                throw QwenSynthesisException(t.message ?: "Qwen 会话合成异常", t, frames)
            }

            if (status == QT_STATUS_CANCELLED) throw QwenCancelledException()
            if (status != QT_STATUS_OK) {
                val nativeMessage = nativeLastError().ifBlank {
                    if (status == QT_STATUS_INVALID_PARAMS) {
                        "JNI 参数或 onChunk 回调签名/混淆不匹配"
                    } else {
                        "native 未提供详细错误"
                    }
                }
                throw QwenSynthesisException(
                    "Qwen 会话合成失败(status=$status, framesWritten=$frames)：$nativeMessage",
                    framesWritten = frames,
                )
            }
            if (frames <= 0) {
                throw QwenSynthesisException("Qwen 会话合成完成但没有任何 PCM 帧")
            }

            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            val audioMs = frames * 1000L / SAMPLE_RATE
            val rtf = if (audioMs > 0) elapsedMs.toDouble() / audioMs else 0.0
            Log.i(
                TAG,
                "session sentence: speaker=${speaker.ifEmpty { "<none>" }} seed=$seed frames=$frames " +
                    "audioMs=$audioMs synthMs=$elapsedMs rtf=${"%.2f".format(rtf)}",
            )
            return frames
        }
    }

    private external fun nativeInit(talkerPath: String, codecPath: String): Long

    private external fun nativeRelease(handle: Long)

    private external fun nativeLastError(): String

    private external fun nativeOpen(
        handle: Long,
        lang: String,
        speaker: String,
        seed: Long,
        maxNewTokens: Int,
        temperature: Float,
        topK: Int,
        topP: Float,
        repetitionPenalty: Float,
        subTemperature: Float,
        subTopK: Int,
        subTopP: Float,
    ): Long

    private external fun nativeFeedStreaming(handle: Long, session: Long, text: String, sink: ChunkSink): Int

    private external fun nativeCloseSession(handle: Long, session: Long)

    companion object {
        private const val TAG = "QwenSessionEngine"
        const val SAMPLE_RATE: Int = 24_000

        private const val QT_STATUS_OK = 0
        private const val QT_STATUS_INVALID_PARAMS = -1
        private const val QT_STATUS_CANCELLED = -5

        /** APK assets 内的会话库相对路径（按 ABI 分目录）。 */
        const val ASSET_PATH: String = "qwen-session/arm64-v8a/libqwen3session.so"

        /** 释放到运行时目录后的文件名。 */
        const val SESSION_LIB_FILE_NAME: String = "libqwen3session.so"

        /**
         * assets 内会话库的固定字节数：用于判断已释放文件是否有效（长度不符即重新释放）。
         * 重新构建 libqwen3session.so 后必须同步更新此值。
         */
        const val SESSION_LIB_BYTES: Long = 2_433_936L
    }
}
