package dev.anilbeesetti.nextplayer.feature.player.ai

import java.util.Locale

internal object AiSrtWriter {

    fun buildSrt(
        lines: List<AiLyricLine>,
        translations: Map<String, String> = emptyMap(),
        displayMode: AiLyricsDisplayMode = AiLyricsDisplayMode.ORIGINAL_ONLY,
    ): String {
        val cues = lines.sortedBy { it.startMs }
            .mapNotNull { line ->
                val text = formatText(line, translations, displayMode)
                if (text.isEmpty()) null else line to text
            }
        return buildString(cues.size * 64) {
            cues.forEachIndexed { index, (line, text) ->
                val start = line.startMs.coerceAtLeast(0L)
                var end = line.endMs.coerceAtLeast(start + 1L)
                val nextStart = cues.getOrNull(index + 1)?.first?.startMs
                if (nextStart != null && nextStart > start) {
                    end = end.coerceAtMost(nextStart)
                }
                end = end.coerceAtLeast(start + 1L)
                append(index + 1).append('\n')
                append(formatSrtTime(start))
                    .append(" --> ")
                    .append(formatSrtTime(end))
                    .append('\n')
                append(text).append('\n')
                if (index < cues.lastIndex) append('\n')
            }
        }
    }

    fun formatSrtTime(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1000L
        val millis = safe % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    private fun formatText(
        line: AiLyricLine,
        translations: Map<String, String>,
        displayMode: AiLyricsDisplayMode,
    ): String {
        val original = line.text.ifBlank { line.tokens.joinToString("") { it.text } }
        val display = AiTranslationDisplay.resolve(
            original = original,
            translation = translations[AiTranslationKeys.lineKey(line)],
            mode = displayMode,
        )
        return buildString {
            append(normalize(display.primary))
            display.secondary?.let { secondary ->
                append('\n').append(normalize(secondary))
            }
        }.trim()
    }

    private fun normalize(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n').trim()
}
