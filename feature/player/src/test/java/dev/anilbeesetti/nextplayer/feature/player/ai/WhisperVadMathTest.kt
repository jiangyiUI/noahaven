package dev.anilbeesetti.nextplayer.feature.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperVadMathTest {

    @Test
    fun `basic speech segment`() {
        val probs = FloatArray(10) { 0f } + FloatArray(30) { 0.6f } + FloatArray(10) { 0f }
        assertSegments(probs, listOf(9 to 41))
    }

    @Test
    fun `hysteresis keeps segment across medium probability`() {
        val probs = FloatArray(5) { 0f } +
            FloatArray(15) { 0.55f } +
            FloatArray(3) { 0.2f } +
            FloatArray(10) { 0.45f } +
            FloatArray(20) { 0.5f } +
            FloatArray(20) { 0.1f }
        assertSegments(probs, listOf(4 to 54))
    }

    @Test
    fun `long speech is split at max duration`() {
        val probs = FloatArray(1500) { 0.7f }
        assertSegments(
            probs,
            listOf(0 to 350, 350 to 700, 700 to 1001, 1001 to 1352, 1352 to 1500),
        )
    }

    @Test
    fun `long speech is split at probability valley`() {
        val probs = FloatArray(700) { 0.7f }
        for (i in 300..302) probs[i] = 0.1f
        assertSegments(probs, listOf(0 to 302, 302 to 652, 652 to 700))
    }

    @Test
    fun `quiet onset before trigger is backtracked`() {
        val probs = FloatArray(10) { 0f } +
            FloatArray(8) { 0.32f } +
            FloatArray(30) { 0.6f } +
            FloatArray(20) { 0.1f }
        assertSegments(probs, listOf(9 to 49))
    }

    @Test
    fun `short bursts are dropped`() {
        val tooShort = FloatArray(100) { 0.1f } +
            FloatArray(5) { 0.52f } +
            FloatArray(100) { 0.1f }
        assertSegments(tooShort, emptyList())

        val padMerge = FloatArray(10) { 0f } +
            FloatArray(8) { 0.51f } +
            FloatArray(10) { 0.1f } +
            FloatArray(8) { 0.51f } +
            FloatArray(10) { 0f }
        assertSegments(padMerge, emptyList())
    }

    @Test
    fun `silent chunk produces normalized mel features`() {
        val features = WhisperMelExtractor().extract(FloatArray(WHISPER_VAD_CHUNK_SAMPLES))
        assertEquals(WHISPER_VAD_MEL_BINS * WHISPER_VAD_MEL_FRAMES, features.size)
        assertTrue(features.all { kotlin.math.abs(it + 1.5f) < 1e-3f })
    }

    private fun assertSegments(probs: FloatArray, expected: List<Pair<Int, Int>>) {
        val actual = whisperVadFrameSegments(probs, probs.size)
            .map { it[0] to it[1] }
        assertEquals(expected, actual)
    }
}
