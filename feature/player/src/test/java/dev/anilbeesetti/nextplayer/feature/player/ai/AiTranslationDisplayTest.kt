package dev.anilbeesetti.nextplayer.feature.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTranslationDisplayTest {

    private val original = "你好"
    private val translated = "Hello"

    @Test
    fun `bilingual puts translation first and original second`() {
        val result = AiTranslationDisplay.resolve(
            original,
            translated,
            AiLyricsDisplayMode.BILINGUAL,
        )
        assertEquals("Hello", result.primary)
        assertEquals("你好", result.secondary)
    }

    @Test
    fun `translation only and original only select expected text`() {
        assertEquals(
            "Hello",
            AiTranslationDisplay.resolve(
                original,
                translated,
                AiLyricsDisplayMode.TRANSLATION_ONLY,
            ).primary,
        )
        val originalOnly = AiTranslationDisplay.resolve(
            original,
            translated,
            AiLyricsDisplayMode.ORIGINAL_ONLY,
        )
        assertEquals("你好", originalOnly.primary)
        assertNull(originalOnly.secondary)
    }

    @Test
    fun `missing blank or unchanged translation falls back to original`() {
        listOf(null, "", "  ", original).forEach { translation ->
            val translationOnly = AiTranslationDisplay.resolve(
                original,
                translation,
                AiLyricsDisplayMode.TRANSLATION_ONLY,
            )
            assertEquals(original, translationOnly.primary)
            assertNull(translationOnly.secondary)
            val bilingual = AiTranslationDisplay.resolve(
                original,
                translation,
                AiLyricsDisplayMode.BILINGUAL,
            )
            assertEquals(original, bilingual.primary)
            assertNull(bilingual.secondary)
        }
    }

    @Test
    fun `language mapping and cache keys are stable and isolated`() {
        assertEquals("zh", aiSourceLanguageToMlKit("yue"))
        assertEquals("zh", aiSourceLanguageToMlKit("zh"))
        assertNull(aiSourceLanguageToMlKit("auto"))
        assertFalse(AiTranslationDisplay.isValidTranslation("嗯", "嗯"))
        assertTrue(AiTranslationDisplay.isValidTranslation("你好", "Hello"))

        val key = AiTranslationKeys.cacheKey("zh", "en", original)
        assertEquals(key, AiTranslationKeys.cacheKey("zh", "en", original))
        assertFalse(key == AiTranslationKeys.cacheKey("ja", "en", original))
        assertFalse(key == AiTranslationKeys.cacheKey("zh", "ja", original))
        assertFalse(key == AiTranslationKeys.cacheKey("zh", "en", "再见"))
    }
}
