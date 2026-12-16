package dev.anilbeesetti.nextplayer.feature.player.ai

import dev.anilbeesetti.nextplayer.feature.player.ui.music.MusicLyricsParser
import org.junit.Assert.assertEquals
import org.junit.Test

class AiSrtInteropTest {

    @Test
    fun `generated SRT is read by existing lyrics parser`() {
        val lines = listOf(
            AiLyricLine(
                startMs = 1_000L,
                endMs = 2_500L,
                text = "你好 & 世界",
                tokens = listOf(
                    AiLyricToken("你好", 1_000L, 1_800L),
                    AiLyricToken(" & 世界", 1_800L, 2_500L),
                ),
            ),
            AiLyricLine(
                startMs = 61_000L,
                endMs = 62_000L,
                text = "second & line",
                tokens = listOf(AiLyricToken("second & line", 61_000L, 62_000L)),
            ),
        )

        val srt = AiSrtWriter.buildSrt(lines)

        val parsed = MusicLyricsParser.parse(srt, "srt")
        assertEquals(lines.size, parsed.size)
        assertEquals(1_000L, parsed[0].timeMs)
        assertEquals("你好 & 世界", parsed[0].text)
        assertEquals(61_000L, parsed[1].timeMs)
        assertEquals("second & line", parsed[1].text)
    }
}
