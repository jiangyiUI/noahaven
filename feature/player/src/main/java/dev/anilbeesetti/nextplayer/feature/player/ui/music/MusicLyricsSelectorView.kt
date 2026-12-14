package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.NextOutlinedTextField
import dev.anilbeesetti.nextplayer.feature.player.MAX_MUSIC_LYRICS_TEXT_SIZE_SP
import dev.anilbeesetti.nextplayer.feature.player.MIN_MUSIC_LYRICS_TEXT_SIZE_SP
import dev.anilbeesetti.nextplayer.feature.player.extensions.getName
import dev.anilbeesetti.nextplayer.feature.player.state.rememberTracksState
import dev.anilbeesetti.nextplayer.feature.player.ui.RadioButtonRow
import kotlin.math.roundToLong

@OptIn(UnstableApi::class)
@Composable
internal fun MusicLyricsSelectorView(
    show: Boolean,
    player: Player,
    textSizeSp: Int,
    delayMs: Long,
    onTextSizeChanged: (Int) -> Unit,
    onDelayChanged: (Long) -> Unit,
    onSelectLyricsClick: () -> Unit,
    onEnableLyrics: () -> Unit,
    onDisableLyrics: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tracksState = rememberTracksState(player = player, C.TRACK_TYPE_TEXT)
    if (show) {
        MusicModalBottomSheet(
            title = stringResource(R.string.music_lyrics_settings),
            onDismiss = onDismiss,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp)
                    .padding(horizontal = 24.dp)
                    .selectableGroup(),
            ) {
            Text(
                text = stringResource(R.string.music_lyrics_text_size),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = textSizeSp.toFloat(),
                onValueChange = { onTextSizeChanged(it.toInt()) },
                valueRange = MIN_MUSIC_LYRICS_TEXT_SIZE_SP.toFloat()..
                    MAX_MUSIC_LYRICS_TEXT_SIZE_SP.toFloat(),
            )
            Text(
                text = stringResource(R.string.music_lyrics_text_size_value, textSizeSp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            tracksState.tracks.forEachIndexed { index, track ->
                RadioButtonRow(
                    selected = track.isSelected,
                    text = track.mediaTrackGroup.getName(C.TRACK_TYPE_TEXT, index = index),
                    onClick = {
                        onEnableLyrics()
                        tracksState.switchTrack(index = index)
                        onDismiss()
                    },
                )
            }
            RadioButtonRow(
                selected = tracksState.tracks.none { it.isSelected },
                text = stringResource(R.string.disable),
                onClick = {
                    tracksState.switchTrack(index = -1)
                    onDisableLyrics()
                    onDismiss()
                },
            )
            Spacer(Modifier.size(16.dp))
            FilledTonalButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onSelectLyricsClick()
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.music_select_lyrics_file))
            }
            Spacer(Modifier.size(16.dp))
            LyricsDelayInput(
                value = delayMs,
                onValueChange = onDelayChanged,
            )
            Text(
                text = stringResource(R.string.music_lyrics_delay_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            }
        }
    }
}

@Composable
private fun LyricsDelayInput(value: Long, onValueChange: (Long) -> Unit) {
    var valueString by remember {
        mutableStateOf(if (value == 0L) "0" else "%.2f".format(value / 1000.0))
    }
    LaunchedEffect(value) {
        val currentValue = valueString.toDoubleOrNull() ?: 0.0
        if (currentValue != value / 1000.0) {
            valueString = if (value == 0L) "0" else "%.2f".format(value / 1000.0)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FilledTonalIconButton(onClick = { onValueChange(value - 100) }) {
            Icon(painterResource(R.drawable.ic_remove), contentDescription = null)
        }
        NextOutlinedTextField(
            label = { Text(stringResource(R.string.delay)) },
            value = valueString,
            onValueChange = { newValue ->
                val cleaned = newValue.trimStart()
                if (cleaned.matches(Regex("^-?\\d*\\.?\\d{0,2}$"))) {
                    valueString = cleaned
                    val seconds = cleaned.toDoubleOrNull()
                    if (seconds != null) {
                        onValueChange((seconds * 1000).roundToLong())
                    }
                }
            },
            suffix = { Text("sec") },
            modifier = Modifier.weight(1f),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        FilledTonalIconButton(onClick = { onValueChange(value + 100) }) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
        }
    }
}
