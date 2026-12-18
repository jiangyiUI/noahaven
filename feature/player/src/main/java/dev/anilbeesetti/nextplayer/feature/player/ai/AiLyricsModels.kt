package dev.anilbeesetti.nextplayer.feature.player.ai

import androidx.annotation.StringRes
import dev.anilbeesetti.nextplayer.core.ui.R
import kotlinx.serialization.Serializable

const val AI_LYRICS_MODEL_VERSION = "sensevoice-small-int8-2024-07-17"
const val AI_LYRICS_PARAMS_VERSION = "asmr-v7"
const val AI_LYRICS_SAMPLE_RATE = 16_000
const val AI_LYRICS_CHUNK_MS = 45_000L
const val AI_LYRICS_BLOCK_MS = 30_000L
// 每个块多解码一小段后续上下文，避免对白刚好跨过 30 秒边界时被截断。
const val AI_LYRICS_BLOCK_LOOKAHEAD_MS = 2_000L
// Silero VAD 默认参数面向剧集/视频对白：较高阈值压 BGM、放长 max 避免长句被频繁切碎。
// ASMR / 轻语走独立的 Whisper-ASMR VAD 参数，不受这组配置影响。
const val AI_LYRICS_VAD_WINDOW_SAMPLES = 512
const val AI_LYRICS_VAD_THRESHOLD = 0.55f
const val AI_LYRICS_VAD_MIN_SILENCE_SECONDS = 0.60f
const val AI_LYRICS_VAD_MIN_SPEECH_SECONDS = 0.30f
const val AI_LYRICS_VAD_MAX_SPEECH_SECONDS = 20.0f
const val AI_LYRICS_INPUT_GAIN = 2.0f
const val AI_LYRICS_MAX_THREADS = 2

const val AI_DEFAULT_MODEL_ID = "sense-voice"

/** 已从模型列表移除的旧模型 id，启动时清理其残留目录以释放手机空间。 */
val AI_RETIRED_MODEL_IDS = listOf(
    "moonshine-tiny-en",
    "nemo-parakeet-tdt-v3",
    "nemo-fast-conformer-eu",
)

// 所有 ASR 模型共用的 Silero VAD（由 sherpa-onnx 内置 Silero 推理）。
const val AI_VAD_URL =
    "https://modelscope.cn/models/pengzhendong/silero-vad/resolve/master/silero_vad.onnx"
const val AI_VAD_BYTES = 2_327_524L
const val AI_VAD_SHA256 =
    "2623a2953f6ff3d2c1e61740c6cdb7168133479b267dfef114a4a3cc5bdd788f"
// Whisper-VAD ASMR 优先走 ModelScope 国内直连镜像（与官方文件同大小、同 SHA-256），
// 失败再回退 hf-mirror.net 与 HuggingFace 官方源。所有地址都会做固定大小与 SHA-256 校验。
const val AI_WHISPER_VAD_MODELSCOPE_URL =
    "https://modelscope.cn/models/iocalin/Whisper-Vad-EncDec-ASMR-onnx/resolve/master/model.onnx"
const val AI_WHISPER_VAD_MIRROR_URL =
    "https://hf-mirror.net/TransWithAI/Whisper-Vad-EncDec-ASMR-onnx/resolve/main/model.onnx"
const val AI_WHISPER_VAD_OFFICIAL_URL =
    "https://huggingface.co/TransWithAI/Whisper-Vad-EncDec-ASMR-onnx/resolve/main/model.onnx"
val AI_WHISPER_VAD_URLS = listOf(
    AI_WHISPER_VAD_MODELSCOPE_URL,
    AI_WHISPER_VAD_MIRROR_URL,
    AI_WHISPER_VAD_OFFICIAL_URL,
)
const val AI_WHISPER_VAD_BYTES = 119_137_398L
const val AI_WHISPER_VAD_SHA256 =
    "cd47513515766d57f740e3094440dbbca9ab87e026b9cf21540d7ad588c0e047"
const val AI_WHISPER_VAD_FREE_SPACE_BYTES = 200L * 1024L * 1024L

// FSMN-VAD（FunASR，中文优化）：模型约 0.5MB + CMVN 配置 8KB，均来自 ModelScope 官方仓库。
const val AI_FSMN_VAD_URL =
    "https://modelscope.cn/models/iic/speech_fsmn_vad_zh-cn-16k-common-onnx/resolve/master/model_quant.onnx"
const val AI_FSMN_VAD_BYTES = 506_744L
const val AI_FSMN_VAD_SHA256 =
    "5289eb2aa3c9af2d7a4284bcfa7c3ceb81d360814ed4203239b6c5d0569da8a1"
const val AI_FSMN_CMVN_URL =
    "https://modelscope.cn/models/iic/speech_fsmn_vad_zh-cn-16k-common-onnx/resolve/master/am.mvn"
const val AI_FSMN_CMVN_BYTES = 8_040L
const val AI_FSMN_CMVN_SHA256 =
    "6820fef9687708c4fc3fab2530179c8fcea6262daa25514380056cd8f6eb1754"
const val AI_FSMN_VAD_FREE_SPACE_BYTES = 10L * 1024L * 1024L

enum class AiVadKind(val id: String) {
    SILERO("silero"),
    WHISPER_ASMR("whisper_asmr"),
    FSMN_VAD("fsmn_vad");

    companion object {
        fun fromId(raw: String?): AiVadKind = entries.firstOrNull { it.id == raw } ?: SILERO
    }
}

enum class AiModelType {
    SENSE_VOICE,
    DOLPHIN,
    PARAFORMER,
    NEMO_TRANSDUCER,
    QWEN3_ASR,
    WHISPER,
}

/** 模型选择器分组：主要模型默认展示，更多场景折叠收纳低频模型。 */
enum class AiModelGroup {
    MAIN,
    MORE,
}

data class AiModelFileSpec(
    val fileName: String,
    val urls: List<String>,
    val expectedBytes: Long,
    val sha256: String,
)

data class AiModelSpec(
    val id: String,
    val type: AiModelType,
    @StringRes val nameRes: Int,
    val sizeMb: Int,
    @StringRes val coverageRes: Int,
    @StringRes val descriptionRes: Int,
    val files: List<AiModelFileSpec>,
    /** 选择器分组，默认属于主要模型。 */
    val group: AiModelGroup = AiModelGroup.MAIN,
    /** 模型训练时的特征维度，默认 80；Haas-ja 使用 128 维 fbank。 */
    val featureDim: Int = 80,
    /** 仅支持单一语言的模型固定输出语言，避免自动模式下语言标记为空。 */
    val fixedLanguage: String? = null,
    /** 没有 ModelScope 镜像，只能从 HuggingFace / hf-mirror 下载，需要代理。 */
    val requiresProxy: Boolean = false,
) {
    val totalBytes: Long get() = files.sumOf { it.expectedBytes }
}

object AiModelCatalog {
    private fun urls(
        repo: String,
        file: String,
        modelScopeRepo: String? = null,
    ): List<String> = buildList {
        if (modelScopeRepo != null) {
            add("https://modelscope.cn/models/$modelScopeRepo/resolve/master/$file")
        }
        add("https://hf-mirror.com/$repo/resolve/main/$file")
        add("https://huggingface.co/$repo/resolve/main/$file")
    }

    private fun file(
        repo: String,
        fileName: String,
        expectedBytes: Long,
        sha256: String,
        modelScopeRepo: String? = null,
    ) = AiModelFileSpec(
        fileName = fileName,
        urls = urls(repo, fileName, modelScopeRepo),
        expectedBytes = expectedBytes,
        sha256 = sha256,
    )

    private fun modelScopeFile(
        modelScopeRepo: String,
        remotePath: String,
        fileName: String,
        expectedBytes: Long,
        sha256: String,
    ) = AiModelFileSpec(
        fileName = fileName,
        urls = listOf("https://modelscope.cn/models/$modelScopeRepo/resolve/master/$remotePath"),
        expectedBytes = expectedBytes,
        sha256 = sha256,
    )

    private const val SENSE_VOICE_REPO =
        "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17"
    private const val SENSE_VOICE_MODELSCOPE_REPO =
        "pengzhendong/sherpa-onnx-sense-voice-zh-en-ja-ko-yue"
    private const val DOLPHIN_REPO =
        "csukuangfj/sherpa-onnx-dolphin-base-ctc-multi-lang-int8-2025-04-02"
    private const val PARAFORMER_REPO =
        "csukuangfj/sherpa-onnx-paraformer-zh-2024-03-09"
    private const val PARAFORMER_MODELSCOPE_REPO =
        "pengzhendong/sherpa-onnx-paraformer-zh"
    private const val PARAKEET_TDT_V2_REPO =
        "csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8"
    private const val PARAKEET_TDT_V2_MODELSCOPE_REPO =
        "kouichi1993/parakeet-tdt-v2-en-sherpa-onnx"
    private const val HAAS_JA_DIALOGUE_REPO =
        "mikasa0231/Haas-ja-v1.0-dialogue-onnx-quantized"
    private const val HAAS_JA_DIALOGUE_MODELSCOPE_REPO =
        "kouichi1993/haas-ja-dialogue-sherpa-onnx"
    private const val QWEN3_ASR_MODELSCOPE_REPO =
        "zengshuishui/Qwen3-ASR-onnx"
    private const val ANIME_WHISPER_REPO =
        "kouichi1993/anime-whisper-sherpa-onnx"

    val senseVoice = AiModelSpec(
        id = AI_DEFAULT_MODEL_ID,
        type = AiModelType.SENSE_VOICE,
        nameRes = R.string.music_ai_model_sense_voice_name,
        sizeMb = 229,
        coverageRes = R.string.music_ai_model_sense_voice_coverage,
        descriptionRes = R.string.music_ai_model_sense_voice_desc,
        files = listOf(
            file(
                SENSE_VOICE_REPO,
                "model.int8.onnx",
                239_233_841L,
                "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51",
                SENSE_VOICE_MODELSCOPE_REPO,
            ),
            file(
                SENSE_VOICE_REPO,
                "tokens.txt",
                315_894L,
                "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
                SENSE_VOICE_MODELSCOPE_REPO,
            ),
        ),
    )

    val dolphin = AiModelSpec(
        id = "dolphin-base",
        type = AiModelType.DOLPHIN,
        group = AiModelGroup.MORE,
        nameRes = R.string.music_ai_model_dolphin_name,
        sizeMb = 99,
        coverageRes = R.string.music_ai_model_dolphin_coverage,
        descriptionRes = R.string.music_ai_model_dolphin_desc,
        files = listOf(
            file(
                DOLPHIN_REPO,
                "model.int8.onnx",
                103_729_802L,
                "a3aa46c97f3f60f135ff949793cb05fabe7a0b3c484dc2e3cc699d354ee11b76",
                DOLPHIN_REPO,
            ),
            file(
                DOLPHIN_REPO,
                "tokens.txt",
                504_662L,
                "c3788261a51df1899ea4b210b552cd42139204de72c0ad60f6cebb199078872e",
                DOLPHIN_REPO,
            ),
        ),
    )

    val paraformer = AiModelSpec(
        id = "paraformer-zh",
        type = AiModelType.PARAFORMER,
        nameRes = R.string.music_ai_model_paraformer_name,
        sizeMb = 216,
        coverageRes = R.string.music_ai_model_paraformer_coverage,
        descriptionRes = R.string.music_ai_model_paraformer_desc,
        files = listOf(
            file(
                PARAFORMER_REPO,
                "model.int8.onnx",
                227_330_205L,
                "90bc03034ae1bef9575f8cc798cd1519c8be8aa9e8b458a033e32017ff4d584c",
                PARAFORMER_MODELSCOPE_REPO,
            ),
            file(
                PARAFORMER_REPO,
                "tokens.txt",
                75_354L,
                "6c0e3b35cece259829e6cb5b8d90d13db88f61ea3a2953d11898e4b2bfd7a2e2",
                PARAFORMER_MODELSCOPE_REPO,
            ),
        ),
    )

    // NVIDIA Parakeet-TDT 0.6B v2 英语专精（sherpa-onnx 官方 int8 导出，约 631 MB）。
    val parakeetTdtV2 = AiModelSpec(
        id = "parakeet-tdt-v2-en",
        type = AiModelType.NEMO_TRANSDUCER,
        nameRes = R.string.music_ai_model_parakeet_v2_name,
        sizeMb = 631,
        coverageRes = R.string.music_ai_model_parakeet_v2_coverage,
        descriptionRes = R.string.music_ai_model_parakeet_v2_desc,
        fixedLanguage = "en",
        files = listOf(
            file(
                PARAKEET_TDT_V2_REPO,
                "encoder.int8.onnx",
                652_282_309L,
                "92a10bd9c23936ea0566c29f963bc57c2a5df4261b6a8921c39abea66557ca8b",
                PARAKEET_TDT_V2_MODELSCOPE_REPO,
            ),
            file(
                PARAKEET_TDT_V2_REPO,
                "decoder.int8.onnx",
                7_257_753L,
                "4d097bae3bac5c96018d5293ba39f1b657296102b142affda40378f38b020f41",
                PARAKEET_TDT_V2_MODELSCOPE_REPO,
            ),
            file(
                PARAKEET_TDT_V2_REPO,
                "joiner.int8.onnx",
                1_739_080L,
                "77a29f3e5ac7d37074e0af465391b80f314015d5b97f0f90c6c7767f1d56f428",
                PARAKEET_TDT_V2_MODELSCOPE_REPO,
            ),
            file(
                PARAKEET_TDT_V2_REPO,
                "tokens.txt",
                9_384L,
                "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d",
                PARAKEET_TDT_V2_MODELSCOPE_REPO,
            ),
        ),
    )

    // Qwen3-ASR 0.6B：仅 ModelScope 提供逐文件直链（含 tokenizer 子目录），无对应 HuggingFace 仓库。
    val qwen3Asr = AiModelSpec(
        id = "qwen3-asr-0.6b",
        type = AiModelType.QWEN3_ASR,
        group = AiModelGroup.MORE,
        nameRes = R.string.music_ai_model_qwen3_name,
        sizeMb = 941,
        coverageRes = R.string.music_ai_model_qwen3_coverage,
        descriptionRes = R.string.music_ai_model_qwen3_desc,
        files = listOf(
            modelScopeFile(
                QWEN3_ASR_MODELSCOPE_REPO,
                "model_0.6B/conv_frontend.onnx",
                "conv_frontend.onnx",
                44_148_281L,
                "d22dc4423e0940e49884e903d2ea2f7e5567c14fc1aed97e4e26d6b8f208ef9e",
            ),
            modelScopeFile(
                QWEN3_ASR_MODELSCOPE_REPO,
                "model_0.6B/encoder.int8.onnx",
                "encoder.int8.onnx",
                182_491_662L,
                "60748d3e6744a57c9c91e1b17424a6c2990567e8adceb0783940c03ed98fa9d9",
            ),
            modelScopeFile(
                QWEN3_ASR_MODELSCOPE_REPO,
                "model_0.6B/decoder.int8.onnx",
                "decoder.int8.onnx",
                755_914_231L,
                "4f6885be5959ae26af3089d38ee7972c5fafbeeb1cf8d5e76eab6d8b61ca5771",
            ),
            modelScopeFile(
                QWEN3_ASR_MODELSCOPE_REPO,
                "tokenizer/vocab.json",
                "tokenizer/vocab.json",
                2_776_833L,
                "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910",
            ),
            modelScopeFile(
                QWEN3_ASR_MODELSCOPE_REPO,
                "tokenizer/merges.txt",
                "tokenizer/merges.txt",
                1_671_853L,
                "8831e4f1a044471340f7c0a83d7bd71306a5b867e95fd870f74d0c5308a904d5",
            ),
            modelScopeFile(
                QWEN3_ASR_MODELSCOPE_REPO,
                "tokenizer/tokenizer_config.json",
                "tokenizer/tokenizer_config.json",
                12_487L,
                "4942d005604266809309cabc9f4e9cb89ce855d59b14681fdc0e1cc62ea26c4c",
            ),
        ),
    )

    // DeNA Haas-ja-v1.0-dialogue：日语口语/对话特化，社区转好的 sherpa-onnx 量化版（约 480 MB）。
    val haasJaDialogue = AiModelSpec(
        id = "haas-ja-dialogue",
        type = AiModelType.NEMO_TRANSDUCER,
        nameRes = R.string.music_ai_model_haas_ja_name,
        sizeMb = 480,
        coverageRes = R.string.music_ai_model_haas_ja_coverage,
        descriptionRes = R.string.music_ai_model_haas_ja_desc,
        featureDim = 128,
        fixedLanguage = "ja",
        files = listOf(
            file(
                HAAS_JA_DIALOGUE_REPO,
                "encoder.quantized.onnx",
                42_261_250L,
                "2b301ce80878527bc52dec77ac620a20e077660f4ca7b90c0f829adea590ece0",
                HAAS_JA_DIALOGUE_MODELSCOPE_REPO,
            ),
            file(
                HAAS_JA_DIALOGUE_REPO,
                "encoder.data",
                410_744_064L,
                "294be28537630aa2e856f492cd67214c4da8f103989344c99fe4976da173e062",
                HAAS_JA_DIALOGUE_MODELSCOPE_REPO,
            ),
            file(
                HAAS_JA_DIALOGUE_REPO,
                "decoder.onnx",
                15_661_602L,
                "a4bcafebb27eec6512ccd101dae28bd41ec27986c27498e0ee437fac40de703f",
                HAAS_JA_DIALOGUE_MODELSCOPE_REPO,
            ),
            file(
                HAAS_JA_DIALOGUE_REPO,
                "joiner.onnx",
                12_158_641L,
                "76546009d99643f8605fdefa3effb4e5b428b707343c56aee0c5fbea49c5b6f0",
                HAAS_JA_DIALOGUE_MODELSCOPE_REPO,
            ),
            file(
                HAAS_JA_DIALOGUE_REPO,
                "tokens.txt",
                28_704L,
                "ec78b13c5d9f156cf0d5fdbd6b5aec5785680f319c92630c11d5d11b14b83a84",
                HAAS_JA_DIALOGUE_MODELSCOPE_REPO,
            ),
        ),
    )

    // litagin/anime-whisper 的 sherpa-onnx int8 转换版：日漫/Galgame 日语对白特化（约 938 MiB）。
    val animeWhisper = AiModelSpec(
        id = "anime-whisper",
        type = AiModelType.WHISPER,
        nameRes = R.string.music_ai_model_anime_whisper_name,
        sizeMb = 938,
        coverageRes = R.string.music_ai_model_anime_whisper_coverage,
        descriptionRes = R.string.music_ai_model_anime_whisper_desc,
        featureDim = 128,
        fixedLanguage = "ja",
        files = listOf(
            modelScopeFile(
                ANIME_WHISPER_REPO,
                "encoder.int8.onnx",
                "encoder.int8.onnx",
                668_053_301L,
                "6821ea6b669bee6e1702a7b820f5fd0ffd7f43ee19780322cfcf12304d39af07",
            ),
            modelScopeFile(
                ANIME_WHISPER_REPO,
                "decoder.int8.onnx",
                "decoder.int8.onnx",
                314_866_022L,
                "3313d689b43464a3cb1d04bf7830e9a37f20c2092c92896697be4891a3d4fa3d",
            ),
            modelScopeFile(
                ANIME_WHISPER_REPO,
                "tokens.txt",
                "tokens.txt",
                866_987L,
                "febeed8e568f92d9ca984580bc2e6b605b867dc5ba4486f9646de381b44a8226",
            ),
        ),
    )

    val models: List<AiModelSpec> = listOf(
        senseVoice,
        paraformer,
        parakeetTdtV2,
        haasJaDialogue,
        animeWhisper,
        qwen3Asr,
        dolphin,
    )

    val primaryModels: List<AiModelSpec>
        get() = models.filter { it.group == AiModelGroup.MAIN }

    val moreModels: List<AiModelSpec>
        get() = models.filter { it.group == AiModelGroup.MORE }

    fun find(id: String?): AiModelSpec? = models.firstOrNull { it.id == id }

    fun resolve(id: String?): AiModelSpec = find(id) ?: senseVoice
}

fun aiModelVersionFor(modelId: String): String {
    val spec = AiModelCatalog.resolve(modelId)
    return if (spec.id == AI_DEFAULT_MODEL_ID) AI_LYRICS_MODEL_VERSION else spec.id
}

fun aiParamsVersionFor(vad: AiVadKind): String =
    if (vad == AiVadKind.SILERO) {
        AI_LYRICS_PARAMS_VERSION
    } else {
        "$AI_LYRICS_PARAMS_VERSION-${vad.id}"
    }

data class AiVadSegment(
    val startSample: Int,
    val endSample: Int,
)

@Serializable
data class AiLyricToken(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

@Serializable
data class AiLyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val tokens: List<AiLyricToken>,
    /** SenseVoice 对该片段输出的语言标记；旧缓存或显式语言模式下可能为空。 */
    val sourceLanguage: String? = null,
)

@Serializable
data class AiProcessedInterval(
    val startMs: Long,
    val endMs: Long,
)

@Serializable
data class AiLyricsSnapshot(
    val schemaVersion: Int = 1,
    val audioPath: String,
    val fileSize: Long,
    val modifiedAt: Long,
    val durationMs: Long,
    val modelVersion: String,
    val language: String,
    val paramsVersion: String,
    val intervals: List<AiProcessedInterval> = emptyList(),
    val lines: List<AiLyricLine> = emptyList(),
    val ownsSrt: Boolean = false,
    val srtSha256: String? = null,
    /** 用户已确认可更新此视频的同名 SRT；清除本曲缓存或删除生成文件时撤销。 */
    val srtAutoUpdateApproved: Boolean = false,
    /** 本应用历史写入过的 SRT 哈希，用于识别译文模式变化后的自有文件。 */
    val srtKnownHashes: List<String> = emptyList(),
)

data class AiAudioIdentity(
    val path: String,
    val fileSize: Long,
    val modifiedAt: Long,
    val durationMs: Long,
) {
    val cacheKey: String
        get() = "${path.hashCode().toUInt().toString(16)}-$fileSize-$modifiedAt"
}

data class AiGenerationState(
    val mediaId: String = "",
    val audioKey: String = "",
    val running: Boolean = false,
    val processedMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentPositionMs: Long = 0L,
    val message: String? = null,
    val error: String? = null,
    val requiresOverwriteConfirmation: Boolean = false,
    val srtWritten: Boolean = false,
)

data class AiModelDownloadState(
    val status: AiModelStatus = AiModelStatus.NOT_DOWNLOADED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
) {
    val progress: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }
}

data class AiModelState(
    val models: Map<String, AiModelDownloadState> = emptyMap(),
    val whisperVad: AiModelDownloadState = AiModelDownloadState(),
    val fsmnVad: AiModelDownloadState = AiModelDownloadState(),
) {
    fun model(id: String): AiModelDownloadState =
        models[id] ?: AiModelDownloadState()
}

enum class AiModelStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    PREPARING,
    READY,
    ERROR,
    DELETING,
}

class AiLyricsException(message: String, cause: Throwable? = null) : Exception(message, cause)
