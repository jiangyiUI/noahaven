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

    private fun includeClosingQuotes(text: String, position: Int): Int {
        var end = position
        while (end < text.length && text[end] in closingQuotes) end++
        return end
    }

    private fun isChineseCharacter(char: Char): Boolean =
        char.code in 0x4E00..0x9FFF || char.code in 0x3400..0x4DBF
}
