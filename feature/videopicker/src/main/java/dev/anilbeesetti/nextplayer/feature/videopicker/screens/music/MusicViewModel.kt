package dev.anilbeesetti.nextplayer.feature.videopicker.screens.music

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.BaseColumns
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.common.extensions.getPath
import dev.anilbeesetti.nextplayer.core.common.extensions.hasAllFilesAccess
import dev.anilbeesetti.nextplayer.core.common.extensions.prettyName
import dev.anilbeesetti.nextplayer.core.common.service.system.SystemService
import dev.anilbeesetti.nextplayer.core.data.repository.MediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PlaylistRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.services.AudioMediaService
import dev.anilbeesetti.nextplayer.core.media.services.MediaOperationsService
import dev.anilbeesetti.nextplayer.core.media.services.TransferEvent
import dev.anilbeesetti.nextplayer.core.media.services.TransferMode
import dev.anilbeesetti.nextplayer.core.media.services.TransferProgress
import dev.anilbeesetti.nextplayer.core.media.services.withPreservedExtension
import dev.anilbeesetti.nextplayer.core.media.sync.MediaSynchronizer
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.AudioFile
import dev.anilbeesetti.nextplayer.core.model.Folder
import dev.anilbeesetti.nextplayer.core.model.MediaViewMode
import dev.anilbeesetti.nextplayer.core.model.MusicLibraryTab
import dev.anilbeesetti.nextplayer.core.model.MusicPlaybackSource
import dev.anilbeesetti.nextplayer.core.model.PlaylistSummary
import dev.anilbeesetti.nextplayer.core.model.Sort
import dev.anilbeesetti.nextplayer.core.model.Video
import dev.anilbeesetti.nextplayer.feature.player.service.MusicPlaybackSession
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.AddToPlaylistState
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.TransferFlowState
import dev.anilbeesetti.nextplayer.feature.videopicker.state.SelectionItem
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.KoinViewModel
import org.koin.core.annotation.Named

@KoinViewModel
class MusicViewModel(
    private val audioMediaService: AudioMediaService,
    private val preferencesRepository: PreferencesRepository,
    private val mediaOperationsService: MediaOperationsService,
    private val playlistRepository: PlaylistRepository,
    private val mediaRepository: MediaRepository,
    private val mediaSynchronizer: MediaSynchronizer,
    private val systemService: SystemService,
    private val context: Context,
    @Named(DiQualifiers.DEFAULT_DISPATCHER) private val defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {

    data class Output(
        val playAudios: (List<Uri>, Uri) -> Unit,
        val openSettings: () -> Unit,
        val openSearch: (favoriteOnly: Boolean) -> Unit,
    )

    internal var output: Output = Output(
        playAudios = { _, _ -> },
        openSettings = {},
        openSearch = {},
    )

    private val folderPath = MutableStateFlow<String?>(null)

    // 记录进入过的目录，返回时回到上一个访问的目录而不是父目录
    private val folderHistory = mutableListOf<String?>()
    private val audiosInternal = MutableStateFlow<Result<List<AudioFile>>?>(null)
    private val allAudiosInternal = MutableStateFlow<List<AudioFile>>(emptyList())
    private val refreshing = MutableStateFlow(value = false)

    // 完整播放历史，用于在当前目录内标记上次播放的音频
    private val playbackHistory = MutableStateFlow(value = emptyList<Video>())

    // uri -> 播放位置，用于在封面底部画进度条（样式与视频库一致）
    private val playbackPositions = MutableStateFlow<Map<String, Long>>(value = emptyMap())
    private val watchedUris = MutableStateFlow<Set<String>>(value = emptySet())

    // 把播放位置和完成状态贴到音频上：同一目录下每首歌各自带自己的进度
    private val audiosWithProgress = combine(
        audiosInternal,
        playbackPositions,
        watchedUris,
    ) { result, positions, watched ->
        result?.map { audios ->
            audios.map { audio ->
                audio.copy(
                    playbackPosition = positions[audio.uriString],
                    watched = audio.uriString in watched,
                )
            }
        }
    }

    private val allAudiosWithProgress = combine(
        allAudiosInternal,
        playbackPositions,
        watchedUris,
    ) { audios, positions, watched ->
        audios.map { audio ->
            audio.copy(
                playbackPosition = positions[audio.uriString],
                watched = audio.uriString in watched,
            )
        }
    }

    // 取消喜欢后立即从列表隐藏；5 秒撤销窗口结束或离开喜欢页时才写入正式删除。
    private val pendingFavoriteRemovals = MutableStateFlow<Set<String>>(emptySet())
    val pendingFavoriteRemovalPaths: StateFlow<Set<String>> = pendingFavoriteRemovals.asStateFlow()
    private val favoriteRemovalMessageInternal = MutableStateFlow<FavoriteRemovalMessage?>(null)
    val favoriteRemovalMessage: StateFlow<FavoriteRemovalMessage?> =
        favoriteRemovalMessageInternal.asStateFlow()
    private val favoriteRemovalJobs = mutableMapOf<String, Job>()
    private val favoriteRemovalBatches = mutableMapOf<Long, Set<String>>()
    private var favoriteRemovalMessageId = 0L

    /** 喜欢页跨目录展示，不受当前目录和音乐库排除文件夹影响。 */
    val favoriteAudios: StateFlow<List<AudioFile>> = combine(
        allAudiosWithProgress,
        preferencesRepository.applicationPreferences,
        pendingFavoriteRemovals,
    ) { audios, preferences, pendingRemovals ->
        val favorites = preferences.musicFavorites
        val sort = Sort(
            by = preferences.musicFavoriteSortBy.sanitizedForFavorites(),
            order = preferences.musicFavoriteSortOrder,
        )
        val comparator = when (sort.by) {
            Sort.By.TITLE -> compareBy<AudioFile> { it.displayName.lowercase() }
                .thenBy { it.path.lowercase() }

            Sort.By.SHELF_ADDED -> compareBy<AudioFile> { favorites[it.path] ?: 0L }
                .thenBy { it.displayName.lowercase() }

            else -> compareBy<AudioFile> { favorites[it.path] ?: 0L }
                .thenBy { it.displayName.lowercase() }
        }.let { if (sort.order == Sort.Order.DESCENDING) it.reversed() else it }
        audios.filter { it.path in favorites && it.path !in pendingRemovals }
            .sortedWith(comparator)
    }.flowOn(defaultDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val favoritePreferences: StateFlow<ApplicationPreferences> =
        preferencesRepository.applicationPreferences.map { it.toFavoritePreferences() }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = ApplicationPreferences().toFavoritePreferences(),
            )

    val tabOrder: StateFlow<List<MusicLibraryTab>> =
        preferencesRepository.applicationPreferences.map {
            MusicLibraryTab.sanitize(it.musicLibraryTabOrder)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MusicLibraryTab.defaultOrder,
        )

    val playlists: StateFlow<List<PlaylistSummary>> = playlistRepository.observePlaylists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
            initialValue = emptyList(),
        )

    val addToPlaylistState = MutableStateFlow(value = AddToPlaylistState())
    val transferFlowState = MutableStateFlow<TransferFlowState>(value = TransferFlowState.Idle)

    private var pendingSelection: Set<SelectionItem> = emptySet()
    private var transferJob: Job? = null

    val state: StateFlow<MusicUiState> = combine(
        folderPath,
        audiosWithProgress,
        preferencesRepository.applicationPreferences,
        refreshing,
        playbackHistory,
    ) { path, audiosResult, preferences, isRefreshing, history ->
        audiosResult.toUiState(
            path = path,
            preferences = preferences,
            refreshing = isRefreshing,
            playbackHistory = history,
        )
    }
        .flowOn(context = defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
            initialValue = MusicUiState(
                isLoading = true,
                hasAllFilesAccess = context.hasAllFilesAccess(),
                preferences = preferencesRepository.applicationPreferences.value
                    .toMusicPreferences(),
            ),
        )

    init {
        if (context.hasAllFilesAccess()) {
            refresh()
        }
        // 跟随 MediaStore 变化（含首页下拉触发的整卷扫描）自动更新音乐列表
        viewModelScope.launch(defaultDispatcher) {
            audioMediaService.observeAudios().collect { audios ->
                allAudiosInternal.value = audios
                val path = folderPath.value
                val prefix = path?.trimEnd('/')?.plus(PATH_SEPARATOR)
                audiosInternal.value = Result.success(
                    audios.filter { audio ->
                        prefix == null ||
                            audio.path.startsWith(prefix = prefix)
                    },
                )
            }
        }
        viewModelScope.launch(defaultDispatcher) {
            mediaRepository.observePlaybackHistory().collect { history ->
                playbackHistory.value = history
            }
        }
        // 播放位置变化（正在播放、拖动进度、换曲）时刷新封面进度条
        viewModelScope.launch(defaultDispatcher) {
            mediaRepository.observePlaybackPositions().collect { positions ->
                playbackPositions.value = positions
            }
        }
        viewModelScope.launch(defaultDispatcher) {
            mediaRepository.observeWatchedUris().collect { watchedUris.value = it }
        }
    }

    fun onAction(action: MusicAction) {
        when (action) {
            is MusicAction.OnFolderClick -> {
                if (action.folderPath != folderPath.value) {
                    folderHistory.add(folderPath.value)
                }
                folderPath.value = action.folderPath
                refresh(force = true)
            }

            is MusicAction.OnNavigateUpClick -> {
                if (folderPath.value == null) return
                folderPath.value = folderHistory.removeLastOrNull()
                refresh(force = true)
            }

            is MusicAction.OnSearchClick -> output.openSearch(action.favoriteOnly)

            MusicAction.OnSettingsClick -> output.openSettings()

            is MusicAction.OnAudioClick -> {
                val playlist = state.value.audios.map { it.uriString.toUri() }
                if (playlist.isEmpty()) return
                playAudios(playlist, action.audio.uriString.toUri(), MusicPlaybackSource.LIBRARY)
            }

            is MusicAction.OnFavoriteAudioClick -> {
                val playlist = favoriteAudios.value.map { it.uriString.toUri() }
                if (playlist.isEmpty()) return
                playAudios(
                    playlist,
                    action.audio.uriString.toUri(),
                    MusicPlaybackSource.FAVORITES,
                )
            }

            is MusicAction.OnPlayAllClick -> resumeOrPlayAll(fromFavorites = false)

            is MusicAction.OnPlayAllFavoritesClick -> resumeOrPlayAll(fromFavorites = true)

            is MusicAction.UpdatePreferences -> updatePreferences(action.preferences)

            is MusicAction.OnPermissionAccepted -> refresh()

            MusicAction.Refresh -> refreshWithMediaScan()

            is MusicAction.PlaySelected -> {
                if (action.fromFavorites) {
                    val selectedIds = action.items.map { it.id }.toSet()
                    val favorites = favoriteAudios.value
                    val start = favorites.firstOrNull { it.uriString in selectedIds }
                        ?: favorites.firstOrNull()
                    if (start != null) {
                        playAudios(
                            favorites.map { it.uriString.toUri() },
                            start.uriString.toUri(),
                            MusicPlaybackSource.FAVORITES,
                        )
                    }
                } else {
                    val uris = action.items.toAudioUris()
                    uris.firstOrNull()?.let { first ->
                        playAudios(uris, first, MusicPlaybackSource.LIBRARY)
                    }
                }
            }

            is MusicAction.AddToFavorites -> addToFavorites(action.items)

            is MusicAction.ToggleFavoritePendingRemoval -> toggleFavoritePendingRemoval(action.path)

            is MusicAction.SetFavoritePendingRemoval ->
                setFavoritePendingRemoval(action.paths, action.pending)

            MusicAction.CommitFavoriteRemovals -> commitFavoriteRemovals()

            is MusicAction.UndoFavoriteRemoval -> undoFavoriteRemoval(action.messageId)

            MusicAction.DismissFavoriteRemovalMessage -> {
                favoriteRemovalMessageInternal.value = null
            }

            is MusicAction.UpdateFavoritePreferences -> updateFavoritePreferences(action.preferences)

            is MusicAction.MoveTab -> moveTab(action.fromIndex, action.toIndex)

            is MusicAction.ShareSelected -> {
                val uris = action.items.toAudioUris()
                if (uris.isEmpty()) return
                viewModelScope.launch { mediaOperationsService.shareMedia(uris) }
            }

            is MusicAction.CopySelected -> transferSelected(
                action.items,
                mode = TransferMode.COPY,
            )

            is MusicAction.MoveSelected -> transferSelected(
                action.items,
                mode = TransferMode.MOVE,
            )

            is MusicAction.RenameSelected -> renameAudio(
                uri = action.uri,
                to = action.to,
            )

            is MusicAction.RenameFolder -> renameFolder(
                oldPath = action.oldPath,
                to = action.to,
            )

            is MusicAction.DeleteSelected -> deleteSelected(items = action.items)

            is MusicAction.SetSelectedWatched -> setSelectedWatched(
                items = action.items,
                watched = action.watched,
            )

            is MusicAction.ShowAddToPlaylist -> {
                pendingSelection = action.items
                addToPlaylistState.value = AddToPlaylistState(
                    isVisible = true,
                    hasVideos = action.items.isNotEmpty(),
                )
            }

            is MusicAction.DismissAddToPlaylist -> {
                pendingSelection = emptySet()
                addToPlaylistState.value = AddToPlaylistState()
            }

            is MusicAction.AddSelectionToPlaylist -> addSelectionToPlaylist(
                playlistId = action.playlistId,
            )

            is MusicAction.CreatePlaylistWithSelection ->
                createPlaylistWithSelection(name = action.name)

            MusicAction.CancelTransfer -> {
                transferJob?.cancel()
                transferJob = null
                transferFlowState.value = TransferFlowState.Idle
            }
        }
    }

    private fun refresh(force: Boolean = false) {
        if (!context.hasAllFilesAccess()) {
            audiosInternal.value = Result.success(emptyList())
            return
        }
        // force 绕过节流，确保第三方改名/删除后能扫到并清理已不存在的文件；非 force 走节流避免频繁扫描
        audioMediaService.requestRefresh(folderPath = folderPath.value, force = force)
        viewModelScope.launch {
            audiosInternal.value = Result.success(
                audioMediaService.fetchAudios(folderPath = folderPath.value),
            )
        }
    }

    /** 页面从后台恢复时强制刷新当前文件夹，清掉第三方改名/删除后已不存在的文件。 */
    fun refreshOnResume() {
        if (context.hasAllFilesAccess()) refresh(force = true)
    }

    // 下拉刷新：做一次整卷系统扫描，视频和音频的 MediaStore 记录都会一起更新
    private fun refreshWithMediaScan() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            mediaSynchronizer.refresh()
            audioMediaService.requestRefresh(
                folderPath = folderPath.value,
                force = true,
            )
            refresh()
            refreshing.value = false
        }
    }

    private fun updatePreferences(preferences: ApplicationPreferences) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(
                    musicViewMode = preferences.mediaViewMode,
                    musicLayoutMode = preferences.mediaLayoutMode,
                    musicSortBy = preferences.sortBy,
                    musicSortOrder = preferences.sortOrder,
                )
            }
        }
    }

    private fun updateFavoritePreferences(preferences: ApplicationPreferences) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(
                    musicFavoriteLayoutMode = preferences.mediaLayoutMode,
                    musicFavoriteSortBy = preferences.sortBy.sanitizedForFavorites(),
                    musicFavoriteSortOrder = preferences.sortOrder,
                )
            }
        }
    }

    private fun moveTab(fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                val order = MusicLibraryTab.sanitize(preferences.musicLibraryTabOrder).toMutableList()
                if (fromIndex !in order.indices || toIndex !in order.indices) {
                    return@updateApplicationPreferences preferences
                }
                order.add(toIndex, order.removeAt(fromIndex))
                preferences.copy(musicLibraryTabOrder = order)
            }
        }
    }

    private fun addToFavorites(items: Set<SelectionItem>) {
        val paths = items.filterIsInstance<SelectionItem.Video>().map { it.path }
        viewModelScope.launch { preferencesRepository.addMusicFavorites(paths) }
    }

    private fun toggleFavoritePendingRemoval(path: String) {
        if (path in pendingFavoriteRemovals.value) {
            restoreFavoriteRemovals(setOf(path))
        } else {
            requestFavoriteRemovals(listOf(path))
        }
    }

    private fun setFavoritePendingRemoval(paths: Collection<String>, pending: Boolean) {
        val pathSet = paths.filter { it.isNotBlank() }.toSet()
        if (pathSet.isEmpty()) return
        if (pending) {
            requestFavoriteRemovals(pathSet)
        } else {
            restoreFavoriteRemovals(pathSet)
        }
    }

    private fun requestFavoriteRemovals(paths: Collection<String>) {
        val pathSet = paths.toSet()
        pendingFavoriteRemovals.update { it + pathSet }
        val message = FavoriteRemovalMessage(
            id = ++favoriteRemovalMessageId,
            paths = pathSet,
            expiresAtMillis = System.currentTimeMillis() + FAVORITE_REMOVAL_UNDO_TIMEOUT_MS,
        )
        favoriteRemovalBatches[message.id] = pathSet
        favoriteRemovalMessageInternal.value = message
        pathSet.forEach { path ->
            favoriteRemovalJobs.remove(path)?.cancel()
            favoriteRemovalJobs[path] = viewModelScope.launch {
                delay(FAVORITE_REMOVAL_UNDO_TIMEOUT_MS)
                favoriteRemovalJobs.remove(path)
                preferencesRepository.removeMusicFavorites(listOf(path))
                pendingFavoriteRemovals.update { it - path }
                favoriteRemovalMessageInternal.update { current ->
                    if (current?.id != message.id) {
                        current
                    } else {
                        val remainingPaths = current.paths - path
                        if (remainingPaths.isEmpty()) {
                            null
                        } else {
                            current.copy(paths = remainingPaths)
                        }
                    }
                }
            }
        }
    }

    private fun restoreFavoriteRemovals(paths: Set<String>, messageId: Long? = null) {
        paths.forEach { path ->
            favoriteRemovalJobs.remove(path)?.cancel()
        }
        pendingFavoriteRemovals.update { it - paths }
        if (messageId != null) favoriteRemovalBatches.remove(messageId)
        favoriteRemovalMessageInternal.update { current ->
            if (current == null || messageId != null && current.id != messageId) {
                current
            } else {
                val remainingPaths = current.paths - paths
                if (remainingPaths.isEmpty()) null else current.copy(paths = remainingPaths)
            }
        }
    }

    private fun undoFavoriteRemoval(messageId: Long) {
        val paths = favoriteRemovalBatches[messageId] ?: return
        restoreFavoriteRemovals(paths, messageId)
    }

    private fun commitFavoriteRemovals() {
        val paths = pendingFavoriteRemovals.value
        if (paths.isEmpty()) {
            favoriteRemovalMessageInternal.value = null
            return
        }
        favoriteRemovalJobs.values.forEach(Job::cancel)
        favoriteRemovalJobs.clear()
        pendingFavoriteRemovals.value = emptySet()
        favoriteRemovalMessageInternal.value = null
        viewModelScope.launch { preferencesRepository.removeMusicFavorites(paths) }
    }

    private fun playAudios(
        playlist: List<Uri>,
        startUri: Uri,
        source: MusicPlaybackSource,
    ) {
        viewModelScope.launch { preferencesRepository.setLastMusicPlaybackSource(source) }
        output.playAudios(playlist, startUri)
    }

    private fun transferSelected(items: Set<SelectionItem>, mode: TransferMode) {
        val resolvedAudios = items.toAudioFiles()
        val sourcePathsByUri = resolvedAudios.associate { it.uriString to it.path }
        val uris = resolvedAudios.map { it.uriString.toUri() }
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val targetFolder = systemService.pickFolder() ?: return@launch
            transferJob?.cancel()
            transferFlowState.value = TransferFlowState.Processing(
                mode = mode,
                progress = TransferProgress(totalFiles = uris.size),
            )
            transferJob = viewModelScope.launch {
                mediaOperationsService.transferMedia(
                    uris,
                    targetFolder,
                    mode,
                )
                    .catch { transferFlowState.value = TransferFlowState.Idle }
                    .collect { event ->
                        when (event) {
                            is TransferEvent.Progress -> {
                                transferFlowState.value = TransferFlowState.Processing(
                                    mode = mode,
                                    progress = event.progress,
                                )
                            }

                            is TransferEvent.Completed -> {
                                // 移动后 uri/路径变了，把播放进度和历史记录迁到新位置
                                event.movedFiles.forEach { moved ->
                                    sourcePathsByUri[moved.sourceUri.toString()]
                                        ?.let { oldPath ->
                                            preferencesRepository.moveMusicFavorite(
                                                oldPath = oldPath,
                                                newPath = moved.destinationPath,
                                            )
                                        }
                                    val newUri = audioMediaService
                                        .fetchAudios(folderPath = File(moved.destinationPath).parent)
                                        .firstOrNull { it.path == moved.destinationPath }
                                        ?.uriString
                                        ?: Uri.fromFile(File(moved.destinationPath)).toString()
                                    mediaRepository.movePlaybackState(
                                        fromUri = moved.sourceUri.toString(),
                                        toUri = newUri,
                                    )
                                }
                                transferFlowState.value = TransferFlowState.Idle
                                transferJob = null
                                audioMediaService.requestRefresh(
                                    folderPath = folderPath.value,
                                    force = true,
                                )
                                refresh()
                            }
                        }
                    }
            }
        }
    }

    private fun renameAudio(uri: Uri, to: String) {
        viewModelScope.launch {
            val oldPath = allAudiosInternal.value.firstOrNull {
                it.uriString == uri.toString()
            }?.path ?: uri.path?.takeIf { uri.scheme == "file" }
            val renamed = mediaOperationsService.renameMedia(
                uri = uri,
                to = to,
            )
            if (renamed && oldPath != null) {
                // 服务层会补回后缀，这里用同样的最终文件名算新路径
                val newName = to.withPreservedExtension(File(oldPath).name)
                val newPath = File(File(oldPath).parentFile, newName).path
                preferencesRepository.moveMusicFavorite(oldPath = oldPath, newPath = newPath)
                // MediaStore 条目重命名后 uri 不变；file:// 的路径会变，进度和历史要跟过去
                if (uri.scheme == "file") {
                    val newUri = audioMediaService
                        .fetchAudios(folderPath = File(newPath).parent)
                        .firstOrNull { it.path == newPath }
                        ?.uriString
                        ?: Uri.fromFile(File(newPath)).toString()
                    mediaRepository.movePlaybackState(
                        fromUri = uri.toString(),
                        toUri = newUri,
                    )
                }
            }
            audioMediaService.requestRefresh(
                folderPath = folderPath.value,
                force = true,
            )
            refresh()
        }
    }

    /** 重命名文件夹：磁盘 renameTo 后做一次整卷扫描 + 强制重扫当前目录，子文件索引切到新路径。 */
    private fun renameFolder(oldPath: String, to: String) {
        viewModelScope.launch {
            val renamed = mediaOperationsService.renameMedia(
                uri = Uri.fromFile(File(oldPath)),
                to = to,
            )
            if (renamed) {
                val newPath = File(File(oldPath).parentFile, to).path
                val prefix = oldPath.trimEnd('/') + PATH_SEPARATOR
                preferencesRepository.applicationPreferences.value.musicFavorites.keys
                    .filter { it == oldPath || it.startsWith(prefix) }
                    .forEach { favoritePath ->
                        val migratedPath = newPath + favoritePath.removePrefix(oldPath)
                        preferencesRepository.moveMusicFavorite(favoritePath, migratedPath)
                    }
                refreshWithMediaScan()
            }
        }
    }

    private fun deleteSelected(items: Set<SelectionItem>) {
        val uris = items.toAudioUris()
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val deleted = mediaOperationsService.deleteMedia(
                uris = uris,
                permanently = true,
            )
            if (deleted) {
                val deletedIds = uris.map { it.toString() }
                MusicPlaybackSession.notifyDeleted(deletedIds)
                // 文件删除成功后同步清掉它的播放历史，避免历史里残留无法播放的条目
                mediaRepository.removePlaybackHistory(uris = deletedIds)
                val deletedIdSet = deletedIds.toSet()
                playbackHistory.update { history ->
                    history.filterNot { it.uriString in deletedIdSet }
                }
            }
            refresh()
        }
    }

    private fun addSelectionToPlaylist(playlistId: Long) {
        val uris = pendingSelection.toAudioUris().map { it.toString() }
        if (uris.isEmpty()) return
        addToPlaylistState.value = addToPlaylistState.value.copy(isSaving = true)
        viewModelScope.launch {
            runCatching {
                playlistRepository.addVideos(
                    playlistId,
                    uris,
                )
            }
            pendingSelection = emptySet()
            addToPlaylistState.value = AddToPlaylistState()
        }
    }

    private fun createPlaylistWithSelection(name: String) {
        val uris = pendingSelection.toAudioUris().map { it.toString() }
        if (uris.isEmpty()) return
        addToPlaylistState.value = addToPlaylistState.value.copy(isSaving = true)
        viewModelScope.launch {
            runCatching {
                playlistRepository.create(
                    name = name,
                    videoUris = uris,
                )
            }
            pendingSelection = emptySet()
            addToPlaylistState.value = AddToPlaylistState()
        }
    }

    private fun setSelectedWatched(items: Set<SelectionItem>, watched: Boolean) {
        val uris = items.toAudioUris().map { it.toString() }
        if (uris.isEmpty()) return
        viewModelScope.launch {
            mediaRepository.setMediumWatched(uris = uris, watched = watched)
        }
    }

    private fun findRecentlyPlayedAudio(history: List<Video>): Video? = history
        .filter { it.lastPlayedAt != null && it.isLikelyAudio() }
        .sortedByDescending { it.lastPlayedAt?.time ?: 0L }
        .firstOrNull(::audioExists)

    private fun Video.isLikelyAudio(): Boolean {
        if (isAudio) return true
        val uri = runCatching { uriString.toUri() }.getOrNull() ?: return false
        if (uri.authority == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.authority &&
            uri.pathSegments.contains("audio")
        ) {
            return true
        }
        val path = context.getPath(uri) ?: this.path
        val extension = path.substringBefore('?')
            .substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
        return MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(extension)
            ?.startsWith("audio/") == true
    }

    private fun resumeOrPlayAll(fromFavorites: Boolean) {
        viewModelScope.launch {
            val history = runCatching { mediaRepository.observePlaybackHistory().first() }
                .getOrDefault(playbackHistory.value)
            val recentAudio = withContext(Dispatchers.IO) { findRecentlyPlayedAudio(history) }
            if (recentAudio != null) {
                playRecentAudio(recentAudio)
                return@launch
            }
            if (fromFavorites) {
                val playlist = favoriteAudios.value.map { it.uriString.toUri() }
                playlist.firstOrNull()?.let { first ->
                    playAudios(playlist, first, MusicPlaybackSource.FAVORITES)
                }
            } else {
                val playlist = allAudiosUnderCurrentPath()
                    .sortedWith(state.value.preferences.musicSort().audioComparator())
                    .map { it.uriString.toUri() }
                playlist.firstOrNull()?.let { first ->
                    playAudios(playlist, first, MusicPlaybackSource.LIBRARY)
                }
            }
        }
    }

    private fun audioExists(audio: Video): Boolean = runCatching {
        if (audio.path.isNotBlank()) {
            when (audio.path.toUri().scheme?.lowercase()) {
                null -> return File(audio.path).exists()
                ContentResolver.SCHEME_FILE -> return audio.path.toUri().path
                    ?.let { File(it).exists() } == true

                ContentResolver.SCHEME_CONTENT -> Unit
                else -> return true
            }
        }
        val uri = runCatching { audio.uriString.toUri() }.getOrNull() ?: return true
        context.getPath(uri)?.takeIf(String::isNotBlank)?.let { return File(it).exists() }
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            return uri.path?.let { File(it).exists() } == true
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return true
        val isMediaStoreAudio = uri.authority ==
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.authority
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(BaseColumns._ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } ?: !isMediaStoreAudio
        } catch (_: FileNotFoundException) {
            !isMediaStoreAudio
        }
    }.getOrDefault(true)

    private fun allAudiosUnderCurrentPath(): List<AudioFile> {
        val excludeFolders = preferencesRepository.applicationPreferences.value.excludeAudioFolders
        return audiosInternal.value?.getOrElse { emptyList() }.orEmpty()
            .filterNot { it.isInExcludedFolder(excludeFolders) }
    }

    private suspend fun playRecentAudio(recent: Video) {
        val source = preferencesRepository.applicationPreferences.value.lastMusicPlaybackSource
        if (source == MusicPlaybackSource.FAVORITES) {
            val favorites = favoriteAudios.value
            val start = favorites.firstOrNull {
                it.path == recent.path || it.uriString == recent.uriString
            }
            if (start != null) {
                playAudios(
                    favorites.map { it.uriString.toUri() },
                    start.uriString.toUri(),
                    MusicPlaybackSource.FAVORITES,
                )
                return
            }
            // 最近一首已不在喜欢列表时，仍按历史本身恢复，而不是改播喜欢列表第一首。
            playRecentAudioWithSiblings(recent)
            return
        }
        playRecentAudioWithSiblings(recent)
    }

    /** 「继续播放」从最近播放歌曲所在目录生成队列，只包含直接同级歌曲，不混入子目录。 */
    private suspend fun playRecentAudioWithSiblings(recent: Video) {
        val startUri = recent.uriString.toUri()
        val parentPath = File(recent.path).parent
        if (parentPath == null) {
            playAudios(listOf(startUri), startUri, MusicPlaybackSource.LIBRARY)
            return
        }

        val preferences = preferencesRepository.applicationPreferences.value
        val excludeFolders = preferences.excludeAudioFolders
        fun List<AudioFile>.visibleSiblings() = filter { audio ->
            audio.parentPath == parentPath && !audio.isInExcludedFolder(excludeFolders)
        }

        var siblings = allAudiosUnderCurrentPath().visibleSiblings()
        if (siblings.none { it.path == recent.path || it.uriString == recent.uriString }) {
            siblings = runCatching { audioMediaService.fetchAudios(parentPath) }
                .getOrDefault(emptyList())
                .visibleSiblings()
        }

        val sortedSiblings = siblings
            .distinctBy { it.path }
            .sortedWith(preferences.toMusicPreferences().musicSort().audioComparator())
        val matchedStart = sortedSiblings.firstOrNull {
            it.path == recent.path || it.uriString == recent.uriString
        }
        val start = matchedStart?.uriString?.toUri() ?: startUri
        val playlist = sortedSiblings.map { it.uriString.toUri() }.toMutableList()
        if (playlist.isEmpty()) {
            playlist += startUri
        } else if (start !in playlist) {
            // 媒体扫描暂时漏掉起始文件时仍保留它，避免 startUri 不在播放列表中。
            playlist.add(0, startUri)
        }
        playAudios(playlist, start, MusicPlaybackSource.LIBRARY)
    }

    private fun Set<SelectionItem>.toAudioUris(): List<Uri> = toAudioFiles().map {
        it.uriString.toUri()
    }

    private fun Set<SelectionItem>.toAudioFiles(): List<AudioFile> {
        val all = (allAudiosUnderCurrentPath() + allAudiosInternal.value)
            .distinctBy { it.uriString }
        return flatMap { item ->
            when (item) {
                is SelectionItem.Video -> all.filter {
                    it.uriString == item.id || it.path == item.path
                }

                is SelectionItem.Folder -> audiosUnder(
                    path = item.path,
                    audios = all,
                )
            }
        }.distinctBy { it.uriString }
    }

    private fun ApplicationPreferences.toMusicPreferences(): ApplicationPreferences = copy(
        mediaViewMode = musicViewMode,
        mediaLayoutMode = musicLayoutMode,
        sortBy = musicSortBy,
        sortOrder = musicSortOrder,
    )

    private fun ApplicationPreferences.toFavoritePreferences(): ApplicationPreferences = copy(
        mediaViewMode = MediaViewMode.VIDEOS,
        mediaLayoutMode = musicFavoriteLayoutMode,
        sortBy = musicFavoriteSortBy.sanitizedForFavorites(),
        sortOrder = musicFavoriteSortOrder,
        enableWatchedMarks = false,
    )

    private fun ApplicationPreferences.musicSort(): Sort = Sort(
        by = musicSortBy,
        order = musicSortOrder,
    )

    private fun Result<List<AudioFile>>?.toUiState(
        path: String?,
        preferences: ApplicationPreferences,
        refreshing: Boolean,
        playbackHistory: List<Video>,
    ): MusicUiState {
        val musicPreferences = preferences.toMusicPreferences()
        // 先剔除被排除目录下的音频，这样只含被排除内容的上层目录不会再出现在列表里
        val all = this?.getOrElse { emptyList() }.orEmpty()
            .filterNot { it.isInExcludedFolder(preferences.excludeAudioFolders) }
        val sort = musicPreferences.musicSort()
        val tree = buildTree(
            root = path,
            audios = all,
            sort = sort,
        )
        val folders: List<Folder>
        val audios: List<AudioFile>
        when (musicPreferences.mediaViewMode) {
            MediaViewMode.FOLDER_TREE -> {
                folders = tree.folders
                audios = tree.directAudios
            }

            MediaViewMode.FOLDERS -> {
                folders = if (path == null) {
                    flatFolders(
                        audios = all,
                        sort = sort,
                    )
                } else {
                    emptyList()
                }
                audios = if (path == null) emptyList() else tree.directAudios
            }

            MediaViewMode.VIDEOS -> {
                folders = emptyList()
                audios = (
                    if (path == null) {
                        all
                    } else {
                        audiosUnder(
                            path = path,
                            audios = all,
                        )
                    }
                    )
                    .sortedWith(sort.audioComparator())
            }
        }
        // 只标记当前目录里可见的音频，与视频库「每个文件夹中上次播放的媒体」一致
        val visibleAudioPaths = all.mapTo(destination = HashSet()) { audio -> audio.path }
        val recentlyPlayedAudio = playbackHistory
            .filter { history -> history.isAudio && history.lastPlayedAt != null }
            .filter { history -> history.path in visibleAudioPaths }
            .maxByOrNull { history -> history.lastPlayedAt!!.time }
        return MusicUiState(
            folderPath = path,
            folderName = path?.let { File(it).prettyName },
            folders = folders,
            audios = audios,
            preferences = musicPreferences,
            isLoading = this == null,
            hasAllFilesAccess = context.hasAllFilesAccess(),
            refreshing = refreshing,
            recentlyPlayedAudio = recentlyPlayedAudio,
        )
    }

    /** 树形展示：当前目录下的曲目 + 一层子目录（顶层只有多存储卷时才显示卷目录）。 */
    private fun buildTree(root: String?, audios: List<AudioFile>, sort: Sort): MusicTree {
        if (root == null) {
            val volumes = audios.mapNotNull { volumeRootOf(it.path) }.distinct()
            if (volumes.isEmpty()) {
                return MusicTree(
                    folders = emptyList(),
                    directAudios = emptyList(),
                )
            }
            if (volumes.size > 1) {
                val folders = volumes
                    .map { volume ->
                        summarize(
                            path = volume,
                            audios = audiosUnder(
                                path = volume,
                                audios = audios,
                            ),
                        )
                    }
                    .sortedWith(sort.folderComparator())
                return MusicTree(
                    folders = folders,
                    directAudios = emptyList(),
                )
            }
        }

        val rootPath = root ?: audios.mapNotNull { volumeRootOf(it.path) }.distinct().firstOrNull()
            ?: return MusicTree(
                folders = emptyList(),
                directAudios = emptyList(),
            )
        val prefix = rootPath.trimEnd('/') + PATH_SEPARATOR
        val directAudios = ArrayList<AudioFile>()
        val audiosByFolder = LinkedHashMap<String, MutableList<AudioFile>>()
        for (audio in audiosUnder(
            path = rootPath,
            audios = audios,
        )) {
            if (audio.parentPath == rootPath) {
                directAudios.add(element = audio)
                continue
            }
            val relative = audio.path.removePrefix(prefix = prefix)
            if (relative == audio.path) continue
            val childPath = prefix + relative.substringBefore(PATH_SEPARATOR)
            audiosByFolder.getOrPut(key = childPath) { ArrayList() }.add(element = audio)
        }
        val folders = audiosByFolder.asSequence()
            .map { (path, folderAudios) ->
                summarize(
                    path = path,
                    audios = folderAudios,
                )
            }
            .sortedWith(sort.folderComparator())
            .toList()
        return MusicTree(
            folders = folders,
            directAudios = directAudios.sortedWith(sort.audioComparator()),
        )
    }

    /** 「文件夹」模式顶层：所有含曲目的目录平铺展示。 */
    private fun flatFolders(audios: List<AudioFile>, sort: Sort): List<Folder> =
        audios.groupBy { it.parentPath }
            .map { (path, folderAudios) ->
                summarize(
                    path = path,
                    audios = folderAudios,
                )
            }
            .sortedWith(sort.folderComparator())

    private fun audiosUnder(path: String, audios: List<AudioFile>): List<AudioFile> {
        val prefix = path.trimEnd('/') + PATH_SEPARATOR
        return audios.filter { it.path.startsWith(prefix = prefix) }
    }

    private fun AudioFile.isInExcludedFolder(excludeFolders: List<String>): Boolean =
        excludeFolders.any { folder ->
            parentPath == folder ||
                parentPath.startsWith(prefix = folder.trimEnd('/') + PATH_SEPARATOR)
        }

    private fun summarize(path: String, audios: List<AudioFile>): Folder {
        val prefix = path.trimEnd('/') + PATH_SEPARATOR
        var dateModified = 0L
        var totalSize = 0L
        var totalDuration = 0L
        var directCount = 0
        val childFolders = HashSet<String>()
        audios.forEach { audio ->
            if (audio.dateModified > dateModified) dateModified = audio.dateModified
            totalSize += audio.size
            totalDuration += audio.duration
            if (audio.parentPath == path) {
                directCount++
            } else {
                childFolders.add(
                    audio.path.removePrefix(prefix = prefix).substringBefore(PATH_SEPARATOR),
                )
            }
        }
        val file = File(path)
        return Folder(
            name = file.prettyName,
            path = path,
            parentPath = file.parent,
            dateModified = dateModified,
            totalSize = totalSize,
            totalDuration = totalDuration,
            videosCount = directCount,
            foldersCount = childFolders.size,
        )
    }

    private fun volumeRootOf(path: String): String? {
        val parts = path.split('/').filter { it.isNotEmpty() }
        return when {
            parts.size >= 3 && parts[0] == "storage" && parts[1] == "emulated" ->
                "/storage/emulated/${parts[2]}"

            parts.size >= 2 && parts[0] == "storage" -> "/storage/${parts[1]}"

            else -> null
        }
    }

    private companion object {
        const val PATH_SEPARATOR = "/"
        const val FAVORITE_REMOVAL_UNDO_TIMEOUT_MS = 5_000L
    }
}

private fun Sort.By.sanitizedForFavorites(): Sort.By =
    if (this == Sort.By.PATH) Sort.By.SHELF_ADDED else this

data class FavoriteRemovalMessage(
    val id: Long,
    val paths: Set<String>,
    val expiresAtMillis: Long,
)

private data class MusicTree(val folders: List<Folder>, val directAudios: List<AudioFile>)

sealed interface MusicAction {
    data class OnFolderClick(val folderPath: String) : MusicAction
    data object OnNavigateUpClick : MusicAction
    data class OnAudioClick(val audio: AudioFile) : MusicAction
    data class OnFavoriteAudioClick(val audio: AudioFile) : MusicAction
    data object OnPlayAllClick : MusicAction
    data object OnPlayAllFavoritesClick : MusicAction
    data class UpdatePreferences(val preferences: ApplicationPreferences) : MusicAction
    data class UpdateFavoritePreferences(val preferences: ApplicationPreferences) : MusicAction
    data class MoveTab(val fromIndex: Int, val toIndex: Int) : MusicAction
    data class AddToFavorites(val items: Set<SelectionItem>) : MusicAction
    data class ToggleFavoritePendingRemoval(val path: String) : MusicAction
    data class SetFavoritePendingRemoval(
        val paths: Collection<String>,
        val pending: Boolean = true,
    ) : MusicAction
    data object CommitFavoriteRemovals : MusicAction
    data class UndoFavoriteRemoval(val messageId: Long) : MusicAction
    data object DismissFavoriteRemovalMessage : MusicAction
    data object OnPermissionAccepted : MusicAction
    data class OnSearchClick(val favoriteOnly: Boolean = false) : MusicAction
    data object OnSettingsClick : MusicAction
    data class PlaySelected(
        val items: Set<SelectionItem>,
        val fromFavorites: Boolean = false,
    ) : MusicAction
    data class ShareSelected(val items: Set<SelectionItem>) : MusicAction
    data class CopySelected(val items: Set<SelectionItem>) : MusicAction
    data class MoveSelected(val items: Set<SelectionItem>) : MusicAction
    data class RenameSelected(val uri: Uri, val to: String) : MusicAction
    data class RenameFolder(val oldPath: String, val to: String) : MusicAction
    data class DeleteSelected(val items: Set<SelectionItem>) : MusicAction
    data class SetSelectedWatched(val items: Set<SelectionItem>, val watched: Boolean) : MusicAction
    data class ShowAddToPlaylist(val items: Set<SelectionItem>) : MusicAction
    data object DismissAddToPlaylist : MusicAction
    data class AddSelectionToPlaylist(val playlistId: Long) : MusicAction
    data class CreatePlaylistWithSelection(val name: String) : MusicAction
    data object CancelTransfer : MusicAction
    data object Refresh : MusicAction
}
