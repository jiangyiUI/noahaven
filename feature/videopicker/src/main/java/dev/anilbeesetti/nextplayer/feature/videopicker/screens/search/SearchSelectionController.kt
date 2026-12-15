package dev.anilbeesetti.nextplayer.feature.videopicker.screens.search

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.common.service.system.SystemService
import dev.anilbeesetti.nextplayer.core.data.repository.MediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PlaylistRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.data.repository.VaultPinRepository
import dev.anilbeesetti.nextplayer.core.data.repository.VaultRepository
import dev.anilbeesetti.nextplayer.core.domain.GetSortedVideosUseCase
import dev.anilbeesetti.nextplayer.core.media.index.BookFileIndex
import dev.anilbeesetti.nextplayer.core.media.index.ComicFileIndex
import dev.anilbeesetti.nextplayer.core.media.index.ImageFileIndex
import dev.anilbeesetti.nextplayer.core.media.index.MediaFileIndex
import dev.anilbeesetti.nextplayer.core.media.services.AudioMediaService
import dev.anilbeesetti.nextplayer.core.media.services.MediaOperationsService
import dev.anilbeesetti.nextplayer.core.media.services.TransferEvent
import dev.anilbeesetti.nextplayer.core.media.services.TransferMode
import dev.anilbeesetti.nextplayer.core.media.services.TransferProgress
import dev.anilbeesetti.nextplayer.core.media.services.withPreservedExtension
import dev.anilbeesetti.nextplayer.core.model.AudioFile
import dev.anilbeesetti.nextplayer.core.model.BookFile
import dev.anilbeesetti.nextplayer.core.model.ComicFile
import dev.anilbeesetti.nextplayer.core.model.ImageFile
import dev.anilbeesetti.nextplayer.core.model.MediaViewMode
import dev.anilbeesetti.nextplayer.core.model.MusicPlaybackSource
import dev.anilbeesetti.nextplayer.core.model.PlaylistSummary
import dev.anilbeesetti.nextplayer.core.model.Video
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.player.service.MusicPlaybackSession
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.MediaInfoDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.RenameDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.images.ImageInfoDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.AddToPlaylistState
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.DeleteConfirmationDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.HideFlowDialogs
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.HideFlowState
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.PlaylistTargetDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.SelectionActionsSheet
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.TransferFlowState
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.TransferProgressDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.state.SelectionItem
import dev.anilbeesetti.nextplayer.feature.videopicker.state.SelectionManager
import dev.anilbeesetti.nextplayer.feature.videopicker.state.rememberSelectionManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

enum class SearchMediaType { VIDEO, AUDIO, IMAGE, COMIC, BOOK }

@Stable
class SearchSelectionController(
    val type: SearchMediaType,
    val selectionManager: SelectionManager,
    private val scope: CoroutineScope,
    private val mediaOperationsService: MediaOperationsService,
    private val mediaRepository: MediaRepository,
    private val playlistRepository: PlaylistRepository,
    private val preferencesRepository: PreferencesRepository,
    private val systemService: SystemService,
    private val getSortedVideosUseCase: GetSortedVideosUseCase,
    private val audioMediaService: AudioMediaService,
    private val mediaFileIndex: MediaFileIndex,
    private val imageFileIndex: ImageFileIndex,
    private val comicFileIndex: ComicFileIndex,
    private val bookFileIndex: BookFileIndex,
    private val vaultRepository: VaultRepository,
    private val vaultPinRepository: VaultPinRepository,
    private val onPlayVideos: (List<Uri>) -> Unit,
    private val onPlayAudios: (List<Uri>, Uri) -> Unit,
    private val onRenameBook: ((String, String) -> Unit)? = null,
    private val onDeleteBooks: ((List<String>) -> Unit)? = null,
    private val onShareBooks: ((List<String>) -> Unit)? = null,
    private val onTransferBooks: ((List<String>, TransferMode) -> Unit)? = null,
    val removalFromShelf: Boolean = false,
    private val favoriteOnly: Boolean = false,
) {
    private data class ResolvedMedia(
        val uri: Uri,
        val path: String,
        val watched: Boolean,
    )

    private var pendingPlaylistItems: Set<SelectionItem> = emptySet()
    private var transferJob: Job? = null

    val playlists: StateFlow<List<PlaylistSummary>> = playlistRepository.observePlaylists()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val transferFlow = MutableStateFlow<TransferFlowState>(TransferFlowState.Idle)
    val addToPlaylistState = MutableStateFlow(AddToPlaylistState())
    var hideFlow by mutableStateOf<HideFlowState>(HideFlowState.Idle)
        private set
    var mediaInfo by mutableStateOf<dev.anilbeesetti.nextplayer.core.model.MediaInfo?>(null)
        private set
    var imageInfo by mutableStateOf<ImageFile?>(null)
        private set
    var renameTarget by mutableStateOf<RenameTarget?>(null)
        private set
    var showDeleteConfirmation by mutableStateOf(false)

    val contentFocusRequester = FocusRequester()

    fun playSelected() {
        val selectedItems = selectionManager.selectionItems
        scope.launch {
            val uris = resolveMedia(selectedItems).map { it.uri }
            if (uris.isEmpty()) return@launch
            when (type) {
                SearchMediaType.VIDEO -> onPlayVideos(uris)
                SearchMediaType.AUDIO -> {
                    preferencesRepository.setLastMusicPlaybackSource(
                        if (favoriteOnly) {
                            MusicPlaybackSource.FAVORITES
                        } else {
                            MusicPlaybackSource.LIBRARY
                        },
                    )
                    onPlayAudios(uris, uris.first())
                }
                else -> Unit
            }
            selectionManager.exitSelectionMode()
        }
    }

    fun showAddToPlaylist() {
        pendingPlaylistItems = selectionManager.selectionItems
        addToPlaylistState.value = AddToPlaylistState(
            isVisible = true,
            hasVideos = pendingPlaylistItems.isNotEmpty(),
        )
    }

    fun dismissAddToPlaylist() {
        pendingPlaylistItems = emptySet()
        addToPlaylistState.value = AddToPlaylistState()
    }

    fun addToPlaylist(playlistId: Long) {
        scope.launch {
            val uris = resolveMedia(pendingPlaylistItems).map { it.uri.toString() }
            if (uris.isNotEmpty()) playlistRepository.addVideos(playlistId, uris)
            dismissAddToPlaylist()
            selectionManager.exitSelectionMode()
        }
    }

    fun createPlaylist(name: String) {
        scope.launch {
            val uris = resolveMedia(pendingPlaylistItems).map { it.uri.toString() }
            if (uris.isNotEmpty()) playlistRepository.create(name, uris)
            dismissAddToPlaylist()
            selectionManager.exitSelectionMode()
        }
    }

    fun shareSelected() {
        val selectedItems = selectionManager.selectionItems
        scope.launch {
            val media = resolveMedia(selectedItems)
            if (media.isEmpty()) return@launch
            if (type == SearchMediaType.BOOK && onShareBooks != null) {
                onShareBooks(media.map { it.path })
                return@launch
            }
            val mime = when (type) {
                SearchMediaType.VIDEO -> "video/*"
                SearchMediaType.AUDIO -> "audio/*"
                SearchMediaType.IMAGE -> "image/*"
                SearchMediaType.COMIC -> {
                    val paths = media.map { it.path }
                    when {
                        paths.all { it.endsWith(".pdf", true) } -> "application/pdf"
                        paths.none { it.endsWith(".pdf", true) } -> "application/zip"
                        else -> "*/*"
                    }
                }

                SearchMediaType.BOOK -> "*/*"
            }
            mediaOperationsService.shareMedia(media.map { it.uri }, mime)
        }
    }

    fun deleteSelected() {
        val selectedItems = selectionManager.selectionItems
        scope.launch {
            val media = resolveMedia(selectedItems)
            if (media.isEmpty()) return@launch
            if (type == SearchMediaType.BOOK && onDeleteBooks != null) {
                onDeleteBooks(media.map { it.path })
                return@launch
            }
            val uris = media.map { it.uri }
            val deleted = mediaOperationsService.deleteMedia(uris, permanently = true)
            if (deleted && (type == SearchMediaType.VIDEO || type == SearchMediaType.AUDIO)) {
                if (type == SearchMediaType.AUDIO) {
                    MusicPlaybackSession.notifyDeleted(uris.map { it.toString() })
                }
                mediaRepository.removePlaybackHistory(uris.map { it.toString() })
            }
            if (type == SearchMediaType.COMIC) {
                media.forEach {
                    comicFileIndex.deleteProgress(it.path)
                    comicFileIndex.deletePassword(it.path)
                }
            }
            if (type == SearchMediaType.IMAGE && deleted) {
                imageFileIndex.removePaths(media.map { it.path })
            }
            if (type == SearchMediaType.BOOK) {
                media.forEach {
                    bookFileIndex.deleteProgress(it.path)
                    preferencesRepository.clearPdfReadingPosition(it.path)
                    bookFileIndex.deletePassword(it.path)
                }
            }
            refreshAfterChange()
        }
    }

    /** 书架内搜索的删除只移除书架条目，具体删除记录由书籍模块完成。 */
    fun removeBooksFromShelf() {
        if (type != SearchMediaType.BOOK || !removalFromShelf) return
        val paths = selectionManager.selectionItems
            .mapNotNull { (it as? SelectionItem.Video)?.path }
            .distinct()
        onDeleteBooks?.invoke(paths)
    }

    fun setSelectedWatched(watched: Boolean) {
        val selectedItems = selectionManager.selectionItems
        scope.launch {
            val media = resolveMedia(selectedItems)
            when (type) {
                SearchMediaType.VIDEO, SearchMediaType.AUDIO ->
                    mediaRepository.setMediumWatched(media.map { it.uri.toString() }, watched)

                SearchMediaType.COMIC -> media.forEach {
                    if (watched) {
                        comicFileIndex.setWatched(it.path, true)
                    } else {
                        comicFileIndex.deleteProgress(it.path)
                    }
                }

                SearchMediaType.IMAGE, SearchMediaType.BOOK -> Unit
            }
            selectionManager.exitSelectionMode()
        }
    }

    fun startRename() {
        val item = selectionManager.selectionItems.singleOrNull() ?: return
        renameTarget = if (item is SelectionItem.Folder) {
            RenameTarget.Folder(item.path, File(item.path).name)
        } else {
            val file = item as SelectionItem.Video
            RenameTarget.File(
                uri = file.uriString.toUri(),
                path = file.path,
                name = File(file.path).name.substringBeforeLast('.'),
            )
        }
    }

    fun rename(newName: String) {
        val target = renameTarget ?: return
        if (type == SearchMediaType.BOOK && onRenameBook != null &&
            target is RenameTarget.File
        ) {
            onRenameBook(target.path, newName)
            renameTarget = null
            selectionManager.exitSelectionMode()
            return
        }
        scope.launch {
            val renamed = mediaOperationsService.renameMedia(target.uri, newName)
            if (renamed) {
                val oldPath = target.path
                val newPath = if (target is RenameTarget.Folder) {
                    File(File(oldPath).parentFile, newName).path
                } else {
                    newName.withPreservedExtension(File(oldPath).name).let { finalName ->
                        File(File(oldPath).parentFile, finalName).path
                    }
                }
                if (target is RenameTarget.Folder && type == SearchMediaType.AUDIO) {
                    val prefix = oldPath.trimEnd('/') + "/"
                    preferencesRepository.applicationPreferences.value.musicFavorites.keys
                        .filter { it.startsWith(prefix) }
                        .forEach { favoritePath ->
                            preferencesRepository.moveMusicFavorite(
                                favoritePath,
                                newPath + favoritePath.removePrefix(oldPath),
                            )
                        }
                }
                if (target is RenameTarget.File) {
                    when (type) {
                        SearchMediaType.VIDEO, SearchMediaType.AUDIO -> {
                            if (type == SearchMediaType.AUDIO) {
                                preferencesRepository.moveMusicFavorite(oldPath, newPath)
                            }
                            if (target.uri.scheme == "file") {
                                val newUri = when (type) {
                                    SearchMediaType.AUDIO -> audioMediaService
                                        .fetchAudios(File(newPath).parent)
                                        .firstOrNull { it.path == newPath }
                                        ?.uriString

                                    else -> mediaRepository
                                        .fetchVideos(File(newPath).parent)
                                        .firstOrNull { it.path == newPath }
                                        ?.uriString
                                } ?: Uri.fromFile(File(newPath)).toString()
                                mediaRepository.movePlaybackState(
                                    target.uri.toString(),
                                    newUri,
                                )
                            }
                        }

                        SearchMediaType.COMIC -> {
                            comicFileIndex.moveProgress(oldPath, newPath)
                            comicFileIndex.movePassword(oldPath, newPath)
                            if (preferencesRepository.applicationPreferences.value.lastViewedComicPath == oldPath) {
                                preferencesRepository.updateApplicationPreferences {
                                    it.copy(lastViewedComicPath = newPath)
                                }
                            }
                        }

                        SearchMediaType.IMAGE, SearchMediaType.BOOK -> Unit
                    }
                }
                refreshAfterChange()
            }
            renameTarget = null
            selectionManager.exitSelectionMode()
        }
    }

    fun transferSelected(mode: TransferMode) {
        val selectedItems = selectionManager.selectionItems
        if (type == SearchMediaType.BOOK && onTransferBooks != null) {
            scope.launch {
                val paths = resolveMedia(selectedItems).map { it.path }
                if (paths.isNotEmpty()) onTransferBooks(paths, mode)
            }
            selectionManager.exitSelectionMode()
            return
        }
        scope.launch {
            val targetFolder = systemService.pickFolder() ?: return@launch
            val media = resolveMedia(selectedItems)
            if (media.isEmpty()) return@launch
            val sourcePathsByUri = media.associate { it.uri.toString() to it.path }
            transferJob?.cancel()
            transferFlow.value = TransferFlowState.Processing(
                mode,
                TransferProgress(totalFiles = media.size),
            )
            transferJob = scope.launch {
                mediaOperationsService.transferMedia(
                    media.map { it.uri },
                    targetFolder,
                    mode,
                ).catch {
                    transferFlow.value = TransferFlowState.Idle
                }.collect { event ->
                    when (event) {
                        is TransferEvent.Progress -> transferFlow.value =
                            TransferFlowState.Processing(mode, event.progress)

                        is TransferEvent.Completed -> {
                            event.movedFiles.forEach { moved ->
                                val fromPath = moved.sourceUri.path ?: return@forEach
                                when (type) {
                                    SearchMediaType.VIDEO, SearchMediaType.AUDIO -> {
                                        if (type == SearchMediaType.AUDIO) {
                                            val oldAudioPath = sourcePathsByUri[
                                                moved.sourceUri.toString(),
                                            ] ?: fromPath
                                            preferencesRepository.moveMusicFavorite(
                                                oldAudioPath,
                                                moved.destinationPath,
                                            )
                                        }
                                        val newUri = when (type) {
                                            SearchMediaType.AUDIO -> audioMediaService
                                                .fetchAudios(File(moved.destinationPath).parent)
                                                .firstOrNull { it.path == moved.destinationPath }
                                                ?.uriString

                                            else -> mediaRepository
                                                .fetchVideos(File(moved.destinationPath).parent)
                                                .firstOrNull { it.path == moved.destinationPath }
                                                ?.uriString
                                        } ?: Uri.fromFile(File(moved.destinationPath)).toString()
                                        mediaRepository.movePlaybackState(
                                    fromUri = moved.sourceUri.toString(),
                                    toUri = newUri,
                                )
                                    }

                                    SearchMediaType.COMIC -> {
                                        comicFileIndex.moveProgress(fromPath, moved.destinationPath)
                                        comicFileIndex.movePassword(fromPath, moved.destinationPath)
                                        if (preferencesRepository.applicationPreferences.value.lastViewedComicPath == fromPath) {
                                            preferencesRepository.updateApplicationPreferences {
                                                it.copy(lastViewedComicPath = moved.destinationPath)
                                            }
                                        }
                                    }

                                    SearchMediaType.IMAGE, SearchMediaType.BOOK -> Unit
                                }
                            }
                            transferFlow.value = TransferFlowState.Idle
                            transferJob = null
                            refreshAfterChange()
                        }
                    }
                }
            }
            selectionManager.exitSelectionMode()
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
        transferJob = null
        transferFlow.value = TransferFlowState.Idle
    }

    fun showInfo() {
        val item = selectionManager.selectionItems.singleOrNull() ?: return
        if (item is SelectionItem.Folder) return
        selectionManager.exitSelectionMode()
        val path = (item as SelectionItem.Video).path
        scope.launch {
            when (type) {
                SearchMediaType.VIDEO -> mediaInfo = mediaRepository.getMediaInfo(item.uriString)
                SearchMediaType.IMAGE -> imageInfo = imageFileIndex.entries.value
                    ?.firstOrNull { it.path == path }

                SearchMediaType.AUDIO, SearchMediaType.COMIC, SearchMediaType.BOOK -> Unit
            }
        }
    }

    fun requestHide() {
        if (type != SearchMediaType.VIDEO) return
        val selectedItems = selectionManager.selectionItems
        selectionManager.exitSelectionMode()
        scope.launch {
            val videos = resolveVideosForHide(selectedItems)
            if (videos.isEmpty()) return@launch
            hideFlow = when {
                !vaultPinRepository.hasPinSet() -> HideFlowState.SetupPin(videos)
                !vaultPinRepository.hasShownHideConfirmation() -> HideFlowState.ConfirmHide(videos)
                else -> {
                    hideVideos(videos)
                    HideFlowState.Idle
                }
            }
        }
    }

    fun setVaultPinAndHide(pin: String) {
        val videos = (hideFlow as? HideFlowState.SetupPin)?.items ?: return
        scope.launch {
            vaultPinRepository.setPin(pin)
            hideVideos(videos)
            vaultPinRepository.setHideConfirmationShown()
            hideFlow = HideFlowState.BiometricSetup
        }
    }

    fun confirmHide() {
        val videos = (hideFlow as? HideFlowState.ConfirmHide)?.items ?: return
        scope.launch {
            hideVideos(videos)
            vaultPinRepository.setHideConfirmationShown()
            hideFlow = HideFlowState.Idle
        }
    }

    fun completeBiometricSetup(enabled: Boolean) {
        scope.launch {
            vaultPinRepository.setBiometricEnabled(enabled)
            hideFlow = HideFlowState.Idle
        }
    }

    fun dismissHideFlow() {
        hideFlow = HideFlowState.Idle
    }

    fun dismissRename() {
        renameTarget = null
    }

    fun dismissMediaInfo() {
        mediaInfo = null
    }

    fun dismissImageInfo() {
        imageInfo = null
    }

    private suspend fun hideVideos(videos: List<Video>) {
        hideFlow = HideFlowState.Processing
        vaultRepository.hideVideos(videos)
        hideFlow = HideFlowState.Idle
        refreshAfterChange()
    }

    private suspend fun resolveVideosForHide(items: Set<SelectionItem>): List<Video> =
        resolveMedia(items).mapNotNull { resolved ->
            mediaRepository.getVideoByUri(resolved.uri.toString())
        }

    private suspend fun resolveMedia(items: Set<SelectionItem>): List<ResolvedMedia> {
        val preferences = preferencesRepository.applicationPreferences.value
        val imageRoots = preferences.imageFolders.mapTo(hashSetOf()) {
            it.trimEnd('/').ifEmpty { "/" }
        }
        val comicRoots = preferences.comicFolders.mapTo(hashSetOf()) {
            it.trimEnd('/').ifEmpty { "/" }
        }
        val bookRoots = preferences.bookFolders.mapTo(hashSetOf()) {
            it.trimEnd('/').ifEmpty { "/" }
        }
        val result = ArrayList<ResolvedMedia>()
        for (item in items) {
            when (item) {
                is SelectionItem.Video -> result += ResolvedMedia(
                    uri = item.uriString.toUri(),
                    path = item.path,
                    watched = item.watched,
                )

                is SelectionItem.Folder -> {
                    val prefix = item.path.trimEnd('/') + "/"
                    val files = when (type) {
                        SearchMediaType.VIDEO -> getSortedVideosUseCase(item.path)
                            .first()
                            .let { videos ->
                                if (preferencesRepository.applicationPreferences.value.mediaViewMode ==
                                    MediaViewMode.FOLDERS
                                ) {
                                    videos.filter { it.parentPath == item.path }
                                } else {
                                    videos
                                }
                            }
                            .map {
                                ResolvedMedia(
                                    uri = it.uriString.toUri(),
                                    path = it.path,
                                    watched = it.watched,
                                )
                            }

                        SearchMediaType.AUDIO -> audioMediaService.fetchAudios(item.path)
                            .filter { audio ->
                                preferences.excludeAudioFolders.none { excluded ->
                                    audio.parentPath == excluded ||
                                        audio.parentPath.startsWith(excluded.trimEnd('/') + "/")
                                }
                            }
                            .map {
                                ResolvedMedia(it.uriString.toUri(), it.path, it.watched)
                            }

                        SearchMediaType.IMAGE -> imageFileIndex.entries.value.orEmpty()
                            .filter {
                                it.path.startsWith(prefix) &&
                                    it.whitelistRoot.trimEnd('/') in imageRoots &&
                                    (preferences.ignoreNoMedia || !it.noMediaHidden)
                            }
                            .map {
                                ResolvedMedia(it.uriString.toUri(), it.path, false)
                            }

                        SearchMediaType.COMIC -> comicFileIndex.entries.value.orEmpty()
                            .filter {
                                it.path.startsWith(prefix) &&
                                    it.whitelistRoot.trimEnd('/') in comicRoots &&
                                    (preferences.ignoreNoMedia || !it.noMediaHidden)
                            }
                            .map {
                                ResolvedMedia(
                                    Uri.fromFile(File(it.path)),
                                    it.path,
                                    it.watched,
                                )
                            }

                        SearchMediaType.BOOK -> bookFileIndex.entries.value.orEmpty()
                            .filter {
                                it.path.startsWith(prefix) &&
                                    it.whitelistRoot.trimEnd('/') in bookRoots &&
                                    (preferences.ignoreNoMedia || !it.noMediaHidden)
                            }
                            .map {
                                ResolvedMedia(
                                    Uri.fromFile(File(it.path)),
                                    it.path,
                                    false,
                                )
                            }
                    }
                    result += files
                }
            }
        }
        return result.distinctBy { it.path }
    }

    private suspend fun refreshAfterChange() {
        when (type) {
            SearchMediaType.VIDEO -> mediaFileIndex.refreshNow(null)
            SearchMediaType.AUDIO -> audioMediaService.requestRefresh(null, force = true)
            SearchMediaType.IMAGE -> imageFileIndex.requestRefresh(
                preferencesRepository.applicationPreferences.value.imageFolders,
                null,
                force = true,
            )

            SearchMediaType.COMIC -> comicFileIndex.requestRefresh(
                preferencesRepository.applicationPreferences.value.comicFolders,
                null,
                force = true,
            )

            SearchMediaType.BOOK -> bookFileIndex.requestRefresh(
                preferencesRepository.applicationPreferences.value.bookFolders,
                null,
                force = true,
            )
        }
    }

    sealed interface RenameTarget {
        val uri: Uri
        val path: String
        val name: String

        data class File(
            override val uri: Uri,
            override val path: String,
            override val name: String,
        ) : RenameTarget

        data class Folder(
            override val path: String,
            override val name: String,
        ) : RenameTarget {
            override val uri: Uri = Uri.fromFile(java.io.File(path))
        }
    }
}

@Composable
fun rememberSearchSelectionController(
    type: SearchMediaType,
    onPlayVideos: (List<Uri>) -> Unit = {},
    onPlayAudios: (List<Uri>, Uri) -> Unit = { _, _ -> },
    onRenameBook: ((String, String) -> Unit)? = null,
    onDeleteBooks: ((List<String>) -> Unit)? = null,
    onShareBooks: ((List<String>) -> Unit)? = null,
    onTransferBooks: ((List<String>, TransferMode) -> Unit)? = null,
    removalFromShelf: Boolean = false,
    favoriteOnly: Boolean = false,
    selectionManager: SelectionManager = rememberSelectionManager(),
): SearchSelectionController {
    val scope = rememberCoroutineScope()
    val mediaOperationsService = koinInject<MediaOperationsService>()
    val mediaRepository = koinInject<MediaRepository>()
    val playlistRepository = koinInject<PlaylistRepository>()
    val preferencesRepository = koinInject<PreferencesRepository>()
    val systemService = koinInject<SystemService>()
    val getSortedVideosUseCase = koinInject<GetSortedVideosUseCase>()
    val audioMediaService = koinInject<AudioMediaService>()
    val mediaFileIndex = koinInject<MediaFileIndex>()
    val imageFileIndex = koinInject<ImageFileIndex>()
    val comicFileIndex = koinInject<ComicFileIndex>()
    val bookFileIndex = koinInject<BookFileIndex>()
    val vaultRepository = koinInject<VaultRepository>()
    val vaultPinRepository = koinInject<VaultPinRepository>()
    return remember(type, selectionManager, favoriteOnly) {
        SearchSelectionController(
            type = type,
            selectionManager = selectionManager,
            scope = scope,
            mediaOperationsService = mediaOperationsService,
            mediaRepository = mediaRepository,
            playlistRepository = playlistRepository,
            preferencesRepository = preferencesRepository,
            systemService = systemService,
            getSortedVideosUseCase = getSortedVideosUseCase,
            audioMediaService = audioMediaService,
            mediaFileIndex = mediaFileIndex,
            imageFileIndex = imageFileIndex,
            comicFileIndex = comicFileIndex,
            bookFileIndex = bookFileIndex,
            vaultRepository = vaultRepository,
            vaultPinRepository = vaultPinRepository,
            onPlayVideos = onPlayVideos,
            onPlayAudios = onPlayAudios,
            onRenameBook = onRenameBook,
            onDeleteBooks = onDeleteBooks,
            onShareBooks = onShareBooks,
            onTransferBooks = onTransferBooks,
            removalFromShelf = removalFromShelf,
            favoriteOnly = favoriteOnly,
        )
    }
}

fun AudioFile.toSearchSelectionItem() = SelectionItem.Video(
    name = displayName,
    uriString = uriString,
    path = path,
    watched = watched,
)

fun ImageFile.toSearchSelectionItem() = SelectionItem.Video(
    name = displayName,
    uriString = uriString,
    path = path,
)

fun ComicFile.toSearchSelectionItem() = SelectionItem.Video(
    name = displayName,
    uriString = Uri.fromFile(File(path)).toString(),
    path = path,
    watched = watched,
)

fun BookFile.toSearchSelectionItem() = SelectionItem.Video(
    name = displayName,
    uriString = Uri.fromFile(File(path)).toString(),
    path = path,
)

@Composable
fun SearchSelectionTopBar(
    controller: SearchSelectionController,
    allItems: Set<SelectionItem>,
) {
    val manager = controller.selectionManager
    val selectedCount = manager.selectionItems.size
    NextTopAppBar(
        title = { Text(text = "", maxLines = 1) },
        navigationIcon = {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable { manager.exitSelectionMode() }
                    .padding(8.dp)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(NextIcons.Close, contentDescription = stringResource(R.string.navigate_up))
                Text(
                    text = stringResource(R.string.m_n_selected, selectedCount, allItems.size),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
        actions = {
            val allSelected = allItems.isNotEmpty() && selectedCount >= allItems.size
            FilledTonalIconButton(onClick = {
                if (allSelected) manager.clearSelection() else manager.selectAll(allItems)
            }) {
                Icon(
                    imageVector = if (allSelected) NextIcons.DeselectAll else NextIcons.SelectAll,
                    contentDescription = stringResource(
                        if (allSelected) R.string.deselect_all else R.string.select_all,
                    ),
                )
            }
        },
    )
}

@Composable
fun SearchSelectionBottomBar(
    controller: SearchSelectionController,
    favoriteOnly: Boolean = false,
    onFavoriteAction: (() -> Unit)? = null,
    onAddToShelf: ((List<String>) -> Unit)? = null,
    onMoveToGroup: ((List<String>) -> Unit)? = null,
) {
    val manager = controller.selectionManager
    val items = manager.selectionItems
    val paths = items.mapNotNull { (it as? SelectionItem.Video)?.path }.distinct()
    val singleItem = items.singleOrNull()
    val allWatched = items.isNotEmpty() && items.all {
        it is SelectionItem.Video && it.watched
    }
    SelectionActionsSheet(
        show = manager.isInSelectionMode && items.isNotEmpty(),
        contentFocusRequester = controller.contentFocusRequester,
        showRenameAction = !favoriteOnly && singleItem != null,
        showInfoAction = !favoriteOnly && singleItem is SelectionItem.Video &&
            (controller.type == SearchMediaType.VIDEO || controller.type == SearchMediaType.IMAGE),
        showHideAction = !favoriteOnly && controller.type == SearchMediaType.VIDEO,
        showPlayAction = controller.type == SearchMediaType.VIDEO ||
            controller.type == SearchMediaType.AUDIO,
        showAddToPlaylistAction = controller.type == SearchMediaType.VIDEO ||
            controller.type == SearchMediaType.AUDIO,
        showAddToShelfAction = controller.type == SearchMediaType.BOOK &&
            !controller.removalFromShelf && onAddToShelf != null,
        showShareAction = !favoriteOnly && (
            controller.type == SearchMediaType.VIDEO ||
                controller.type == SearchMediaType.AUDIO ||
                (controller.type == SearchMediaType.BOOK && !controller.removalFromShelf) ||
                (controller.type != SearchMediaType.BOOK && items.any { it is SelectionItem.Video })
            ),
        showCopyAction = !favoriteOnly && (
            controller.type != SearchMediaType.BOOK ||
                !controller.removalFromShelf
            ),
        showMoveAction = !favoriteOnly && (
            controller.type != SearchMediaType.BOOK ||
                if (controller.removalFromShelf) onMoveToGroup != null else true
            ),
        showToggleFinishedAction = !favoriteOnly &&
            controller.type != SearchMediaType.IMAGE &&
            controller.type != SearchMediaType.BOOK,
        showDeleteAction = !favoriteOnly,
        showFavoriteAction = favoriteOnly && onFavoriteAction != null,
        favoriteLabelRes = R.string.remove_from_favorites,
        deleteLabelRes = if (controller.removalFromShelf) {
            R.string.book_shelf_clear
        } else {
            R.string.delete
        },
        toggleFinishedLabelRes = when {
            controller.type == SearchMediaType.AUDIO && allWatched ->
                R.string.media_mark_unlistened

            controller.type == SearchMediaType.AUDIO -> R.string.media_mark_listened
            allWatched -> R.string.media_mark_unwatched
            else -> R.string.media_mark_watched
        },
        onToggleFinishedAction = { controller.setSelectedWatched(!allWatched) },
        onFavoriteAction = { onFavoriteAction?.invoke() },
        onPlayAction = controller::playSelected,
        onAddToPlaylistAction = controller::showAddToPlaylist,
        onRenameAction = controller::startRename,
        onShareAction = controller::shareSelected,
        onCopyAction = {
            controller.transferSelected(TransferMode.COPY)
        },
        onMoveAction = {
            if (controller.type == SearchMediaType.BOOK &&
                controller.removalFromShelf
            ) {
                onMoveToGroup?.invoke(paths)
            } else {
                controller.transferSelected(TransferMode.MOVE)
            }
        },
        onAddToShelfAction = { onAddToShelf?.invoke(paths) },
        onInfoAction = controller::showInfo,
        onHideAction = controller::requestHide,
        onDeleteAction = { controller.showDeleteConfirmation = true },
    )
}

@Composable
fun SearchSelectionDialogs(controller: SearchSelectionController) {
    val manager = controller.selectionManager
    if (controller.showDeleteConfirmation) {
        DeleteConfirmationDialog(
            selectionItems = manager.selectionItems,
            isAudio = controller.type == SearchMediaType.AUDIO,
            comicMode = controller.type == SearchMediaType.IMAGE ||
                controller.type == SearchMediaType.COMIC,
            bookMode = controller.type == SearchMediaType.BOOK,
            removalFromShelf = controller.removalFromShelf,
            onConfirm = {
                if (controller.type == SearchMediaType.BOOK &&
                    controller.removalFromShelf
                ) {
                    controller.removeBooksFromShelf()
                } else {
                    controller.deleteSelected()
                }
                controller.showDeleteConfirmation = false
                manager.exitSelectionMode()
            },
            onCancel = { controller.showDeleteConfirmation = false },
        )
    }

    controller.renameTarget?.let { target ->
        RenameDialog(
            name = target.name,
            onDismiss = controller::dismissRename,
            onDone = controller::rename,
        )
    }

    val transfer by controller.transferFlow.collectAsStateWithLifecycle()
    (transfer as? TransferFlowState.Processing)?.let {
        TransferProgressDialog(it.mode, it.progress, controller::cancelTransfer)
    }

    val playlistState by controller.addToPlaylistState.collectAsStateWithLifecycle()
    if (playlistState.isVisible) {
        val playlists by controller.playlists.collectAsStateWithLifecycle()
        PlaylistTargetDialog(
            playlists = playlists,
            state = playlistState,
            onDismissRequest = controller::dismissAddToPlaylist,
            onPlaylistSelected = controller::addToPlaylist,
            onCreatePlaylist = controller::createPlaylist,
        )
    }

    controller.mediaInfo?.let {
        MediaInfoDialog(it, controller::dismissMediaInfo)
    }
    controller.imageInfo?.let {
        ImageInfoDialog(it, controller::dismissImageInfo)
    }

    HideFlowDialogs(
        hideFlow = controller.hideFlow,
        onConfirmHide = controller::confirmHide,
        onSetPinAndHide = controller::setVaultPinAndHide,
        onBiometricSetupComplete = controller::completeBiometricSetup,
        onDismiss = controller::dismissHideFlow,
    )

    LaunchedEffect(manager.isInSelectionMode) {
        if (!manager.isInSelectionMode) controller.showDeleteConfirmation = false
    }
}
