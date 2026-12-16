package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

internal object AiLyricsPresentation {

    fun buildActiveText(
        line: MusicLyricLine,
        positionMs: Long,
        readColor: Color,
        unreadColor: Color,
    ): AnnotatedString = buildAnnotatedString {
        val tokens = line.tokens.orEmpty()
        if (tokens.isEmpty()) {
            withStyle(SpanStyle(color = readColor)) { append(line.text) }
            return@buildAnnotatedString
        }
        for (token in tokens) {
            val readCount = AiLyricTiming.readCharacterCount(
                token.text,
                token.startMs,
                token.endMs,
                positionMs,
            )
            if (readCount > 0) {
                withStyle(SpanStyle(color = readColor)) {
                    append(token.text.substring(0, readCount))
                }
            }
            if (readCount < token.text.length) {
                withStyle(SpanStyle(color = unreadColor)) {
                    append(token.text.substring(readCount))
                }
            }
        }
    }
}
