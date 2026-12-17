package dev.anilbeesetti.nextplayer.feature.player.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiLyricsSnapshotSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `legacy snapshot without approval field defaults to false`() {
        val legacy = """
            {
              "schemaVersion": 1,
              "audioPath": "/storage/video.mp4",
              "fileSize": 123,
              "modifiedAt": 456,
              "durationMs": 1000,
              "modelVersion": "m",
              "language": "auto",
              "paramsVersion": "p",
              "ownsSrt": true,
              "srtSha256": "abc"
            }
        """.trimIndent()

        val snapshot = json.decodeFromString<AiLyricsSnapshot>(legacy)

        assertTrue(snapshot.ownsSrt)
        assertFalse(snapshot.srtAutoUpdateApproved)
    }

    @Test
    fun `approval survives serialization round trip`() {
        val snapshot = snapshot().copy(
            ownsSrt = true,
            srtSha256 = "abc",
            srtAutoUpdateApproved = true,
        )

        val restored = json.decodeFromString<AiLyricsSnapshot>(json.encodeToString(snapshot))

        assertTrue(restored.srtAutoUpdateApproved)
    }

    private fun snapshot() = AiLyricsSnapshot(
        audioPath = "/storage/video.mp4",
        fileSize = 123L,
        modifiedAt = 456L,
        durationMs = 1_000L,
        modelVersion = "m",
        language = "auto",
        paramsVersion = "p",
    )
}
