package dev.anilbeesetti.nextplayer.feature.books.audio

import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

class SherpaTtsEngine {
    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    private var loadedModelPath: String? = null

    // 已加载的用户读音词典版本（文件 lastModified）。词典内容变化必须重建引擎才生效。
    @Volatile
    private var loadedLexiconStamp: Long = -1L

    /** 引擎是否已加载，供读音规则变更时判断是否值得重建。 */
    val isLoaded: Boolean
        get() = tts != null

    // 同一个 native OfflineTts 实例的 generate 必须串行：正文播放与音色试听可能在不同
    // 协程里同时请求合成。synchronized 保证同一时刻只有一个 generateWithCallback 进入 native。
    private val generateLock = Any()

    // Kokoro multi-lang v1.1 固定输出 24kHz；仅在引擎尚未返回时作为兜底。
    val sampleRate: Int
        get() = tts?.sampleRate() ?: KOKORO_SAMPLE_RATE

    /**
     * 模型只加载一次：音色 sid 与语速 speed 都是每次合成时逐句传入的，
     * 切换音色 / 语速重启当前句时无需重新加载数百 MB 的 ONNX 模型。
     *
     * @param userLexicon 用户按拼音规则生成的词典文件（可为空）。
     * @param userLexiconStamp 该词典的版本标识；与已加载版本不同时重建引擎。
     */
    fun load(modelDir: File, userLexicon: File? = null, userLexiconStamp: Long = -1L) {
        // 与合成 / 释放共用同一把锁：正文启动与音色试听可能在两个 IO 协程里同时首调 load，
        // 必须保证 OfflineTts 只创建一次，避免重复加载数百 MB native 模型造成内存泄漏 / OOM。
        synchronized(generateLock) {
            val modelPath = modelDir.absolutePath
            if (tts != null && loadedModelPath == modelPath && loadedLexiconStamp == userLexiconStamp) {
                return
            }

            release()

            // 官方 Kokoro multi-lang v1.1 配置（与 sherpa-onnx 文档 Python/C++ 示例一致）：
            // model.onnx + voices.bin + tokens.txt，中英双词典逗号分隔，espeak-ng-data 兜底 OOV。
            // 用户自定义读音词典必须排在最后：Kokoro 原生实现按顺序写入映射表，后加载覆盖官方同名词条。
            val lexiconPaths = buildList {
                listOf("lexicon-us-en.txt", "lexicon-zh.txt").forEach { name ->
                    val file = File(modelDir, name)
                    if (file.isFile) add(file.absolutePath)
                }
                userLexicon?.takeIf { it.isFile }?.let { add(it.absolutePath) }
            }.joinToString(separator = ",")
            val espeakDataDir = File(modelDir, "espeak-ng-data")
                .takeIf { it.isDirectory }
                ?.absolutePath
                .orEmpty()

            val kokoroConfig = OfflineTtsKokoroModelConfig(
                model = File(modelDir, "model.onnx").absolutePath,
                voices = File(modelDir, "voices.bin").absolutePath,
                tokens = File(modelDir, "tokens.txt").absolutePath,
                dataDir = espeakDataDir,
                lexicon = lexiconPaths,
                lang = "",
                dictDir = "",
                lengthScale = 1.0f,
            )
            val modelConfig = OfflineTtsModelConfig(
                kokoro = kokoroConfig,
                // Kokoro 官方 Kotlin 封装对多音色模型默认使用 4 线程。
                numThreads = 4,
                debug = false,
                provider = "cpu",
            )

            // 官方示例未挂载 rule FST（压缩包内附带的 phone-zh.fst 等为可选项），
            // 数字 / 电话归一化由 Kokoro 前端与我们自己的切句层承担，这里保持空串。
            val config = OfflineTtsConfig(
                model = modelConfig,
                ruleFsts = "",
                ruleFars = "",
                maxNumSentences = 1,
                silenceScale = 0.2f,
            )

            tts = OfflineTts(assetManager = null, config = config)
            loadedModelPath = modelPath
            loadedLexiconStamp = userLexiconStamp
        }
    }

    /**
     * 合成并按阻塞方式写入 AudioTrack，返回真正写入的采样帧数。
     * 调用方用累计帧数换算每句的起始播放位置，从而让高亮跟随实际播放进度。
     */
    fun synthesizeAndWrite(
        text: String,
        sid: Int,
        speed: Float,
        audioTrack: AudioTrack,
        shouldContinue: () -> Boolean,
    ): Int {
        val engine = tts ?: error("TTS 引擎尚未初始化")
        var written = 0
        val callStartNanos = System.nanoTime()
        var lockWaitMs = 0L
        var firstCallbackMs = -1L
        var firstWriteMs = -1L
        var callbackCount = 0

        synchronized(generateLock) {
            lockWaitMs = (System.nanoTime() - callStartNanos) / NANOS_PER_MS
            val synthStartNanos = System.nanoTime()
            engine.generateWithCallback(text, sid, speed) { samples ->
                val callbackStartNanos = System.nanoTime()
                if (firstCallbackMs < 0L) {
                    firstCallbackMs = (callbackStartNanos - synthStartNanos) / NANOS_PER_MS
                }
                callbackCount++
                if (!shouldContinue()) return@generateWithCallback 0
                // stop() 会在另一线程立即 release 音轨以打断阻塞写入，此时 write 可能
                // 返回错误码或抛 IllegalStateException，统一按 0（停止回调）处理。
                val count = runCatching {
                    audioTrack.write(
                        samples,
                        0,
                        samples.size,
                        AudioTrack.WRITE_BLOCKING,
                    )
                }.getOrDefault(0)
                if (firstWriteMs < 0L && count > 0) {
                    firstWriteMs = (System.nanoTime() - synthStartNanos) / NANOS_PER_MS
                }
                if (count > 0) {
                    written += count
                    1
                } else {
                    0
                }
            }
            val synthMs = (System.nanoTime() - synthStartNanos) / NANOS_PER_MS
            Log.i(
                TAG,
                "Kokoro sentence: chars=${text.length} sid=$sid frames=$written " +
                    "callbacks=$callbackCount lockWaitMs=$lockWaitMs " +
                    "firstPcmMs=$firstCallbackMs firstWriteMs=$firstWriteMs synthMs=$synthMs",
            )
        }
        return written
    }

    fun release() {
        // 等待正在进行的合成回调退出后再释放 native 引擎，避免边生成边 release 导致崩溃。
        synchronized(generateLock) {
            tts?.release()
            tts = null
            loadedModelPath = null
            loadedLexiconStamp = -1L
        }
    }

    private companion object {
        const val TAG = "KokoroTts"
        const val KOKORO_SAMPLE_RATE = 24_000
        const val NANOS_PER_MS = 1_000_000L
    }
}
