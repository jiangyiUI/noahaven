package dev.anilbeesetti.nextplayer.feature.books.audio

data class TextChunk(
    val text: String,
    val start: Int,
    val end: Int,
)

/**
 * 按中文句读把章节切成短句。偏移始终相对当前章节原文，供高亮和后续跳转使用。
 */
object TextChunker {
    private const val MIN_CLAUSE_LENGTH = 6
    private const val SOFT_MAX_LENGTH = 22
    private const val HARD_MAX_LENGTH = 36

    private val strongBreak = setOf('。', '！', '？', '!', '?', '…', '\n', '\r')
    private val softBreak = setOf('，', '、', '；', '：', ',', ';', ':')
    private val closingQuotes = setOf('”', '’', '）', ')', '】', '》', '」', '』')

    fun chunksFrom(text: String, startOffset: Int): List<TextChunk> {
        val chunks = ArrayList<TextChunk>()
        var position = startOffset.coerceIn(0, text.length)
        while (position < text.length) {
            val chunk = next(text, position) ?: break
            chunks += chunk
            position = chunk.end
        }
        return chunks
    }

    fun next(text: String, startOffset: Int): TextChunk? {
        var searchStart = startOffset.coerceIn(0, text.length)
        while (searchStart < text.length) {
            var start = searchStart
            while (start < text.length && text[start].isWhitespace()) start++
            if (start >= text.length) return null

            var end = start
            var cut = false
            while (end < text.length) {
                val char = text[end]
                val length = end - start + 1

                if (char in strongBreak) {
                    end++
                    end = includeClosingQuotes(text, end)
                    cut = true
                    break
                }

                if (char in softBreak && length >= MIN_CLAUSE_LENGTH) {
                    end++
                    end = includeClosingQuotes(text, end)
                    cut = true
                    break
                }

                if (length >= SOFT_MAX_LENGTH && char in softBreak) {
                    end++
                    end = includeClosingQuotes(text, end)
                    cut = true
                    break
                }

                if (length >= HARD_MAX_LENGTH) {
                    end++
                    cut = true
                    break
                }

                end++
            }

            if (!cut) end = text.length

            var chunkStart = start
            var chunkEnd = end
            while (chunkStart < chunkEnd && text[chunkStart].isWhitespace()) chunkStart++
            while (chunkEnd > chunkStart && text[chunkEnd - 1].isWhitespace()) chunkEnd--

            if (chunkStart >= chunkEnd) {
                searchStart = end
                continue
            }

            val spoken = text.substring(chunkStart, chunkEnd).trim()
            if (spoken.none { it.isLetterOrDigit() || isChineseCharacter(it) }) {
                searchStart = chunkEnd
                continue
            }

            return TextChunk(text = spoken, start = chunkStart, end = chunkEnd)
        }
        return null
    }

    /**
     * Qwen 专用切块。每次 synthesizeConfigured 调用都会重新读取/编码参考音并重新 prefill，
     * 固定开销不随块长度下降，因此稳态块不能切太碎（对照 VoiceBag 一次喂入整段文本）；
     * 但块过大又会让高亮一次覆盖好几行。默认 48/120 是两者折中：[strongBreakMinChars]
     * （默认 target/2=24）字后遇句末标点即可收块，48 字后遇逗号等软停顿也收，[maxChars]
     * 硬上限兜底。稳态播放由调用方把 [strongBreakMinChars] 提到 target，使连续短句合并进
     * 同一次合成，避免「短句单独成块、音频时长盖不住固定合成耗时」造成的句间等待；
     * 首块仍传 0 走默认值，用更小门槛尽快出声。返回的 [TextChunk.start] / [TextChunk.end]
     * 仍相对章节原文。
     */
    fun nextQwenBlock(
        text: String,
        startOffset: Int,
        targetChars: Int = 48,
        maxChars: Int = 120,
        strongBreakMinChars: Int = -1,
    ): TextChunk? {
        var searchStart = startOffset.coerceIn(0, text.length)
        while (searchStart < text.length) {
            var start = searchStart
            while (start < text.length && text[start].isWhitespace()) start++
            if (start >= text.length) return null

            val limit = minOf(text.length, start + maxChars)
            // 句末标点收块的最小长度：显式传正值时以调用方为准（稳态合并短句），
            // 否则保持 target/2 的历史行为（首块约 10 字即可在句号处收块，尽快出声）。
            val strongMin = if (strongBreakMinChars > 0) {
                strongBreakMinChars
            } else {
                targetChars / 2
            }
            var end = -1
            var pos = start
            while (pos < limit) {
                val char = text[pos]
                val length = pos - start + 1
                // 达到句末收块门槛后遇到句末标点：语义完整，优先在这里收块。
                if (char in strongBreak && length >= strongMin) {
                    end = includeClosingQuotes(text, pos + 1)
                    break
                }
                // 达到目标长度后遇到任意句读（含逗号）：收块，避免无限粘连。
                if (length >= targetChars && (char in softBreak || char in strongBreak)) {
                    end = includeClosingQuotes(text, pos + 1)
                    break
                }
                pos++
            }
            if (end < 0) end = limit

            var chunkStart = start
            var chunkEnd = end
            while (chunkStart < chunkEnd && text[chunkStart].isWhitespace()) chunkStart++
            while (chunkEnd > chunkStart && text[chunkEnd - 1].isWhitespace()) chunkEnd--

            if (chunkStart >= chunkEnd) {
                searchStart = end
                continue
            }

            val spoken = text.substring(chunkStart, chunkEnd).trim()
            if (spoken.none { it.isLetterOrDigit() || isChineseCharacter(it) }) {
                searchStart = chunkEnd
                continue
            }

            return TextChunk(text = spoken, start = chunkStart, end = chunkEnd)
        }
        return null
    }

    private fun includeClosingQuotes(text: String, position: Int): Int {
        var end = position
        while (end < text.length && text[end] in closingQuotes) end++
        return end
    }

    private fun isChineseCharacter(char: Char): Boolean =
        char.code in 0x4E00..0x9FFF || char.code in 0x3400..0x4DBF
}
