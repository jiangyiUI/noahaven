package dev.anilbeesetti.nextplayer.feature.books.search

import androidx.compose.runtime.Stable
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.common.extensions.prettyName
import dev.anilbeesetti.nextplayer.core.common.service.system.SystemService
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.data.repository.SearchHistoryRepository
import dev.anilbeesetti.nextplayer.core.domain.SearchMatcher
import android.net.Uri
import dev.anilbeesetti.nextplayer.core.media.index.BookFileIndex
import dev.anilbeesetti.nextplayer.core.media.services.MediaOperationsService
import dev.anilbeesetti.nextplayer.core.media.services.TransferEvent
import dev.anilbeesetti.nextplayer.core.media.services.TransferMode
import dev.anilbeesetti.nextplayer.core.media.services.TransferProgress
import dev.anilbeesetti.nextplayer.core.media.services.withPreservedExtension
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.BookFile
import dev.anilbeesetti.nextplayer.core.model.Folder
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import dev.anilbeesetti.nextplayer.feature.books.data.BookShelfEntry
import dev.anilbeesetti.nextplayer.feature.books.data.BookShelfGroup
import dev.anilbeesetti.nextplayer.feature.books.data.BookShelfRepository
import dev.anilbeesetti.nextplayer.feature.books.data.ChapterOverrideStore
import dev.anilbeesetti.nextplayer.feature.books.shelf.toBookPreferences
import dev.anilbeesetti.nextplayer.feature.books.shelf.toShelfPreferences
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.TransferFlowState
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel
import org.koin.core.annotation.Named

/** 搜索页一次性事件：加入书架的结果反馈。 */
sealed interface BookSearchEvent {
    /** 成功加入书架的本数。 */
    data class Added(val count: Int) : BookSearchEvent
    /** 已在书架而被跳过的书：path -> 所在分组 id。一次携带全部，UI 合并成一个对话框展示。 */
    data class AlreadyInShelf(val pathToGroup: Map<String, Long>) : BookSearchEvent
}

/** 书籍搜索页：与漫画搜索共用搜索历史、常用文件夹和搜索算法。 */
@KoinViewModel
class BookSearchViewModel(
    private val bookFileIndex: BookFileIndex,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val preferencesRepository: PreferencesRepository,
    private val mediaOperationsService: MediaOperationsService,
    private val systemService: SystemService,
    @Named(DiQualifiers.DEFAULT_DISPATCHER) private val defaultDispatcher: CoroutineDispatcher,
    @InjectedParam internal var output: Output,
    @InjectedParam private val shelfOnly: Boolean = false,
    @InjectedParam private val shelfRepository: BookShelfRepository? = null,
    private val chapterOverrideStore: ChapterOverrideStore,
) : MviViewModel<BookSearchUiState, BookSearchUiEvent>() {

    data class Output(
        val navigateUp: () -> Unit,
        val openFolder: (String) -> Unit,
        val defaultGroupName: String = "",
    )

    private val stateInternal = MutableStateFlow(value = BookSearchUiState(shelfOnly = shelfOnly))
    override val state: StateFlow<BookSearchUiState> = stateInternal.asStateFlow()

    private val eventsInternal = MutableSharedFlow<BookSearchEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BookSearchEvent> = eventsInternal

    /** 复制/移动进度，与书架/漫画库共用同一套 TransferFlowState。 */
    private val transferFlowState = MutableStateFlow<TransferFlowState>(TransferFlowState.Idle)
    private var transferJob: Job? = null

    private val searchQuery = MutableStateFlow(value = "")

    init {
        collectSearchHistory()
        collectPopularFolders()
        collectPreferences()
        collectSearchResults()
        collectShelfGroups()
        if (shelfOnly) collectShelfEntries()
        collectTransferFlow()
    }

    private fun collectTransferFlow() {
        viewModelScope.launch {
            transferFlowState.collect { flow ->
                stateInternal.update { it.copy(transferFlow = flow) }
            }
        }
    }

    private fun collectShelfGroups() {
        val repo = shelfRepository ?: return
        viewModelScope.launch {
            repo.groups.collect { groups ->
                stateInternal.update { it.copy(shelfGroups = groups) }
            }
        }
    }

    /** 书架内搜索：收集全部条目（path → groupId），用于在结果行展示所属分组。 */
    private fun collectShelfEntries() {
        val repo = shelfRepository ?: return
        viewModelScope.launch {
            repo.observeItems(groupId = null).collect { entries ->
                stateInternal.update { it.copy(shelfEntries = entries) }
            }
        }
    }

    private fun collectSearchHistory() {
        viewModelScope.launch {
            searchHistoryRepository.searchHistory.collect { history ->
                stateInternal.update { it.copy(searchHistory = history) }
            }
        }
    }

    private fun collectPopularFolders() {
        // 书架模式不显示常用文件夹
        if (shelfOnly) return
        viewModelScope.launch(defaultDispatcher) {
            combine(
                bookFileIndex.entries,
                preferencesRepository.applicationPreferences,
            ) { entries, preferences ->
                entries.orEmpty().filterBooks(preferences = preferences)
                    .groupBy { it.parentPath }
                    .map { (path, books) -> summarize(path = path, books = books) }
                    .sortedByDescending { it.videosCount }
                    .take(n = POPULAR_FOLDERS_LIMIT)
            }.collect { folders ->
                stateInternal.update { it.copy(popularFolders = folders) }
            }
        }
    }

    private fun collectPreferences() {
        viewModelScope.launch {
            preferencesRepository.applicationPreferences.collect { prefs ->
                val mapped = if (shelfOnly) {
                    prefs.toShelfPreferences()
                } else {
                    prefs.toBookPreferences()
                }.copy(
                    showDurationField = false,
                    showFolderDurationField = false,
                )
                stateInternal.update {
                    it.copy(preferences = mapped.copy(showPathField = false))
                }
            }
        }
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private fun collectSearchResults() {
        viewModelScope.launch {
            val shelfPathsFlow = if (shelfOnly && shelfRepository != null) {
                shelfRepository.observeItems(groupId = null).map { entries ->
                    entries.map { it.path }.toSet()
                }
            } else {
                flowOf(emptySet())
            }
            searchQuery
                .debounce(timeoutMillis = SEARCH_DEBOUNCE_MS)
                .flatMapLatest { query ->
                    search(query = query, shelfPathsFlow = shelfPathsFlow)
                }
                .collect { results ->
                    stateInternal.update {
                        it.copy(searchResults = results, isSearching = false)
                    }
                }
        }
    }

    /** 文件夹按 name + path 打分，书籍按标题 + 作者 + 路径打分，按相关性降序。 */
    private fun search(query: String, shelfPathsFlow: Flow<Set<String>>): Flow<BookSearchResults> {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return flowOf(value = BookSearchResults())
        val booksFlow = combine(
            bookFileIndex.entries,
            preferencesRepository.applicationPreferences,
            shelfPathsFlow,
        ) { entries, preferences, shelfPaths ->
            val all = entries.orEmpty().filterBooks(preferences = preferences)
            if (shelfOnly && shelfPaths.isNotEmpty()) {
                all.filter { it.path in shelfPaths }
            } else {
                all
            }
        }
        return combine(booksFlow, shelfPathsFlow) { books, _ ->
            val matcher = SearchMatcher(query = normalizedQuery)
            val folders = if (shelfOnly) {
                // 书架搜索不显示文件夹结果
                emptyList<Folder>()
            } else {
                books.groupBy { it.parentPath }
                    .map { (path, folderBooks) -> summarize(path = path, books = folderBooks) }
                    .mapNotNull { folder ->
                        val score = matcher.calculateScore(folder.name, folder.path)
                        if (score > 0) folder to score else null
                    }
                    .sortedByDescending { it.second }
                    .map { it.first }
            }
            val matchingBooks = books.mapNotNull { book ->
                val score = maxOf(
                    matcher.calculateScore(book.title, book.path),
                    if (book.author.isBlank()) 0 else matcher.calculateScore(book.author, book.path),
                )
                if (score > 0) book to score else null
            }
                .sortedByDescending { it.second }
                .map { it.first }
            BookSearchResults(folders = folders, books = matchingBooks)
        }.flowOn(context = defaultDispatcher)
    }

    override fun onAction(action: BookSearchUiEvent) {
        when (action) {
            BookSearchUiEvent.NavigateUp -> output.navigateUp()
            is BookSearchUiEvent.OpenFolder -> output.openFolder(action.path)
            is BookSearchUiEvent.OnQueryChange -> onQueryChange(query = action.query)
            is BookSearchUiEvent.OnSearch -> onSearch(query = action.query)
            is BookSearchUiEvent.OnHistoryItemClick -> onHistoryItemClick(query = action.query)
            is BookSearchUiEvent.OnRemoveHistoryItem -> removeHistoryItem(query = action.query)
            BookSearchUiEvent.OnClearHistory -> clearHistory()
        }
    }

    private fun onQueryChange(query: String) {
        stateInternal.update {
            it.copy(query = query, isSearching = query.isNotBlank())
        }
        searchQuery.value = query
    }

    private fun onSearch(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch { searchHistoryRepository.addSearchQuery(query = query) }
    }

    private fun onHistoryItemClick(query: String) {
        stateInternal.update {
            it.copy(query = query, isSearching = true)
        }
        searchQuery.value = query
        onSearch(query = query)
    }

    private fun removeHistoryItem(query: String) {
        viewModelScope.launch { searchHistoryRepository.removeSearchQuery(query = query) }
    }

    private fun clearHistory() {
        viewModelScope.launch { searchHistoryRepository.clearHistory() }
    }

    /** 搜索结果加入书架：已有分组直接用，否则用输入的名字在顶级新建，都没给就进「未分组」。 */
    fun addToShelf(groupId: Long?, newGroupName: String, paths: List<String>) {
        val repo = shelfRepository ?: return
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val targetGroupId = when {
                groupId != null -> groupId
                newGroupName.isNotBlank() -> repo.createGroup(name = newGroupName, parentId = null)
                else -> repo.ensureDefaultGroup(output.defaultGroupName)
            }
            val result = repo.addPaths(groupId = targetGroupId, paths = paths)
            if (result.added > 0) {
                eventsInternal.emit(BookSearchEvent.Added(count = result.added))
            }
            if (result.alreadyExists.isNotEmpty()) {
                eventsInternal.emit(BookSearchEvent.AlreadyInShelf(pathToGroup = result.alreadyExists))
            }
        }
    }

    /** 书架内搜索：清除选中书籍的书架记录（只移除记录，不动磁盘文件）。 */
    fun removeBooksFromShelf(paths: List<String>) {
        val repo = shelfRepository ?: return
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val entryIds = state.value.shelfEntries.filter { it.path in paths }.map { it.id }
            repo.removeItems(entryIds)
        }
    }

    /** 书架内搜索：把选中书籍的书架记录移动到目标分组，新建分组时挂在顶级。 */
    fun moveBooksToGroup(paths: List<String>, groupId: Long?, newGroupName: String) {
        val repo = shelfRepository ?: return
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val targetGroupId = when {
                groupId != null -> groupId
                newGroupName.isNotBlank() -> repo.createGroup(name = newGroupName, parentId = null)
                else -> repo.ensureDefaultGroup(output.defaultGroupName)
            }
            val entryIds = state.value.shelfEntries.filter { it.path in paths }.map { it.id }
            repo.moveItems(ids = entryIds, targetGroupId = targetGroupId)
        }
    }

    /** 书架内搜索：重命名选中书籍的磁盘文件，同步书架记录路径、阅读进度与最近阅读。 */
    fun renameBook(path: String, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            val name = newName.withPreservedExtension(File(path).name)
            val renamed = mediaOperationsService.renameMedia(
                uri = Uri.fromFile(File(path)),
                to = name,
            )
            if (renamed) {
                val newPath = File(File(path).parentFile, name).path
                bookFileIndex.moveProgress(fromPath = path, toPath = newPath)
                bookFileIndex.movePassword(fromPath = path, toPath = newPath)
                chapterOverrideStore.move(oldPath = path, newPath = newPath)
                shelfRepository?.renamePath(oldPath = path, newPath = newPath)
                if (preferencesRepository.applicationPreferences.value.lastViewedBookPath == path) {
                    preferencesRepository.updateApplicationPreferences {
                        it.copy(lastViewedBookPath = newPath)
                    }
                }
            }
            bookFileIndex.requestRefresh(
                whitelistRoots = preferencesRepository.applicationPreferences.value.bookFolders,
                folderPath = null,
                force = true,
            )
        }
    }

    /** 删除选中书籍的磁盘文件；只删传入的书，不动目录本身。 */
    fun deleteMedia(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            mediaOperationsService.deleteMedia(
                uris = paths.map { Uri.fromFile(File(it)) },
                permanently = true,
            )
            paths.forEach { path ->
                bookFileIndex.deleteProgress(path)
                preferencesRepository.clearPdfReadingPosition(path)
                bookFileIndex.deletePassword(path)
            }
            refreshIndex()
        }
    }

    /** 分享选中书籍：按统一扩展名设置 MIME，混合类型用通配。 */
    fun shareMedia(paths: List<String>) {
        if (paths.isEmpty()) return
        val uris = paths.map { Uri.fromFile(File(it)) }
        val mimeType = when {
            paths.all { it.endsWith(".txt", ignoreCase = true) } -> TEXT_MIME_TYPE
            paths.all { it.endsWith(".epub", ignoreCase = true) } -> EPUB_MIME_TYPE
            paths.all { it.endsWith(".pdf", ignoreCase = true) } -> PDF_MIME_TYPE
            else -> "*/*"
        }
        viewModelScope.launch {
            mediaOperationsService.shareMedia(uris = uris, mimeType = mimeType)
        }
    }

    /** 复制/移动：先选目标目录，再收集转移进度，结束后刷新索引；移动时同步阅读进度与书架记录。 */
    fun transferMedia(paths: List<String>, mode: TransferMode) {
        if (paths.isEmpty()) return
        val uris = paths.map { Uri.fromFile(File(it)) }
        viewModelScope.launch {
            val targetFolder = systemService.pickFolder() ?: return@launch
            transferJob?.cancel()
            transferFlowState.value = TransferFlowState.Processing(
                mode = mode,
                progress = TransferProgress(totalFiles = uris.size),
            )
            transferJob = viewModelScope.launch {
                mediaOperationsService.transferMedia(
                    uris = uris,
                    folderUri = targetFolder,
                    mode = mode,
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
                                event.movedFiles.forEach { moved ->
                                    val fromPath = moved.sourceUri.path ?: return@forEach
                                    bookFileIndex.moveProgress(
                                        fromPath = fromPath,
                                        toPath = moved.destinationPath,
                                    )
                                    bookFileIndex.movePassword(
                                        fromPath = fromPath,
                                        toPath = moved.destinationPath,
                                    )
                                    chapterOverrideStore.move(
                                        oldPath = fromPath,
                                        newPath = moved.destinationPath,
                                    )
                                    shelfRepository?.renamePath(
                                        oldPath = fromPath,
                                        newPath = moved.destinationPath,
                                    )
                                    if (preferencesRepository.applicationPreferences.value.lastViewedBookPath == fromPath) {
                                        preferencesRepository.updateApplicationPreferences {
                                            it.copy(lastViewedBookPath = moved.destinationPath)
                                        }
                                    }
                                }
                                transferFlowState.value = TransferFlowState.Idle
                                transferJob = null
                                refreshIndex()
                            }
                        }
                    }
            }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
        transferJob = null
        transferFlowState.value = TransferFlowState.Idle
    }

    private fun refreshIndex() {
        bookFileIndex.requestRefresh(
            whitelistRoots = preferencesRepository.applicationPreferences.value.bookFolders,
            folderPath = null,
            force = true,
        )
    }

    private fun List<BookFile>.filterBooks(preferences: ApplicationPreferences): List<BookFile> {
        val roots = preferences.bookFolders.map(::normalizePath).toSet()
        return filter {
            normalizePath(it.whitelistRoot) in roots &&
                (preferences.ignoreNoMedia || !it.noMediaHidden)
        }
    }

    private fun summarize(path: String, books: List<BookFile>): Folder {
        val prefix = path.trimEnd('/') + PATH_SEPARATOR
        var dateModified = 0L
        var totalSize = 0L
        var directCount = 0
        val childFolders = HashSet<String>()
        books.forEach { book ->
            if (book.dateModified > dateModified) dateModified = book.dateModified
            totalSize += book.size
            if (book.parentPath == path) {
                directCount++
            } else {
                childFolders.add(book.path.removePrefix(prefix).substringBefore(PATH_SEPARATOR))
            }
        }
        return Folder(
            name = File(path).prettyName,
            path = path,
            parentPath = File(path).parent,
            dateModified = dateModified,
            totalSize = totalSize,
            videosCount = directCount,
            foldersCount = childFolders.size,
        )
    }

    private companion object {
        const val PATH_SEPARATOR = "/"
        const val SEARCH_DEBOUNCE_MS = 300L
        const val POPULAR_FOLDERS_LIMIT = 5
        const val TEXT_MIME_TYPE = "text/plain"
        const val EPUB_MIME_TYPE = "application/epub+zip"
        const val PDF_MIME_TYPE = "application/pdf"
    }
}

data class BookSearchResults(
    val folders: List<Folder> = emptyList(),
    val books: List<BookFile> = emptyList(),
) {
    val isEmpty: Boolean
        get() = folders.isEmpty() && books.isEmpty()
}

@Stable
data class BookSearchUiState(
    val query: String = "",
    val searchHistory: List<String> = emptyList(),
    val popularFolders: List<Folder> = emptyList(),
    val searchResults: BookSearchResults = BookSearchResults(),
    val isSearching: Boolean = false,
    val preferences: ApplicationPreferences = ApplicationPreferences(),
    /** 加入书架弹窗用的分组列表（含未分组），从书架仓库实时收集。 */
    val shelfGroups: List<BookShelfGroup> = emptyList(),
    /** 全部书架条目（path → groupId），仅 shelfOnly 时收集，用于展示所属分组。 */
    val shelfEntries: List<BookShelfEntry> = emptyList(),
    /** true = 书架专用搜索，不搜文件夹。 */
    val shelfOnly: Boolean = false,
    /** 复制/移动进度，浏览搜索底栏的复制/移动动作使用。 */
    val transferFlow: TransferFlowState = TransferFlowState.Idle,
)

sealed interface BookSearchUiEvent {
    data object NavigateUp : BookSearchUiEvent
    data class OpenFolder(val path: String) : BookSearchUiEvent
    data class OnQueryChange(val query: String) : BookSearchUiEvent
    data class OnSearch(val query: String) : BookSearchUiEvent
    data class OnHistoryItemClick(val query: String) : BookSearchUiEvent
    data class OnRemoveHistoryItem(val query: String) : BookSearchUiEvent
    data object OnClearHistory : BookSearchUiEvent
}

private fun normalizePath(path: String): String = path.trimEnd('/').ifEmpty { "/" }
