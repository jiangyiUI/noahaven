package dev.anilbeesetti.nextplayer.feature.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiLyricsTimelineTest {

    @Test
    fun `merges English SentencePiece subwords and preserves source offset`() {
        val line = AiLyricsTimeline.normalizeRecognition(
            rawText = " hello world",
            tokens = listOf(
                AiRawToken("▁hello", 0.2f),
                AiRawToken("▁world", 0.8f),
            ),
            segmentStartMs = 10_000L,
            segmentEndMs = 12_000L,
        )
        requireNotNull(line)
        assertEquals("hello world", line.text)
        assertEquals(10_200L, line.startMs)
        assertEquals(10_800L, line.tokens[1].startMs)
        assertEquals(11_040L, line.endMs)
    }

    @Test
    fun `merges non-space Chinese tokens without inserting spaces`() {
        val line = AiLyricsTimeline.normalizeRecognition(
            rawText = "你好",
            tokens = listOf(AiRawToken("你", 0f), AiRawToken("好", 0.4f)),
            segmentStartMs = 1_000L,
            segmentEndMs = 2_000L,
        )
        requireNotNull(line)
        assertEquals("你好", line.text)
        assertEquals(2, line.tokens.size)
    }

    @Test
    fun `splits one long vad segment into sentence lines using token timestamps`() {
        val lines = AiLyricsTimeline.normalizeRecognitionLines(
            rawText = "你好。世界。",
            tokens = listOf(
                AiRawToken("你", 0.5f),
                AiRawToken("好", 1.0f),
                AiRawToken("。", 1.5f),
                AiRawToken("世", 2.0f),
                AiRawToken("界", 2.5f),
                AiRawToken("。", 3.0f),
            ),
            segmentStartMs = 1_000L,
            segmentEndMs = 8_000L,
        )
        assertEquals(2, lines.size)
        assertEquals("你好。", lines[0].text)
        assertEquals(1_500L, lines[0].startMs)
        assertEquals(2_740L, lines[0].endMs)
        assertEquals("世界。", lines[1].text)
        assertEquals(3_000L, lines[1].startMs)
        assertEquals(4_240L, lines[1].endMs)
    }

    @Test
    fun `splits long punctuation-free lines by duration or length`() {
        val tokens = (0 until 20).map { index ->
            AiRawToken("字", index * 0.5f)
        }
        val lines = AiLyricsTimeline.normalizeRecognitionLines(
            rawText = "字".repeat(20),
            tokens = tokens,
            segmentStartMs = 0L,
            segmentEndMs = 12_000L,
        )
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.text.isNotEmpty() })
        assertTrue(lines.all { it.endMs > it.startMs })
        assertEquals(0L, lines.first().startMs)
        assertEquals(9_740L, lines.last().endMs)
    }

    @Test
    fun `does not extend line through silence until next line starts`() {
        val lines = AiLyricsTimeline.normalizeRecognitionLines(
            rawText = "第一句。第二句。",
            tokens = listOf(
                AiRawToken("第", 0f),
                AiRawToken("一", 0.2f),
                AiRawToken("句", 0.4f),
                AiRawToken("。", 0.6f),
                AiRawToken("第", 5f),
                AiRawToken("二", 5.2f),
                AiRawToken("句", 5.4f),
                AiRawToken("。", 5.6f),
            ),
            segmentStartMs = 0L,
            segmentEndMs = 10_000L,
        )

        assertEquals(2, lines.size)
        assertEquals(0L, lines[0].startMs)
        assertEquals(840L, lines[0].endMs)
        assertEquals(5_000L, lines[1].startMs)
        assertEquals(5_840L, lines[1].endMs)
    }

    @Test
    fun `minimum line duration never crosses next line start`() {
        val lines = AiLyricsTimeline.normalizeRecognitionLines(
            rawText = "啊。哦。",
            tokens = listOf(
                AiRawToken("啊", 0f),
                AiRawToken("。", 0.1f),
                AiRawToken("哦", 0.2f),
                AiRawToken("。", 0.3f),
            ),
            segmentStartMs = 0L,
            segmentEndMs = 5_000L,
        )

        assertEquals(2, lines.size)
        assertEquals(0L, lines[0].startMs)
        assertEquals(200L, lines[0].endMs)
        assertEquals(200L, lines[1].startMs)
        assertEquals(700L, lines[1].endMs)
    }

    @Test
    fun `migrates stretched legacy line and token endings without moving starts`() {
        val first = AiLyricLine(
            startMs = 1_000L,
            endMs = 9_000L,
            text = "第一句",
            tokens = listOf(
                AiLyricToken("第", 1_000L, 1_400L),
                AiLyricToken("一", 1_400L, 1_800L),
                AiLyricToken("句", 1_800L, 9_000L),
            ),
        )
        val second = AiLyricLine(
            startMs = 5_000L,
            endMs = 12_000L,
            text = "第二句",
            tokens = listOf(AiLyricToken("第二句", 5_000L, 12_000L)),
        )

        val migrated = AiLyricsTimeline.migrateLineEndings(listOf(second, first))

        assertEquals(listOf(1_000L, 5_000L), migrated.map { it.startMs })
        assertEquals(2_040L, migrated[0].endMs)
        assertEquals(listOf(1_240L, 1_640L, 2_040L), migrated[0].tokens.map { it.endMs })
        assertEquals(5_500L, migrated[1].endMs)
        assertEquals(5_240L, migrated[1].tokens.single().endMs)
    }

    @Test
    fun `fallback text without token timestamps keeps segment duration`() {
        val line = AiLyricsTimeline.normalizeRecognition(
            rawText = "没有 token 时间",
            tokens = emptyList(),
            segmentStartMs = 1_000L,
            segmentEndMs = 3_000L,
        )

        requireNotNull(line)
        assertEquals(1_000L, line.startMs)
        assertEquals(3_000L, line.endMs)
    }

    @Test
    fun `drops special tokens and returns null for empty result`() {
        assertNull(
            AiLyricsTimeline.normalizeRecognition(
                rawText = "<|HAPPY|>",
                tokens = listOf(AiRawToken("<|HAPPY|>", 0f)),
                segmentStartMs = 0L,
                segmentEndMs = 1_000L,
            ),
        )
    }

    @Test
    fun `sorts and replaces only lines from regenerated block`() {
        val old = AiLyricLine(10_000, 11_000, "old", emptyList())
        val outside = AiLyricLine(50_000, 51_000, "outside", emptyList())
        val first = AiLyricLine(20_000, 21_000, "first", emptyList())
        val second = AiLyricLine(15_000, 16_000, "second", emptyList())

        val merged = AiLyricsTimeline.mergeLines(
            existing = listOf(old, outside),
            incoming = listOf(first, second),
            blockStartMs = 10_000L,
            blockEndMs = 40_000L,
        )

        assertEquals(listOf(second, first, outside), merged)
    }

    @Test
    fun `merges overlapping processed intervals and finds nearest gap`() {
        val intervals = AiLyricsTimeline.mergeIntervals(
            listOf(
                AiProcessedInterval(20_000, 30_000),
                AiProcessedInterval(0, 10_000),
                AiProcessedInterval(9_000, 21_000),
            ),
        )
        assertEquals(0L, intervals.first().startMs)
        assertEquals(30_000L, intervals.single().endMs)
        assertNull(AiLyricsTimeline.nextGapStartMs(intervals, 25_000, 30_000))
        assertEquals(40_000L, AiLyricsTimeline.nextGapStartMs(intervals, 40_000, 60_000))
    }

    @Test
    fun `formats SRT timestamps`() {
        assertEquals("01:02:03,004", AiSrtWriter.formatSrtTime(3_723_004L))
    }

    @Test
    fun `srt contains ordered numbered cues with line text`() {
        val later = AiLyricLine(
            startMs = 5_000L,
            endMs = 6_000L,
            text = "later",
            tokens = listOf(AiLyricToken("later", 5_000L, 6_000L)),
        )
        val special = AiLyricLine(
            startMs = 1_000L,
            endMs = 2_000L,
            text = "A & <B>",
            tokens = listOf(AiLyricToken("A & <B>", 1_000L, 2_000L)),
        )

        val srt = AiSrtWriter.buildSrt(listOf(later, special))

        assertTrue(srt.startsWith("1\n00:00:01,000 --> 00:00:02,000\nA & <B>\n\n2\n"))
        assertTrue(srt.contains("00:00:05,000 --> 00:00:06,000\nlater"))
    }

    @Test
    fun `srt clamps cue end to next line start`() {
        val first = AiLyricLine(
            startMs = 1_000L,
            endMs = 4_000L,
            text = "first",
            tokens = emptyList(),
        )
        val second = AiLyricLine(
            startMs = 2_500L,
            endMs = 3_000L,
            text = "second",
            tokens = emptyList(),
        )

        val srt = AiSrtWriter.buildSrt(listOf(second, first))

        assertTrue(srt.contains("1\n00:00:01,000 --> 00:00:02,500\nfirst"))
        assertTrue(srt.contains("2\n00:00:02,500 --> 00:00:03,000\nsecond"))
    }
}
