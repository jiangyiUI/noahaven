package dev.anilbeesetti.nextplayer.feature.player.ui.music

import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricLine
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsDisplayMode
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationDisplay
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationKeys
import kotlin.math.roundToInt

internal object AiLyricTiming {

    fun toMusicLines(
        lines: List<AiLyricLine>,
        translations: Map<String, String> = emptyMap(),
        displayMode: AiLyricsDisplayMode = AiLyricsDisplayMode.ORIGINAL_ONLY,
    ): List<MusicLyricLine> = lines.map { line ->
        val translation = translations[AiTranslationKeys.lineKey(line)]
        val display = AiTranslationDisplay.resolve(line.text, translation, displayMode)
        MusicLyricLine(
            timeMs = line.startMs,
            text = display.primary,
            secondaryText = display.secondary,
            endMs = line.endMs,
            tokens = line.tokens.map { token ->
                MusicLyricToken(token.text, token.startMs, token.endMs)
            },
            isAiGenerated = true,
        )
    }

    fun readCharacterCount(tokenText: String, startMs: Long, endMs: Long, positionMs: Long): Int {
        val threshold = positionMs - 50L
        if (threshold >= endMs) return tokenText.length
        if (threshold <= startMs || endMs <= startMs) return 0
        val fraction = (threshold - startMs).toFloat() / (endMs - startMs).toFloat()
        return (tokenText.length * fraction).roundToInt().coerceIn(0, tokenText.length)
    }
}
