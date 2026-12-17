package dev.anilbeesetti.nextplayer.feature.player.ui.video

import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoAiSubtitleTimingTest {

    @Test
    fun `empty timeline has no active line`() {
        assertNull(findActiveAiSubtitleLine(emptyList(), 1_000L))
    }

    @Test
    fun `selects latest started line and clears after end hold`() {
        val lines = listOf(line(0L, 1_000L, "first"), line(2_000L, 3_000L, "second"))
        assertEquals("first", findActiveAiSubtitleLine(lines, 500L)?.text)
        assertEquals("first", findActiveAiSubtitleLine(lines, 1_200L)?.text)
        assertNull(findActiveAiSubtitleLine(lines, 1_400L))
        assertEquals("second", findActiveAiSubtitleLine(lines, 2_500L)?.text)
    }

    @Test
    fun `seek backward does not keep future line`() {
        val lines = listOf(line(0L, 1_000L, "first"), line(60_000L, 61_000L, "future"))
        assertEquals("first", findActiveAiSubtitleLine(lines, 500L)?.text)
        assertNull(findActiveAiSubtitleLine(lines, 30_000L))
    }

    @Test
    fun `small early offset can show upcoming line`() {
        val lines = listOf(line(1_000L, 2_000L, "next"))
        assertEquals("next", findActiveAiSubtitleLine(lines, 940L)?.text)
        assertNull(findActiveAiSubtitleLine(lines, 900L))
    }

    private fun line(startMs: Long, endMs: Long, text: String) = AiLyricLine(
        startMs = startMs,
        endMs = endMs,
        text = text,
        tokens = emptyList(),
    )
}
