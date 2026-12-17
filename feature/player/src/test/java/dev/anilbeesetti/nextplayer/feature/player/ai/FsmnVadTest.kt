package dev.anilbeesetti.nextplayer.feature.player.ai

import java.io.File
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FsmnVadTest {
    @Test
    fun `fsmn frontend matches funasr reference features`() {
        val resource = requireNotNull(javaClass.classLoader?.getResource("fsmn_am.mvn"))
        val extractor = FsmnVadFeatureExtractor.fromFile(File(resource.toURI()).absolutePath)
        val features = extractor.extract(referenceWaveform())

        assertEquals(408, features.size)
        val expectedRows = mapOf(
            0 to floatArrayOf(-3.778208f, -3.791547f, -3.903723f, -4.006125f, -4.089665f),
            50 to floatArrayOf(-0.126887f, -0.297777f, -0.208463f, -0.167205f, -0.180105f),
            100 to floatArrayOf(0.792844f, 0.626579f, 0.388511f, 0.293760f, 0.814968f),
            300 to floatArrayOf(0.493322f, 0.350409f, 0.010118f, 0.104036f, 0.098095f),
        )
        for ((row, expected) in expectedRows) {
            for (column in expected.indices) {
                assertEquals(
                    "row=$row column=$column",
                    expected[column],
                    features[row][column],
                    0.01f,
                )
            }
        }
        assertEquals(-4.174867f, features[0][399], 0.01f)
    }

    @Test
    fun `fsmn state machine matches funasr offline segmentation`() {
        val frameCount = 300
        val scores = Array(frameCount) { frame ->
            FloatArray(248).also { row ->
                row[0] = if (frame in 50 until 120 || frame in 180 until 250) {
                    0.05f
                } else {
                    0.95f
                }
            }
        }
        val waveform = FloatArray((frameCount - 1) * 160 + 400)
        val segments = FsmnVadStateMachine().processChunk(
            scores = scores,
            waveform = waveform,
            isFinal = true,
            maxEndSil = 800,
        )
        assertEquals(
            listOf(
                AiVadSegment(240 * 16, 1360 * 16),
                AiVadSegment(1640 * 16, 3000 * 16),
            ),
            segments,
        )
        assertTrue(segments[1].endSample > segments[0].endSample)
    }

    private fun referenceWaveform(): FloatArray {
        val sampleRate = 16_000
        val parts = listOf(
            silence(0.5) to 0,
            tone(1.2, 220) to 0,
            silence(1.0) to 0,
            tone(0.8, 330) to 0,
            silence(0.6) to 0,
        )
        val result = FloatArray(parts.sumOf { it.first.size })
        var offset = 0
        for ((part, _) in parts) {
            part.copyInto(result, offset)
            offset += part.size
        }
        assertEquals(sampleRate, 16_000)
        return result
    }

    private fun silence(duration: Double): FloatArray = FloatArray((16_000 * duration).toInt())

    private fun tone(duration: Double, frequency: Int): FloatArray {
        val sampleRate = 16_000
        val count = (sampleRate * duration).toInt()
        return FloatArray(count) { index ->
            val t = index.toDouble() / sampleRate
            val env = min(1.0, min(t * 20.0, (duration - t) * 20.0))
            val value = env * (
                sin(2.0 * PI * frequency * t) +
                    0.5 * sin(2.0 * PI * 2 * frequency * t) +
                    0.25 * sin(2.0 * PI * 3 * frequency * t)
                )
            (0.25 * value).toFloat()
        }
    }
}
