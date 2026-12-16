package dev.anilbeesetti.nextplayer.feature.player.ui.music

import org.junit.Assert.assertEquals
import org.junit.Test

class AiLyricsPresentationTest {

    @Test
    fun `token fill is empty before first token`() {
        assertEquals(0, AiLyricTiming.readCharacterCount("你", 1_000L, 2_000L, 900L))
    }

    @Test
    fun `token fill follows seek position and recomputes backwards`() {
        assertEquals(1, AiLyricTiming.readCharacterCount("你", 1_000L, 2_000L, 1_550L))
        assertEquals(1, AiLyricTiming.readCharacterCount("你", 1_000L, 2_000L, 2_100L))
        assertEquals(0, AiLyricTiming.readCharacterCount("好", 2_000L, 3_000L, 2_100L))
        assertEquals(0, AiLyricTiming.readCharacterCount("好", 2_000L, 3_000L, 1_500L))
    }

    @Test
    fun `all characters are read after last token`() {
        assertEquals(1, AiLyricTiming.readCharacterCount("你", 1_000L, 2_000L, 4_000L))
        assertEquals(1, AiLyricTiming.readCharacterCount("好", 2_000L, 3_000L, 4_000L))
    }
}
