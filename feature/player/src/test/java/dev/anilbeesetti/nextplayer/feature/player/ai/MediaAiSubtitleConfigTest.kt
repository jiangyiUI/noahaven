package dev.anilbeesetti.nextplayer.feature.player.ai

import dev.anilbeesetti.nextplayer.core.model.MEDIA_AI_KIND_MUSIC
import dev.anilbeesetti.nextplayer.core.model.MEDIA_AI_KIND_VIDEO
import dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_MLKIT
import dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_VOXNEXUS
import dev.anilbeesetti.nextplayer.core.model.MediaAiSubtitleConfig
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.mediaAiSubtitleConfig
import dev.anilbeesetti.nextplayer.core.model.mediaAiSubtitleKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaAiSubtitleConfigTest {

    @Test
    fun `new media defaults to disabled even if legacy global switch was on`() {
        val preferences = ApplicationPreferences(musicAiLyricsEnabled = true)

        val config = preferences.mediaAiSubtitleConfig(MEDIA_AI_KIND_VIDEO, "video-1")

        assertFalse(config.enabled)
        assertFalse(config.translationEnabled)
        assertEquals(TRANSLATION_ENGINE_VOXNEXUS, config.translationEngine)
    }

    @Test
    fun `explicit ML Kit choice remains unchanged`() {
        val key = mediaAiSubtitleKey(MEDIA_AI_KIND_VIDEO, "video-mlkit")
        val preferences = ApplicationPreferences(
            mediaAiSubtitleConfigs = mapOf(
                key to MediaAiSubtitleConfig(translationEngine = TRANSLATION_ENGINE_MLKIT),
            ),
        )

        val config = preferences.mediaAiSubtitleConfig(MEDIA_AI_KIND_VIDEO, "video-mlkit")

        assertEquals(TRANSLATION_ENGINE_MLKIT, config.translationEngine)
    }

    @Test
    fun `unsupported VoxNexus target falls back to Chinese`() {
        val config = MediaAiSubtitleConfig(targetLanguage = "af")
            .withSupportedTranslationTarget()

        assertEquals("zh", config.targetLanguage)
    }

    @Test
    fun `different media have independent configs and namespaces`() {
        val videoKey = mediaAiSubtitleKey(MEDIA_AI_KIND_VIDEO, "same-id")
        val musicKey = mediaAiSubtitleKey(MEDIA_AI_KIND_MUSIC, "same-id")
        val preferences = ApplicationPreferences(
            mediaAiSubtitleConfigs = mapOf(
                videoKey to MediaAiSubtitleConfig(
                    enabled = true,
                    language = "ja",
                    vad = "whisper_asmr",
                    translationEnabled = true,
                    targetLanguage = "zh",
                    displayMode = "translation_only",
                ),
                musicKey to MediaAiSubtitleConfig(enabled = false, language = "en"),
            ),
        )

        val video = preferences.mediaAiSubtitleConfig(MEDIA_AI_KIND_VIDEO, "same-id")
        val music = preferences.mediaAiSubtitleConfig(MEDIA_AI_KIND_MUSIC, "same-id")

        assertEquals("ja", video.language)
        assertEquals("whisper_asmr", video.vad)
        assertEquals("translation_only", video.displayMode)
        assertEquals("en", music.language)
        assertFalse(music.enabled)
        assertNotEquals(video, music)
    }

    @Test
    fun `unconfigured media inherits language defaults but remains off`() {
        val preferences = ApplicationPreferences(
            musicAiLyricsLanguage = "ko",
            musicAiLyricsVad = "whisper_asmr",
            musicAiLyricsModel = "paraformer-zh",
            musicAiTranslationTargetLanguage = "ja",
            musicAiLyricsDisplayMode = "bilingual",
        )

        val config = preferences.mediaAiSubtitleConfig(MEDIA_AI_KIND_MUSIC, "song-2")

        assertEquals("ko", config.language)
        assertEquals("whisper_asmr", config.vad)
        assertEquals("paraformer-zh", config.model)
        assertEquals("ja", config.targetLanguage)
        assertFalse(config.enabled)
    }

    @Test
    fun `saved per-media model overrides global default`() {
        val key = mediaAiSubtitleKey(MEDIA_AI_KIND_VIDEO, "video-model")
        val preferences = ApplicationPreferences(
            musicAiLyricsModel = "dolphin-base",
            mediaAiSubtitleConfigs = mapOf(
                key to MediaAiSubtitleConfig(model = "nemo-parakeet-tdt-v3"),
            ),
        )

        val video = preferences.mediaAiSubtitleConfig(MEDIA_AI_KIND_VIDEO, "video-model")
        val other = preferences.mediaAiSubtitleConfig(MEDIA_AI_KIND_VIDEO, "video-other")

        assertEquals("nemo-parakeet-tdt-v3", video.model)
        assertEquals("dolphin-base", other.model)
    }
}
