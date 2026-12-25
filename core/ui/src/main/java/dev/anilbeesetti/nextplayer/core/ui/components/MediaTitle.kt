package dev.anilbeesetti.nextplayer.core.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow

/**
 * Video / file title that can wrap at dots inside multilingual filenames
 * (e.g. "Movie.Name.2026.mkv") while keeping decimal numbers together.
 */
@Composable
fun MediaTitle(
    title: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = 2,
) {
    // Give Android a break after filename separators while keeping decimal numbers together.
    val displayTitle = remember(title) {
        title.replace(
            DotBetweenWords,
            ".\u200B",
        )
    }
    Text(
        text = displayTitle,
        modifier = modifier.semantics { text = AnnotatedString(title) },
        style = style.copy(lineBreak = LineBreak.Heading),
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

private val DotBetweenWords = Regex(
    "(?<=[\\p{L}\\p{M}])\\.(?=[\\p{L}\\p{N}])|(?<=\\p{N})\\.(?=\\p{L})",
)
