package dev.anilbeesetti.nextplayer.feature.player.ui.video

import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricLine

/** 视频字幕按原片时间轴选句；允许少量提前量和句尾停留。 */
internal fun findActiveAiSubtitleLine(
    lines: List<AiLyricLine>,
    positionMs: Long,
): AiLyricLine? {
    if (lines.isEmpty()) return null
    var low = 0
    var high = lines.lastIndex
    var result = -1
    while (low <= high) {
        val middle = (low + high) ushr 1
        if (lines[middle].startMs <= positionMs + SUBTITLE_EARLY_OFFSET_MS) {
            result = middle
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    if (result < 0) return null
    val line = lines[result]
    return line.takeIf { positionMs <= it.endMs + SUBTITLE_END_HOLD_MS }
}

private const val SUBTITLE_EARLY_OFFSET_MS = 80L
private const val SUBTITLE_END_HOLD_MS = 300L
