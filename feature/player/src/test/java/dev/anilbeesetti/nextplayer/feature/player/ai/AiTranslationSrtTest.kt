package dev.anilbeesetti.nextplayer.feature.player.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class AiTranslationSrtTest {

    private val line = AiLyricLine(
        startMs = 1_000L,
        endMs = 3_000L,
        text = "你好",
        tokens = emptyList(),
    )
    private val translations = mapOf(AiTranslationKeys.lineKey(line) to "Hello")

    @Test
    fun `bilingual srt has translation first and original second`() {
        val srt = AiSrtWriter.buildSrt(
            lines = listOf(line),
            translations = translations,
            displayMode = AiLyricsDisplayMode.BILINGUAL,
        )
        assertTrue(
            srt.contains(
                "1\n00:00:01,000 --> 00:00:03,000\nHello\n你好",
            ),
        )
    }

    @Test
    fun `translation only and original only srt contain one text line`() {
        val translated = AiSrtWriter.buildSrt(
            lines = listOf(line),
            translations = translations,
            displayMode = AiLyricsDisplayMode.TRANSLATION_ONLY,
        )
        assertTrue(translated.endsWith("\nHello\n"))
        assertTrue(!translated.contains("你好"))

        val original = AiSrtWriter.buildSrt(
            lines = listOf(line),
            translations = translations,
            displayMode = AiLyricsDisplayMode.ORIGINAL_ONLY,
        )
        assertTrue(original.endsWith("\n你好\n"))
        assertTrue(!original.contains("Hello"))
    }

    @Test
    fun `missing translation falls back to original in translated modes`() {
        val srt = AiSrtWriter.buildSrt(
            lines = listOf(line),
            translations = emptyMap(),
            displayMode = AiLyricsDisplayMode.BILINGUAL,
        )
        assertTrue(srt.endsWith("\n你好\n"))
        assertTrue(!srt.contains("你好\n你好"))
    }
}
