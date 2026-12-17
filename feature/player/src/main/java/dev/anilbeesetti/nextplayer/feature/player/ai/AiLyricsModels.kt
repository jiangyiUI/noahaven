package dev.anilbeesetti.nextplayer.feature.player.ai

import java.io.File
import kotlinx.serialization.Serializable

const val AI_LYRICS_MODEL_VERSION = "sensevoice-small-int8-2024-07-17"
const val AI_LYRICS_PARAMS_VERSION = "asmr-v6"
const val AI_LYRICS_SAMPLE_RATE = 16_000
const val AI_LYRICS_CHUNK_MS = 45_000L
const val AI_LYRICS_BLOCK_MS = 30_000L
const val AI_LYRICS_VAD_WINDOW_SAMPLES = 512
const val AI_LYRICS_VAD_THRESHOLD = 0.35f
const val AI_LYRICS_VAD_MIN_SILENCE_SECONDS = 0.60f
const val AI_LYRICS_VAD_MIN_SPEECH_SECONDS = 0.20f
const val AI_LYRICS_VAD_MAX_SPEECH_SECONDS = 8.0f
const val AI_LYRICS_INPUT_GAIN = 2.0f
const val AI_LYRICS_MAX_THREADS = 2

// 国内可直连的 ModelScope 镜像（GitHub Releases 在境内基本不可用）。
// 逐文件下载，大小与 SHA-256 均在本机完整下载后实测校验。
const val AI_MODEL_BASE_URL =
    "https://modelscope.cn/models/pengzhendong/sherpa-onnx-sense-voice-zh-en-ja-ko-yue" +
        "/resolve/master"
const val AI_MODEL_URL = "$AI_MODEL_BASE_URL/model.int8.onnx"
const val AI_MODEL_BYTES = 239_233_841L
const val AI_MODEL_SHA256 =
    "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"
const val AI_TOKENS_URL = "$AI_MODEL_BASE_URL/tokens.txt"
const val AI_TOKENS_BYTES = 315_894L
const val AI_TOKENS_SHA256 =
    "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"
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
const val AI_MODEL_FREE_SPACE_BYTES = 600L * 1024L * 1024L
const val AI_WHISPER_VAD_FREE_SPACE_BYTES = 200L * 1024L * 1024L

enum class AiVadKind(val id: String) {
    SILERO("silero"),
    WHISPER_ASMR("whisper_asmr");

    companion object {
        fun fromId(raw: String?): AiVadKind = entries.firstOrNull { it.id == raw } ?: SILERO
    }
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

data class AiModelState(
    val status: AiModelStatus = AiModelStatus.NOT_DOWNLOADED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
    val whisperVadStatus: AiModelStatus = AiModelStatus.NOT_DOWNLOADED,
    val whisperVadDownloadedBytes: Long = 0L,
    val whisperVadTotalBytes: Long = 0L,
    val whisperVadError: String? = null,
) {
    val progress: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }

    val whisperVadProgress: Float?
        get() = if (whisperVadTotalBytes > 0L) {
            (whisperVadDownloadedBytes.toFloat() / whisperVadTotalBytes).coerceIn(0f, 1f)
        } else {
            null
        }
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

data class AiModelFile(
    val file: File,
    val expectedSize: Long,
    val sha256: String?,
)
