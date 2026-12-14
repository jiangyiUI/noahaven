package dev.anilbeesetti.nextplayer.feature.videopicker.composables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.common.extensions.isTelevision
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.AudioFile
import dev.anilbeesetti.nextplayer.core.model.Folder
import dev.anilbeesetti.nextplayer.core.model.MediaLayoutMode
import dev.anilbeesetti.nextplayer.core.model.MediaViewMode
import dev.anilbeesetti.nextplayer.core.model.Video
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.ListSectionTitle
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import kotlinx.coroutines.delay

@Composable
fun MusicView(
    folders: List<Folder>,
    audios: List<AudioFile>,
    preferences: ApplicationPreferences,
    recentlyPlayedAudio: Video? = null,
    recentlyPlayedFolder: Folder? = null,
    contentPadding: PaddingValues = PaddingValues(),
    lazyGridState: LazyGridState = rememberLazyGridState(),
    modifier: Modifier = Modifier,
    selectedIds: Set<String> = emptySet(),
    onFolderClick: (String) -> Unit,
    onAudioClick: (AudioFile) -> Unit,
    onFolderLongClick: (Folder) -> Unit = {},
    onAudioLongClick: (AudioFile) -> Unit = {},
    showHeaders: Boolean = true,
    favoritePendingRemovalPaths: Set<String> = emptySet(),
    showFavoriteRemovalMessage: Boolean = false,
    favoriteRemovalExpiresAtMillis: Long = 0L,
    onUndoFavoriteRemoval: () -> Unit = {},
    onFavoriteBadgeClick: ((AudioFile) -> Unit)? = null,
) {
    val context = LocalContext.current
    val isTv = context.isTelevision
    val layoutDirection = LocalLayoutDirection.current
    val folderMinWidth = if (isTv) 160.dp else 90.dp
    val audioMinWidth = if (isTv) 240.dp else 130.dp
    val showSectionHeaders = showHeaders && preferences.mediaViewMode == MediaViewMode.FOLDER_TREE
    val songsLabel = stringResource(id = R.string.songs)

    Column(modifier = modifier.fillMaxSize()) {
        if (showFavoriteRemovalMessage) {
            FavoriteRemovalUndoBar(
                expiresAtMillis = favoriteRemovalExpiresAtMillis,
                onUndo = onUndoFavoriteRemoval,
                modifier = Modifier.padding(
                    start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                    end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
                    top = 8.dp,
                ),
            )
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
        val horizontalPadding = 8.dp
        val itemSpacing = 2.dp
        val maxWidth = this.maxWidth - (horizontalPadding * 2) - itemSpacing
        val maxFolders = (maxWidth / folderMinWidth).toInt().coerceAtLeast(minimumValue = 1)
        val maxAudios = (maxWidth / audioMinWidth).toInt().coerceAtLeast(minimumValue = 1)
        val spans = when (preferences.mediaLayoutMode) {
            MediaLayoutMode.LIST -> 1

            MediaLayoutMode.GRID -> lcm(
                a = maxFolders,
                b = maxAudios,
            )
        }
        val singleFolderSpan = when (preferences.mediaLayoutMode) {
            MediaLayoutMode.LIST -> 1
            MediaLayoutMode.GRID -> spans / maxFolders
        }
        val singleAudioSpan = when (preferences.mediaLayoutMode) {
            MediaLayoutMode.LIST -> 1
            MediaLayoutMode.GRID -> spans / maxAudios
        }

        LazyVerticalGrid(
            modifier = Modifier.fillMaxSize(),
            state = lazyGridState,
            columns = GridCells.Fixed(count = spans),
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection) + horizontalPadding,
                end = contentPadding.calculateEndPadding(layoutDirection) + horizontalPadding,
                top = contentPadding.calculateTopPadding() +
                    if (showFavoriteRemovalMessage) 0.dp else 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(space = itemSpacing),
            horizontalArrangement = Arrangement.spacedBy(space = itemSpacing),
        ) {
            if (showSectionHeaders && folders.isNotEmpty()) {
                item(span = { GridItemSpan(currentLineSpan = maxLineSpan) }) {
                    ListSectionTitle(
                        text = stringResource(id = R.string.folders) + " (${folders.size})",
                    )
                }
            }
            itemsIndexed(
                items = folders,
                key = { _, folder -> folder.path },
                span = { _, _ -> GridItemSpan(currentLineSpan = singleFolderSpan) },
            ) { index, folder ->
                FolderItem(
                    folder = folder,
                    isRecentlyPlayedFolder = folder.path == recentlyPlayedFolder?.path,
                    preferences = preferences,
                    isFirstItem = index == 0,
                    isLastItem = index == folders.lastIndex,
                    selected = folder.path in selectedIds,
                    onClick = { onFolderClick(folder.path) },
                    onLongClick = { onFolderLongClick(folder) },
                    mediaCountLabel = songsLabel,
                )
            }

            if (showSectionHeaders && folders.isNotEmpty() && audios.isNotEmpty()) {
                item(span = { GridItemSpan(currentLineSpan = maxLineSpan) }) {
                    Spacer(modifier = Modifier.size(size = 8.dp))
                }
            }

            if (showSectionHeaders && audios.isNotEmpty()) {
                item(span = { GridItemSpan(currentLineSpan = maxLineSpan) }) {
                    ListSectionTitle(
                        text = stringResource(id = R.string.songs) + " (${audios.size})",
                    )
                }
            }

            itemsIndexed(
                items = audios,
                key = { _, audio -> audio.uriString },
                span = { _, _ -> GridItemSpan(currentLineSpan = singleAudioSpan) },
            ) { index, audio ->
                MusicItem(
                    audio = audio,
                    preferences = preferences,
                    isRecentlyPlayed = audio.path == recentlyPlayedAudio?.path,
                    isFirstItem = index == 0,
                    isLastItem = index == audios.lastIndex,
                    selected = audio.uriString in selectedIds,
                    showFavoriteBadge = onFavoriteBadgeClick != null,
                    favoritePendingRemoval = audio.path in favoritePendingRemovalPaths,
                    onFavoriteBadgeClick = onFavoriteBadgeClick?.let { callback ->
                        { callback(audio) }
                    },
                    onClick = { onAudioClick(audio) },
                    onLongClick = { onAudioLongClick(audio) },
                )
            }
        }
        }
    }
}

@Composable
internal fun FavoriteRemovalUndoBar(
    expiresAtMillis: Long,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var remainingSeconds by remember(expiresAtMillis) {
        mutableIntStateOf(
            ((expiresAtMillis - System.currentTimeMillis()) / 1000L)
                .toInt()
                .coerceIn(0, 5),
        )
    }
    LaunchedEffect(expiresAtMillis) {
        while (expiresAtMillis > System.currentTimeMillis()) {
            val remainingMillis = expiresAtMillis - System.currentTimeMillis()
            remainingSeconds = ((remainingMillis + 999L) / 1000L)
                .toInt()
                .coerceIn(0, 5)
            delay(minOf(200L, remainingMillis))
        }
        remainingSeconds = 0
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.music_favorite_removed, remainingSeconds),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.undo),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                modifier = Modifier
                    .clickable(onClick = onUndo)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
fun NoMusicFound(
    contentPadding: PaddingValues = PaddingValues(),
    onSetupClick: (() -> Unit)? = null,
    message: String? = null,
    description: String? = null,
) {
    MediaLibraryEmptyState(
        icon = NextIcons.Audio,
        message = message ?: stringResource(id = R.string.no_music_found),
        description = description,
        contentPadding = contentPadding,
        actionLabel = if (onSetupClick != null) {
            stringResource(R.string.image_folders_setup)
        } else {
            null
        },
        onActionClick = onSetupClick,
    )
}
