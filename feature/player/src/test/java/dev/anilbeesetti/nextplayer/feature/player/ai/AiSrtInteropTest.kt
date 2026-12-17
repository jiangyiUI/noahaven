package dev.anilbeesetti.nextplayer.feature.player.ai

import dev.anilbeesetti.nextplayer.feature.player.ui.music.MusicLyricsFiles
import dev.anilbeesetti.nextplayer.feature.player.ui.music.MusicLyricsParser
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `AI subtitle file is skipped by same-name lyrics auto loading`() {
        val dir = Files.createTempDirectory("ai-srt").toFile()
        try {
            val audio = File(dir, "song.mp3").apply { writeBytes(ByteArray(0)) }
            val aiFile = File(dir, "song$AI_SUBTITLE_FILE_SUFFIX").apply {
                writeText(AiSrtWriter.buildSrt(sampleLines()))
            }
            assertEquals("song.noa-ai.srt", aiFile.name)
            assertNull(MusicLyricsFiles.findForSong(audio.path))
            assertEquals(
                2,
                MusicLyricsParser.parse(aiFile.readText(), aiFile.extension).size,
            )

            val userFile = File(dir, "song.srt").apply {
                writeText(aiFile.readText(Charsets.UTF_8))
            }
            assertEquals(userFile, MusicLyricsFiles.findForSong(audio.path))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `legacy owned same-name SRT is migrated to marked AI subtitle`() {
        val dir = Files.createTempDirectory("ai-srt-legacy").toFile()
        try {
            val audio = File(dir, "movie.mp4").apply { writeBytes(ByteArray(0)) }
            val legacy = File(dir, "movie.srt").apply {
                writeText(AiSrtWriter.buildSrt(sampleLines()))
            }
            val hash = AiLyricsStore.sha256(legacy)

            assertTrue(migrateLegacyAiSubtitle(audio.path, listOf(hash)))
            assertFalse(legacy.exists())
            val migrated = File(dir, "movie.noa-ai.srt")
            assertTrue(migrated.isFile)
            assertEquals(hash, AiLyricsStore.sha256(migrated))
            assertFalse(migrateLegacyAiSubtitle(audio.path, listOf(hash)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `foreign same-name SRT is not migrated`() {
        val dir = Files.createTempDirectory("ai-srt-user").toFile()
        try {
            val audio = File(dir, "movie.mp4").apply { writeBytes(ByteArray(0)) }
            val userFile = File(dir, "movie.srt").apply { writeText("user subtitle") }

            assertFalse(migrateLegacyAiSubtitle(audio.path, listOf("unrelated-hash")))
            assertTrue(userFile.exists())
            assertFalse(File(dir, "movie.noa-ai.srt").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun sampleLines(): List<AiLyricLine> = listOf(
        AiLyricLine(
            startMs = 1_000L,
            endMs = 2_000L,
            text = "你好",
            tokens = listOf(AiLyricToken("你好", 1_000L, 2_000L)),
        ),
        AiLyricLine(
            startMs = 3_000L,
            endMs = 4_000L,
            text = "world",
            tokens = listOf(AiLyricToken("world", 3_000L, 4_000L)),
        ),
    )
}
