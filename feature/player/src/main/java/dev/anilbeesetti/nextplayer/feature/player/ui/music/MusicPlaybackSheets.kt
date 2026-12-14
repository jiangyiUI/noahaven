package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.feature.player.ui.PlaylistContent
import dev.anilbeesetti.nextplayer.feature.player.ui.PlaybackSpeedContent

@OptIn(UnstableApi::class)
@Composable
internal fun MusicPlaybackSpeedSheet(
    player: Player,
    onDismiss: () -> Unit,
) {
    MusicModalBottomSheet(
        title = stringResource(R.string.select_playback_speed),
        onDismiss = onDismiss,
    ) {
        PlaybackSpeedContent(player = player)
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun MusicPlaylistSheet(
    player: Player,
    onDismiss: () -> Unit,
) {
    MusicModalBottomSheet(
        title = stringResource(R.string.now_playing),
        onDismiss = onDismiss,
    ) {
        val maxListHeight = LocalConfiguration.current.screenHeightDp.dp * 0.72f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxListHeight),
        ) {
            PlaylistContent(player = player, isMusic = true)
        }
    }
}
