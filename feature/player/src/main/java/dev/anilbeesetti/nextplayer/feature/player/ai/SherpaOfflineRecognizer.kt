package dev.anilbeesetti.nextplayer.feature.player.ai

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineDolphinModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File

internal data class AiAsrResult(
    val text: String,
    val tokens: List<AiRawToken>,
    val spokenLanguage: String?,
)

/**
 * sherpa-onnx 离线识别封装：SenseVoice / Dolphin / Paraformer / Parakeet(NeMo Transducer) /
 * Qwen3-ASR / Whisper 都走同一套片段级离线识别接口，VAD 切段后直接送入这里。
 */
internal class SherpaOfflineRecognizer(
    private val spec: AiModelSpec,
    modelDir: File,
    language: String,
) {
    private val recognizer: OfflineRecognizer

    init {
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(
                sampleRate = AI_LYRICS_SAMPLE_RATE,
                featureDim = spec.featureDim,
                dither = 0f,
            ),
            modelConfig = buildModelConfig(spec, modelDir, language),
            decodingMethod = "greedy_search",
        )
        recognizer = try {
            // 模型文件位于应用私有目录的绝对路径，必须走文件系统加载；
            // 传入非空 AssetManager 会走 newFromAsset，按 assets 相对路径读取而失败。
            OfflineRecognizer(config = config)
        } catch (error: Throwable) {
            throw AiLyricsException("识别模型加载失败（${spec.id}）", error)
        }
    }

    fun transcribe(samples: FloatArray): AiAsrResult? {
        if (samples.isEmpty()) return null
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, AI_LYRICS_SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            val tokenTexts = result.tokens
            val timestamps = result.timestamps
            // Qwen3-ASR 等自回归模型只返回文本 token，不提供逐 token 时间戳；
            // 此时不返回 token，交给上层按 VAD 片段整段对齐，避免所有 token 叠在片段起点。
            val tokens: List<AiRawToken> = if (timestamps.isEmpty()) {
                emptyList()
            } else {
                val list = ArrayList<AiRawToken>(tokenTexts.size)
                for (index in tokenTexts.indices) {
                    val timestamp = if (index < timestamps.size) timestamps[index] else -1f
                    list += AiRawToken(tokenTexts[index], timestamp)
                }
                list
            }
            if (result.text.isBlank() && tokens.isEmpty()) return null
            val spokenLanguage = result.lang.trim()
                .takeIf { it in SPOKEN_LANGUAGES }
            return AiAsrResult(
                text = result.text,
                tokens = tokens,
                spokenLanguage = spokenLanguage,
            )
        } finally {
            runCatching { stream.release() }
        }
    }

    fun release() {
        runCatching { recognizer.release() }
    }

    private fun nemoFile(kind: String): String = spec.files
        .first { it.fileName.contains(kind, ignoreCase = true) && it.fileName.endsWith(".onnx") }
        .fileName

    private fun buildModelConfig(
        spec: AiModelSpec,
        dir: File,
        language: String,
    ): OfflineModelConfig {
        fun path(name: String) = File(dir, name).absolutePath
        val tokens = path("tokens.txt")
        return when (spec.type) {
            AiModelType.SENSE_VOICE -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = path("model.int8.onnx"),
                    language = language,
                    useInverseTextNormalization = true,
                ),
                tokens = tokens,
                numThreads = AI_LYRICS_MAX_THREADS,
                provider = "cpu",
                debug = false,
            )

            AiModelType.DOLPHIN -> OfflineModelConfig(
                dolphin = OfflineDolphinModelConfig(model = path("model.int8.onnx")),
                tokens = tokens,
                numThreads = AI_LYRICS_MAX_THREADS,
                provider = "cpu",
                debug = false,
            )

            AiModelType.PARAFORMER -> OfflineModelConfig(
                paraformer = OfflineParaformerModelConfig(model = path("model.int8.onnx")),
                tokens = tokens,
                numThreads = AI_LYRICS_MAX_THREADS,
                provider = "cpu",
                debug = false,
            )

            AiModelType.NEMO_TRANSDUCER -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = path(nemoFile("encoder")),
                    decoder = path(nemoFile("decoder")),
                    joiner = path(nemoFile("joiner")),
                ),
                tokens = tokens,
                numThreads = AI_LYRICS_MAX_THREADS,
                provider = "cpu",
                modelType = "nemo_transducer",
                debug = false,
            )

            AiModelType.QWEN3_ASR -> OfflineModelConfig(
                qwen3Asr = OfflineQwen3AsrModelConfig(
                    convFrontend = path("conv_frontend.onnx"),
                    encoder = path("encoder.int8.onnx"),
                    decoder = path("decoder.int8.onnx"),
                    tokenizer = path("tokenizer"),
                    maxTotalLen = 512,
                    maxNewTokens = 512,
                    temperature = 1e-6f,
                    topP = 0.8f,
                    seed = 42,
                ),
                numThreads = AI_LYRICS_MAX_THREADS,
                provider = "cpu",
                debug = false,
            )

            AiModelType.WHISPER -> {
                // sherpa-onnx 的 Whisper 不接受 "auto"，必须指定具体语种；
                // 固定语种模型（如 anime-whisper）始终按模型语种解码。
                val whisperLanguage = spec.fixedLanguage
                    ?: language.takeIf { it.isNotBlank() && it != "auto" }
                    ?: "en"
                OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = path("encoder.int8.onnx"),
                        decoder = path("decoder.int8.onnx"),
                        language = whisperLanguage,
                        task = "transcribe",
                    ),
                    tokens = tokens,
                    numThreads = AI_LYRICS_MAX_THREADS,
                    provider = "cpu",
                    debug = false,
                )
            }
        }
    }

    private companion object {
        val SPOKEN_LANGUAGES = setOf("zh", "en", "ja", "ko", "yue")
    }
}
