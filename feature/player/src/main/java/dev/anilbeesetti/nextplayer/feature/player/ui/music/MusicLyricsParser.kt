/*
 * Copyright 2026 HuTune contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Source: https://github.com/hutaomao/HuTune
 * Modifications for Noa Haven: added LRC offset handling, binary-search current-line
 * lookup, and SRT/VTT/SSA/ASS/TTML conversion for the existing music player.
 */

package dev.anilbeesetti.nextplayer.feature.player.ui.music

import java.io.File

data class MusicLyricToken(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

data class MusicLyricLine(
    val timeMs: Long,
    val text: String,
    val endMs: Long? = null,
    val tokens: List<MusicLyricToken>? = null,
    val isAiGenerated: Boolean = false,
    /** AI 双语模式下的原文第二行；外部歌词为空。 */
    val secondaryText: String? = null,
)

object MusicLyricsParser {

    private val LRC_TIMESTAMP = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val LRC_OFFSET = Regex("(?i)\\[offset\\s*:\\s*([+-]?\\d+)\\s*]")
    private val SUBTITLE_TIMESTAMP = Regex(
        "(\\d{1,2}:)?\\d{2}:\\d{2}[.,]\\d{3}",
    )
    private val TTML_PARAGRAPH = Regex(
        "(?is)<(?:\\w+:)?p\\b([^>]*)>(.*?)</(?:\\w+:)?p\\s*>",
    )
    private val TTML_BEGIN = Regex(
        "(?is)\\bbegin\\s*=\\s*[\"']([^\"']+)[\"']",
    )

    fun parseLrc(text: String): List<MusicLyricLine> {
        val offsetMs = LRC_OFFSET.find(text)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val lines = ArrayList<MusicLyricLine>()
        for (rawLine in text.lineSequence()) {
            val timestamps = LRC_TIMESTAMP.findAll(rawLine).mapNotNull { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val seconds = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                if (seconds >= 60) return@mapNotNull null
                val fraction = match.groupValues[3]
                val millis = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100L
                    2 -> fraction.toLong() * 10L
                    else -> fraction.padEnd(3, '0').take(3).toLong()
                }
                (minutes * 60L + seconds) * 1000L + millis - offsetMs
            }.toList()
            val lyric = rawLine.replace(LRC_TIMESTAMP, "").trim()
            if (timestamps.isNotEmpty() && lyric.isNotEmpty()) {
                timestamps.forEach { timeMs ->
                    lines += MusicLyricLine(timeMs = timeMs, text = lyric)
                }
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    fun parse(text: String, format: String?): List<MusicLyricLine> = when (format?.lowercase()) {
        "srt", "vtt" -> parseTimedText(text)
        "ssa", "ass" -> parseAss(text)
        "ttml" -> parseTtml(text)
        else -> parseLrc(text)
    }

    /** Returns the last line at or before [positionMs] - 50 ms, or -1 before the first line. */
    fun activeIndex(lines: List<MusicLyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val threshold = positionMs - LYRICS_EARLY_OFFSET_MS
        var low = 0
        var high = lines.lastIndex
        var result = -1
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (lines[middle].timeMs <= threshold) {
                result = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return result
    }

    private fun parseTimedText(text: String): List<MusicLyricLine> {
        val result = ArrayList<MusicLyricLine>()
        var startMs: Long? = null
        val currentText = ArrayList<String>()

        fun flush() {
            val time = startMs
            val body = currentText.joinToString("\n").trim()
            if (time != null && body.isNotEmpty()) {
                result += MusicLyricLine(time, body)
            }
            startMs = null
            currentText.clear()
        }

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if ("-->" in line) {
                flush()
                startMs = SUBTITLE_TIMESTAMP.find(line)?.value?.let(::parseTimestamp)
            } else if (startMs != null) {
                if (line.isEmpty()) {
                    flush()
                } else {
                    currentText += cleanSubtitleLine(line)
                }
            }
        }
        flush()
        return result.sortedBy { it.timeMs }
    }

    private fun parseAss(text: String): List<MusicLyricLine> {
        val result = ArrayList<MusicLyricLine>()
        var inEvents = false
        var fields: List<String>? = null
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("[") && line.endsWith("]")) {
                inEvents = line.equals("[Events]", ignoreCase = true)
                continue
            }
            if (!inEvents) continue
            when {
                line.startsWith("Format:", ignoreCase = true) -> {
                    fields = line.substringAfter(':').split(',').map { it.trim().lowercase() }
                }

                line.startsWith("Dialogue:", ignoreCase = true) -> {
                    val format = fields ?: continue
                    val startIndex = format.indexOf("start")
                    val textIndex = format.indexOf("text")
                    if (startIndex < 0 || textIndex < 0) continue
                    val values = line.substringAfter(':').split(',', limit = format.size)
                    val start = values.getOrNull(startIndex)?.let(::parseTimestamp) ?: continue
                    val body = values.getOrNull(textIndex)
                        ?.replace("\\N", "\n", ignoreCase = true)
                        ?.replace("\\n", "\n", ignoreCase = true)
                        ?.replace("\\h", " ")
                        ?.replace(ASS_OVERRIDE_TAGS, "")
                        ?.trim()
                        .orEmpty()
                    if (body.isNotEmpty()) result += MusicLyricLine(start, body)
                }
            }
        }
        return result.sortedBy { it.timeMs }
    }

    private fun parseTtml(text: String): List<MusicLyricLine> {
        val result = ArrayList<MusicLyricLine>()
        for (match in TTML_PARAGRAPH.findAll(text)) {
            val begin = TTML_BEGIN.find(match.groupValues[1])?.groupValues?.getOrNull(1)
            val timeMs = begin?.let(::parseTtmlTime) ?: continue
            val body = match.groupValues[2]
                .replace(Regex("(?is)<br\\s*/?>"), "\n")
                .replace(Regex("(?s)<[^>]+>"), "")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .trim()
            if (body.isNotEmpty()) result += MusicLyricLine(timeMs, body)
        }
        return result.sortedBy { it.timeMs }
    }

    private fun cleanSubtitleLine(line: String): String = line
        .replace(HTML_TAGS, "")
        .replace(ASS_OVERRIDE_TAGS, "")
        .trim()

    private fun parseTimestamp(value: String): Long? {
        val normalized = value.replace(',', '.')
        val parts = normalized.split(':')
        return when (parts.size) {
            2 -> {
                val minutes = parts[0].toLongOrNull() ?: return null
                val (seconds, millis) = parseSeconds(parts[1]) ?: return null
                (minutes * 60L + seconds) * 1000L + millis
            }

            3 -> {
                val hours = parts[0].toLongOrNull() ?: return null
                val minutes = parts[1].toLongOrNull() ?: return null
                val (seconds, millis) = parseSeconds(parts[2]) ?: return null
                ((hours * 60L + minutes) * 60L + seconds) * 1000L + millis
            }

            else -> null
        }
    }

    private fun parseTtmlTime(value: String): Long? {
        val trimmed = value.trim()
        return when {
            trimmed.endsWith("ms", ignoreCase = true) ->
                trimmed.dropLast(2).toDoubleOrNull()?.toLong()

            trimmed.endsWith("s", ignoreCase = true) ->
                trimmed.dropLast(1).toDoubleOrNull()?.times(1000)?.toLong()

            else -> parseTimestamp(trimmed)
        }
    }

    private fun parseSeconds(value: String): Pair<Long, Long>? {
        val secondParts = value.split('.')
        val seconds = secondParts[0].toLongOrNull() ?: return null
        val fraction = secondParts.getOrNull(1).orEmpty()
        val millis = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100L
            2 -> fraction.toLong() * 10L
            else -> fraction.padEnd(3, '0').take(3).toLong()
        }
        return seconds to millis
    }

    private val HTML_TAGS = Regex("<[^>]+>")
    private val ASS_OVERRIDE_TAGS = Regex("\\{[^}]*\\}")
    private const val LYRICS_EARLY_OFFSET_MS = 50L
}

data class LoadedLyrics(
    val text: String,
    val format: String,
)

object MusicLyricsFiles {

    private val FORMAT_PRIORITY = listOf("lrc", "srt", "vtt", "ttml", "ssa", "ass")

    fun findForSong(songPath: String): File? {
        val song = File(songPath)
        val parent = song.parentFile?.takeIf { it.isDirectory } ?: return null
        val baseName = song.nameWithoutExtension
        val siblings = parent.listFiles()?.asSequence()
            ?.filter { it.isFile && it.nameWithoutExtension.equals(baseName, ignoreCase = true) }
            ?.toList()
            .orEmpty()
        return FORMAT_PRIORITY.firstNotNullOfOrNull { extension ->
            siblings.firstOrNull { it.extension.equals(extension, ignoreCase = true) }
        }
    }

    fun formatFor(file: File): String = file.extension.lowercase()
}
