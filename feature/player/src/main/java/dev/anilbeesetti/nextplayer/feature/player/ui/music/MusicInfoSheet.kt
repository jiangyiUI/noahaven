package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.model.MediaInfo
import dev.anilbeesetti.nextplayer.core.ui.R
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SongInfoSheet(
    mediaId: String,
    title: String,
    artist: String,
    album: String?,
    durationMs: Long?,
    path: String?,
    bitrate: Long?,
    loadMediaInfo: suspend () -> MediaInfo?,
    onDismiss: () -> Unit,
) {
    val mediaInfo by produceState<MediaInfo?>(
        initialValue = null,
        key1 = mediaId,
        key2 = path,
    ) {
        value = loadMediaInfo()
    }
    val audioStream = mediaInfo?.audioStreams?.firstOrNull()
    val format = mediaInfo?.video?.format
        ?: path?.substringAfterLast('.', missingDelimiterValue = "")?.uppercase()
    val resolvedBitrate = audioStream?.bitRate?.takeIf { it > 0 } ?: bitrate
    val channels = audioStream?.channels?.takeIf { it > 0 }
    val channelsLabel = when (channels) {
        1 -> stringResource(R.string.music_channels_mono)
        2 -> stringResource(R.string.music_channels_stereo)
        null -> null
        else -> stringResource(R.string.music_channels_count, channels)
    }
    val rows = buildList {
        add(stringResource(R.string.title) to title)
        artist.takeIf { it.isNotBlank() }?.let {
            add(stringResource(R.string.music_artist) to it)
        }
        album?.takeIf { it.isNotBlank() }?.let {
            add(stringResource(R.string.music_album) to it)
        }
        durationMs?.takeIf { it > 0 }?.let {
            add(stringResource(R.string.duration) to formatMusicTime(it))
        }
        format?.takeIf { it.isNotBlank() }?.let {
            add(stringResource(R.string.format) to it.uppercase(Locale.getDefault()))
        }
        resolvedBitrate?.takeIf { it > 0 }?.let {
            add(stringResource(R.string.bitrate) to "${Math.round(it / 1000.0)} kbps")
        }
        audioStream?.sampleRate?.takeIf { it > 0 }?.let { sampleRate ->
            add(stringResource(R.string.sample_rate) to formatSampleRate(sampleRate))
        }
        channelsLabel?.let { label ->
            add(stringResource(R.string.channels) to label)
        }
        path?.let {
            add(stringResource(R.string.path) to it)
        }
    }

    MusicModalBottomSheet(
        title = stringResource(R.string.music_details),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            rows.forEach { (label, value) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1.2f),
                    )
                }
            }
        }
    }
}

private fun formatSampleRate(sampleRate: Int): String = if (sampleRate % 1000 == 0) {
    "${sampleRate / 1000} kHz"
} else {
    String.format(Locale.getDefault(), "%.1f kHz", sampleRate / 1000.0)
}
