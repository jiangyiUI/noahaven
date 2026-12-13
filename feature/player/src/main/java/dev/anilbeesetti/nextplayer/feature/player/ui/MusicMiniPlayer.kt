@file:OptIn(UnstableApi::class, ExperimentalFoundationApi::class)

package dev.anilbeesetti.nextplayer.feature.player.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import dev.anilbeesetti.nextplayer.core.media.services.AudioArtwork
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.player.PlayerActivity
import dev.anilbeesetti.nextplayer.feature.player.R as PlayerR
import dev.anilbeesetti.nextplayer.feature.player.extensions.isMusicSession
import dev.anilbeesetti.nextplayer.feature.player.service.MusicPlaybackSession
import dev.anilbeesetti.nextplayer.feature.player.service.stopPlayerSession
import dev.anilbeesetti.nextplayer.feature.player.state.rememberMediaController
import dev.anilbeesetti.nextplayer.feature.player.utils.PlayerApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val MusicMiniPlayerHeight = 64.dp
private const val COVER_ROTATION_DURATION_MILLIS = 20_000

@Composable
fun MusicMiniPlayer(
    modifier: Modifier = Modifier,
) {
    val controller = rememberMediaController()
    if (controller == null) return

    LaunchedEffect(controller) {
        if (controller.currentMediaItem?.mediaMetadata?.isMusicSession != true) {
            MusicPlaybackSession.clear()
        }
    }

    var snapshot by remember(controller) { mutableStateOf(controller.toMiniSnapshot()) }
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                snapshot = player.toMiniSnapshot()
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_TIMELINE_CHANGED,
                    ) && player.currentMediaItem?.mediaMetadata?.isMusicSession != true
                ) {
                    MusicPlaybackSession.clear()
                }
            }
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }

    LaunchedEffect(controller, snapshot.isPlaying) {
        if (!snapshot.isPlaying) return@LaunchedEffect
        while (true) {
            delay(500)
            snapshot = controller.toMiniSnapshot()
        }
    }

    val context = LocalContext.current
    MusicMiniPlayerContent(
        title = snapshot.title,
        isPlaying = snapshot.isPlaying,
        modifier = modifier,
        artworkData = snapshot.artworkData,
        artworkPath = snapshot.artworkPath,
        progress = snapshot.progress,
        canSkipPrevious = snapshot.canSkipPrevious,
        canSkipNext = snapshot.canSkipNext,
        onOpen = {
            context.openMusicPlayer(controller)
        },
        onTogglePlayback = {
            if (controller.isPlaying) controller.pause() else controller.play()
        },
        onPrevious = controller::seekToPreviousMediaItem,
        onNext = controller::seekToNextMediaItem,
        onClose = { controller.stopPlayerSession() },
    )
}

private data class MusicMiniSnapshot(
    val title: String,
    val isPlaying: Boolean,
    val artworkData: ByteArray? = null,
    val artworkPath: String? = null,
    val progress: Float = 0f,
    val canSkipPrevious: Boolean = false,
    val canSkipNext: Boolean = false,
)

private fun Player.toMiniSnapshot(): MusicMiniSnapshot {
    val item = currentMediaItem
    val duration = duration.takeIf { it > 0 } ?: 0L
    val position = currentPosition.coerceAtLeast(0L)
    return MusicMiniSnapshot(
        title = item?.mediaMetadata?.title?.toString()
            ?: item?.mediaMetadata?.displayTitle?.toString()
            ?: "",
        isPlaying = isPlaying,
        artworkData = item?.mediaMetadata?.artworkData,
        artworkPath = item?.localConfiguration?.uri?.toString() ?: item?.mediaId,
        progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
        canSkipPrevious = hasPreviousMediaItem(),
        canSkipNext = hasNextMediaItem(),
    )
}

@Composable
private fun MusicMiniPlayerContent(
    title: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    artworkData: ByteArray? = null,
    artworkPath: String? = null,
    progress: Float = 0f,
    canSkipPrevious: Boolean = false,
    canSkipNext: Boolean = false,
    enabled: Boolean = true,
    onOpen: () -> Unit = {},
    onTogglePlayback: () -> Unit = {},
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onClose: () -> Unit = {},
) {
    val shape = CircleShape
    val coverRotation = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                coverRotation.animateTo(
                    targetValue = coverRotation.value + 360f,
                    animationSpec = tween(
                        durationMillis = COVER_ROTATION_DURATION_MILLIS,
                        easing = LinearEasing,
                    ),
                )
            }
        }
    }
    val context = LocalContext.current
    val artworkDataVersion = artworkData?.contentHashCode()
    val artwork by produceState<Bitmap?>(
        initialValue = null,
        key1 = artworkPath,
        key2 = artworkDataVersion,
    ) {
        value = null
        val decodedArtwork = withContext(Dispatchers.Default) {
            artworkData?.let { bytes ->
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }
        value = decodedArtwork ?: artworkPath?.let { path ->
            AudioArtwork.load(
                context = context,
                pathOrUri = path,
                maxSizePx = 512,
            )
        }
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(MusicMiniPlayerHeight)
            .graphicsLayer(
                shadowElevation = with(LocalDensity.current) { 6.dp.toPx() },
                shape = CircleShape,
            ),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .fillMaxWidth(fraction = progress)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(2.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(enabled = enabled, onClick = onOpen)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    val cover = artwork
                    if (cover != null) {
                        Image(
                            bitmap = cover.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = coverRotation.value },
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Icon(
                            imageVector = NextIcons.Audio,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .basicMarquee(
                                iterations = Int.MAX_VALUE,
                                repeatDelayMillis = 1200,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(
                            if (isPlaying) R.string.now_playing else R.string.paused,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                MiniIconButton(
                    icon = NextIcons.Previous,
                    contentDescription = stringResource(R.string.player_controls_previous),
                    enabled = enabled && canSkipPrevious,
                    onClick = onPrevious,
                )
                MiniIconButton(
                    icon = if (isPlaying) NextIcons.Pause else NextIcons.Play,
                    contentDescription = stringResource(R.string.player_controls_play_pause),
                    enabled = enabled,
                    onClick = onTogglePlayback,
                )
                MiniIconButton(
                    icon = NextIcons.Next,
                    contentDescription = stringResource(R.string.player_controls_next),
                    enabled = enabled && canSkipNext,
                    onClick = onNext,
                )
                MiniIconButton(
                    icon = NextIcons.Close,
                    contentDescription = stringResource(R.string.stop_player_session),
                    enabled = enabled,
                    onClick = onClose,
                )
            }
        }
    }
}

@Composable
private fun MiniIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp),
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
        )
    }
}

private fun Context.openMusicPlayer(controller: MediaController) {
    val currentItem = controller.currentMediaItem ?: return
    val currentUri = currentItem.localConfiguration?.uri ?: return
    val uris = List(controller.mediaItemCount) { index ->
        controller.getMediaItemAt(index).localConfiguration?.uri
    }.filterNotNull()
    val intent = Intent(this, PlayerActivity::class.java)
        .setDataAndType(currentUri, "audio/*")
        .putExtra(PlayerApi.API_MINIMIZE_ON_NAVIGATE_UP, true)
        .putExtra(PlayerApi.API_RESUME_EXISTING_PLAYBACK, true)
        .putExtra("video_list_is_explicit", true)
        .putParcelableArrayListExtra(PlayerApi.API_PLAYLIST, ArrayList(uris))
    startActivity(intent)
    findActivity()?.let { activity ->
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(PlayerR.anim.music_player_restore_enter, 0)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
