package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

/** 单个视频或歌曲的 AI 字幕设置；未保存过的媒体默认关闭 AI。 */
@Serializable
data class MediaAiSubtitleConfig(
    val enabled: Boolean = false,
    val language: String = "auto",
    val vad: String = "silero",
    val model: String = AI_DEFAULT_RECOGNITION_MODEL,
    val translationEnabled: Boolean = false,
    val translationEngine: String = TRANSLATION_ENGINE_VOXNEXUS,
    val targetLanguage: String = "zh",
    val displayMode: String = "bilingual",
)

const val AI_DEFAULT_RECOGNITION_MODEL = "sense-voice"

const val TRANSLATION_ENGINE_MLKIT = "mlkit"
const val TRANSLATION_ENGINE_VOXNEXUS = "voxnexus"

val AI_TRANSLATION_ENGINE_IDS = setOf(TRANSLATION_ENGINE_MLKIT, TRANSLATION_ENGINE_VOXNEXUS)

const val MEDIA_AI_KIND_MUSIC = "music"
const val MEDIA_AI_KIND_VIDEO = "video"

fun mediaAiSubtitleKey(kind: String, mediaId: String): String = "$kind:$mediaId"

/** 未单独配置过的媒体默认关闭；语言等偏好沿用旧全局值作为初始默认。 */
fun ApplicationPreferences.mediaAiSubtitleConfig(
    kind: String,
    mediaId: String,
): MediaAiSubtitleConfig {
    mediaAiSubtitleConfigs[mediaAiSubtitleKey(kind, mediaId)]?.let { saved ->
        return saved.copy(
            model = saved.model.takeIf { it.isNotBlank() } ?: AI_DEFAULT_RECOGNITION_MODEL,
            translationEngine = saved.translationEngine.takeIf {
                it in AI_TRANSLATION_ENGINE_IDS
            } ?: TRANSLATION_ENGINE_VOXNEXUS,
        )
    }
    return MediaAiSubtitleConfig(
        enabled = false,
        language = musicAiLyricsLanguage,
        vad = musicAiLyricsVad,
        model = musicAiLyricsModel.takeIf { it.isNotBlank() } ?: AI_DEFAULT_RECOGNITION_MODEL,
        translationEnabled = false,
        targetLanguage = musicAiTranslationTargetLanguage,
        displayMode = musicAiLyricsDisplayMode,
    )
}
