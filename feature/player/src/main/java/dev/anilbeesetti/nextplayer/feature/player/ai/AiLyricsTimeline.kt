package dev.anilbeesetti.nextplayer.feature.player.ai

import kotlin.math.max

internal data class AiRawToken(
    val text: String,
    val timestampSec: Float,
)

internal object AiLyricsTimeline {

    private val SPECIAL_TOKEN = Regex("^<\\|[^|]*\\|>$")
    private val SPECIAL_MARKUP = Regex("<\\|[^|]*\\|>")
    private val LATIN_WORD = Regex("[A-Za-z0-9]")

    private const val MAX_LINE_DURATION_MS = 7_000L
    private const val MAX_LINE_CHARS = 22
    // 英文/拉丁文本按整句成行，避免一句话被 22 字符/7 秒切成多个小行后分别翻译。
    private const val MAX_LATIN_LINE_DURATION_MS = 30_000L
    private const val MAX_LATIN_LINE_CHARS = 300
    // 日文按整句成行，保留 60 字/15 秒兜底，防止 ASR 漏句号时超长段长时间占屏。
    private const val MAX_JAPANESE_LINE_DURATION_MS = 15_000L
    private const val MAX_JAPANESE_LINE_CHARS = 60
    private const val TOKEN_HOLD_MS = 240L
    private const val MIN_LINE_DURATION_MS = 500L
    private const val STRONG_END_CHARS = "。！？!?；;…."
    private const val WEAK_END_CHARS = "，,、：:"
    private const val PUNCTUATION_CHARS = STRONG_END_CHARS + WEAK_END_CHARS + "”’」』）)]】》"

    fun normalizeRecognition(
        rawText: String,
        tokens: List<AiRawToken>,
        segmentStartMs: Long,
        segmentEndMs: Long,
        sourceLanguage: String? = null,
    ): AiLyricLine? = normalizeRecognitionLines(
        rawText = rawText,
        tokens = tokens,
        segmentStartMs = segmentStartMs,
        segmentEndMs = segmentEndMs,
        sourceLanguage = sourceLanguage,
    ).firstOrNull()

    /**
     * 与 sherpa-onnx 的历史行为一致：每个 VAD 片段会先归一化出逐 token 时间戳；
     * 当 VAD 把多句话合并成一个长片段时，按句末标点和时长/字数上限拆成多条字幕，
     * 避免一条字幕跨越二十多秒而“对不上轴”。
     */
    fun normalizeRecognitionLines(
        rawText: String,
        tokens: List<AiRawToken>,
        segmentStartMs: Long,
        segmentEndMs: Long,
        sourceLanguage: String? = null,
    ): List<AiLyricLine> {
        val start = segmentStartMs.coerceAtLeast(0L)
        val end = segmentEndMs.coerceAtLeast(start + 1L)
        val merged = ArrayList<AiLyricToken>()

        for (raw in tokens) {
            if (raw.text.isBlank() || SPECIAL_TOKEN.matches(raw.text.trim())) continue
            val startsWord = raw.text.startsWith("▁") || raw.text.startsWith("__")
            var display = raw.text
                .removePrefix("▁")
                .replace("▁", " ")
                .removeSuffix("@@")
            if (display.isEmpty()) continue
            val previousText = merged.lastOrNull()?.text.orEmpty()
            if (startsWord && merged.isNotEmpty() && display.isNotEmpty() &&
                (LATIN_WORD.containsMatchIn(previousText) || LATIN_WORD.containsMatchIn(display))
            ) {
                display = " $display"
            }
            val tokenStart = if (raw.timestampSec.isFinite() && raw.timestampSec >= 0f) {
                start + (raw.timestampSec * 1000f).toLong()
            } else {
                merged.lastOrNull()?.startMs ?: start
            }
            val previous = merged.lastOrNull()
            val mergeTarget = previous?.takeIf {
                !startsWord && shouldMergeLatinSubword(it.text, display)
            }
            if (mergeTarget != null) {
                val last = mergeTarget
                merged[merged.lastIndex] = last.copy(
                    text = last.text + display,
                    endMs = tokenStart.coerceAtLeast(last.startMs + 1L),
                )
            } else {
                merged += AiLyricToken(
                    text = display,
                    startMs = tokenStart,
                    endMs = tokenStart + 1L,
                )
            }
        }

        val hasTokenTimestamps = merged.isNotEmpty()
        if (merged.isEmpty()) {
            val fallback = cleanRawText(rawText)
            if (fallback.isEmpty()) return emptyList()
            merged += AiLyricToken(fallback, start, end)
        }

        for (index in merged.indices) {
            val nextStart = merged.getOrNull(index + 1)?.startMs
            val rawEnd = merged[index].startMs + TOKEN_HOLD_MS
            val tokenEnd = if (nextStart != null) {
                rawEnd.coerceAtMost(nextStart).coerceAtLeast(merged[index].startMs + 1L)
            } else {
                rawEnd.coerceAtMost(end).coerceAtLeast(merged[index].startMs + 1L)
            }
            merged[index] = merged[index].copy(endMs = tokenEnd)
        }

        val sentences = splitByStrongPunctuation(merged)
        val groups = sentences.flatMap { sentence ->
            when {
                isJapaneseText(sentence) -> splitLongBlock(
                    block = sentence,
                    maxDurationMs = MAX_JAPANESE_LINE_DURATION_MS,
                    maxChars = MAX_JAPANESE_LINE_CHARS,
                )
                isLatinText(sentence) -> splitLongBlock(
                    block = sentence,
                    maxDurationMs = MAX_LATIN_LINE_DURATION_MS,
                    maxChars = MAX_LATIN_LINE_CHARS,
                )
                else -> splitLongBlock(sentence)
            }
        }
        val lines = ArrayList<AiLyricLine>(groups.size)
        for (index in groups.indices) {
            val line = buildLine(
                tokens = groups[index],
                segmentStartMs = start,
                segmentEndMs = end,
                nextLineStartMs = groups.getOrNull(index + 1)?.firstOrNull()?.startMs,
                hasTokenTimestamps = hasTokenTimestamps,
                sourceLanguage = sourceLanguage,
            )
            if (line != null) lines += line
        }
        return lines
    }

    private fun splitByStrongPunctuation(tokens: List<AiLyricToken>): List<List<AiLyricToken>> {
        val result = ArrayList<List<AiLyricToken>>()
        var groupStart = 0
        for (index in tokens.indices) {
            val next = tokens.getOrNull(index + 1) ?: continue
            val text = tokens[index].text.trim()
            val endsSentence = text.isNotEmpty() && text.last() in STRONG_END_CHARS
            val nextFirst = next.text.trimStart().firstOrNull()
            val nextStartsPunctuation =
                nextFirst != null && nextFirst in PUNCTUATION_CHARS
            if (endsSentence && !nextStartsPunctuation && index + 1 > groupStart) {
                result += tokens.subList(groupStart, index + 1)
                groupStart = index + 1
            }
        }
        result += tokens.subList(groupStart, tokens.size)
        return result.filter { it.isNotEmpty() }
    }

    private fun splitLongBlock(
        block: List<AiLyricToken>,
        maxDurationMs: Long = MAX_LINE_DURATION_MS,
        maxChars: Int = MAX_LINE_CHARS,
    ): List<List<AiLyricToken>> {
        if (block.size <= 1) return listOf(block)
        val firstStart = block.first().startMs
        val lastEnd = block.last().endMs
        val charCount = block.sumOf { it.text.trim().length }
        if (lastEnd - firstStart <= maxDurationMs && charCount <= maxChars) {
            return listOf(block)
        }
        val midpoint = firstStart + (lastEnd - firstStart) / 2
        var weakSplit = -1
        var weakDistance = Long.MAX_VALUE
        var balancedSplit = 1
        var balancedDistance = Long.MAX_VALUE
        var leftChars = 0
        for (split in 1 until block.size) {
            val leftLast = block[split - 1]
            leftChars += leftLast.text.trim().length
            val boundaryMs = leftLast.endMs
            val distance = kotlin.math.abs(boundaryMs - midpoint)
            val leftLastChar = leftLast.text.trimEnd().lastOrNull()
            if (leftChars >= 2 &&
                leftLastChar != null &&
                leftLastChar in WEAK_END_CHARS &&
                distance < weakDistance
            ) {
                weakDistance = distance
                weakSplit = split
            }
            if (distance < balancedDistance) {
                balancedDistance = distance
                balancedSplit = split
            }
        }
        val split = if (weakSplit > 0) weakSplit else balancedSplit
        return splitLongBlock(block.subList(0, split), maxDurationMs, maxChars) +
            splitLongBlock(block.subList(split, block.size), maxDurationMs, maxChars)
    }

    private fun isJapaneseText(tokens: List<AiLyricToken>): Boolean =
        tokens.any { token ->
            token.text.any { ch ->
                ch in '\u3040'..'\u30FF' || ch in '\uFF66'..'\uFF9F'
            }
        }

    private fun isLatinText(tokens: List<AiLyricToken>): Boolean {
        var latin = 0
        var cjk = 0
        for (token in tokens) {
            for (ch in token.text) {
                when {
                    ch in 'A'..'Z' || ch in 'a'..'z' || ch in '\u00C0'..'\u024F' -> latin++
                    ch in '\u3040'..'\u30FF' || ch in '\u4E00'..'\u9FFF' ||
                        ch in '\uAC00'..'\uD7AF' -> cjk++
                }
            }
        }
        return latin > 0 && latin >= cjk
    }

    private fun buildLine(
        tokens: List<AiLyricToken>,
        segmentStartMs: Long,
        segmentEndMs: Long,
        nextLineStartMs: Long?,
        hasTokenTimestamps: Boolean,
        sourceLanguage: String? = null,
    ): AiLyricLine? {
        val processed = ArrayList<AiLyricToken>(tokens)
        if (processed.isEmpty()) return null
        val first = processed.first()
        processed[0] = first.copy(text = first.text.trimStart())
        val last = processed.last()
        processed[processed.lastIndex] = last.copy(text = last.text.trimEnd())
        if (processed.first().text.isEmpty() && processed.size > 1) {
            processed.removeAt(0)
        }
        if (processed.isNotEmpty()) {
            val edge = processed.last()
            if (edge.text.isEmpty() && processed.size > 1) {
                processed.removeAt(processed.lastIndex)
            }
        }
        if (processed.isEmpty()) return null
        val text = processed.joinToString("") { it.text }.trim()
        if (text.isEmpty()) return null
        val lineStart = processed.first().startMs.coerceIn(segmentStartMs, segmentEndMs)
        val lineEnd = if (hasTokenTimestamps) {
            val naturalEnd = max(
                processed.last().endMs,
                lineStart + MIN_LINE_DURATION_MS,
            )
            val nextStart = nextLineStartMs?.takeIf { it > lineStart } ?: segmentEndMs
            naturalEnd.coerceAtMost(nextStart).coerceAtLeast(lineStart + 1L)
        } else {
            // 没有 token 时间戳时无法判断语句实际长度，保留整段作为回退显示时长。
            max(segmentEndMs, lineStart + 1L)
        }
        return AiLyricLine(
            startMs = lineStart,
            endMs = lineEnd,
            text = text,
            tokens = processed.filter { it.text.isNotEmpty() },
            sourceLanguage = sourceLanguage,
        )
    }

    /**
     * v5 及更早版本把 token 结束时间延伸到下一个 token，并把段尾最后一行延伸到 VAD 段尾。
     * 这些缓存仍保留有效起点和 token 起点，加载时可直接收敛结束时间，无需重新识别。
     */
    fun migrateLineEndings(lines: List<AiLyricLine>): List<AiLyricLine> {
        val sorted = lines.sortedBy { it.startMs }
        return sorted.mapIndexed { index, line ->
            if (line.tokens.isEmpty()) return@mapIndexed line
            val refreshedTokens = line.tokens.mapIndexed { tokenIndex, token ->
                val nextStart = line.tokens.getOrNull(tokenIndex + 1)?.startMs
                    ?: sorted.getOrNull(index + 1)?.startMs
                val holdEnd = token.startMs + TOKEN_HOLD_MS
                val end = if (nextStart != null && nextStart > token.startMs) {
                    holdEnd.coerceAtMost(nextStart)
                } else {
                    holdEnd
                }.coerceAtLeast(token.startMs + 1L)
                token.copy(endMs = end)
            }
            val lastStart = refreshedTokens.last().startMs
            val nextStart = sorted.getOrNull(index + 1)?.startMs
            val naturalEnd = max(lastStart + TOKEN_HOLD_MS, line.startMs + MIN_LINE_DURATION_MS)
            val end = if (nextStart != null && nextStart > line.startMs) {
                naturalEnd.coerceAtMost(nextStart)
            } else {
                naturalEnd
            }.coerceAtLeast(line.startMs + 1L)
            line.copy(endMs = end, tokens = refreshedTokens)
        }
    }

    fun mergeLines(
        existing: List<AiLyricLine>,
        incoming: List<AiLyricLine>,
        blockStartMs: Long,
        blockEndMs: Long,
    ): List<AiLyricLine> {
        val kept = existing.filterNot {
            it.startMs >= blockStartMs && it.startMs < blockEndMs
        }
        return (kept + incoming)
            .sortedWith(compareBy<AiLyricLine> { it.startMs }.thenBy { it.endMs })
            .distinctBy { "${it.startMs}|${it.text}" }
    }

    fun mergeIntervals(intervals: List<AiProcessedInterval>): List<AiProcessedInterval> {
        if (intervals.isEmpty()) return emptyList()
        val sorted = intervals
            .filter { it.endMs > it.startMs }
            .sortedBy { it.startMs }
        val merged = ArrayList<AiProcessedInterval>()
        for (interval in sorted) {
            val previous = merged.lastOrNull()
            if (previous != null && interval.startMs <= previous.endMs + 1L) {
                merged[merged.lastIndex] = previous.copy(
                    endMs = max(previous.endMs, interval.endMs),
                )
            } else {
                merged += interval
            }
        }
        return merged
    }

    fun processedDurationMs(intervals: List<AiProcessedInterval>, durationMs: Long): Long =
        mergeIntervals(intervals).sumOf { it.endMs - it.startMs }
            .coerceAtMost(durationMs.coerceAtLeast(0L))

    fun nextGapStartMs(
        intervals: List<AiProcessedInterval>,
        positionMs: Long,
        durationMs: Long,
    ): Long? {
        if (durationMs <= 0L) return null
        val sorted = mergeIntervals(intervals)
        val position = positionMs.coerceIn(0L, durationMs)
        firstGap(sorted, position, durationMs)?.let { return it }
        return firstGap(sorted, 0L, position)
    }

    fun readTokenCount(
        line: AiLyricLine,
        positionMs: Long,
        earlyOffsetMs: Long = 50L,
    ): Int {
        val threshold = positionMs - earlyOffsetMs
        return line.tokens.count { it.startMs <= threshold }
    }

    private fun cleanRawText(text: String): String =
        text.replace(SPECIAL_MARKUP, "").trim()

    private fun shouldMergeLatinSubword(previous: String, current: String): Boolean =
        LATIN_WORD.containsMatchIn(previous) &&
            LATIN_WORD.containsMatchIn(current) &&
            !previous.endsWith(' ') &&
            !current.startsWith(' ')

    private fun firstGap(
        intervals: List<AiProcessedInterval>,
        fromMs: Long,
        untilMs: Long,
    ): Long? {
        if (fromMs >= untilMs) return null
        var cursor = fromMs
        for (interval in intervals) {
            if (interval.endMs <= cursor) continue
            if (interval.startMs > cursor) {
                return cursor.coerceAtMost(untilMs).takeIf { it < untilMs }
            }
            if (interval.startMs <= cursor) {
                cursor = max(cursor, interval.endMs)
            }
            if (cursor >= untilMs) return null
        }
        return cursor.takeIf { it < untilMs }
    }
}
