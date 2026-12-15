package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.index.BookFileIndex
import dev.anilbeesetti.nextplayer.core.model.BookFile
import dev.anilbeesetti.nextplayer.core.model.PdfBookmark
import dev.anilbeesetti.nextplayer.core.model.PdfReadingPosition
import dev.anilbeesetti.nextplayer.feature.books.data.BooksPreferences
import dev.anilbeesetti.nextplayer.feature.books.data.PdfReaderInteraction
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderSettings
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderTheme
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel
import org.koin.core.annotation.Named

internal data class PdfPageTarget(
    val id: Long,
    val pageIndex: Int,
    val pageTop: Float = 0f,
)

internal data class PdfReaderUiState(
    val loading: Boolean = true,
    val book: BookFile? = null,
    val pageCount: Int = 0,
    val pageAspects: List<Float> = emptyList(),
    val outline: List<PdfOutlineEntry> = emptyList(),
    val bookmarks: List<PdfBookmark> = emptyList(),
    val currentPage: Int = 0,
    val currentTop: Float = 0f,
    val initialPage: Int = 0,
    val initialTop: Float = 0f,
    val target: PdfPageTarget? = null,
    val settings: ReaderSettings = ReaderSettings(),
    val customThemes: List<ReaderTheme.Custom> = emptyList(),
    val pendingThemeImagePath: String? = null,
    val percent: Float = 0f,
    val finished: Boolean = false,
    val error: Boolean = false,
) {
    val chapterTitle: String
        get() = outline.currentChapterTitle(currentPage, currentTop)
    val chapterTargets: List<PdfOutlineEntry>
        get() = outline.distinctBy { it.pageIndex to (it.pageTop ?: 0f) }
    val hasPreviousChapter: Boolean
        get() = chapterTargets.any { it.isBefore(currentPage, currentTop) }
    val hasNextChapter: Boolean
        get() = chapterTargets.any { it.isAfter(currentPage, currentTop) }
    val isBookmarked: Boolean
        get() = bookmarks.any {
            it.pageIndex == currentPage && kotlin.math.abs(it.pageTop - currentTop) < 0.03f
        }
}

internal data class PdfReaderInput(
    val path: String,
    val password: String?,
)

internal data class PdfReaderOutput(
    val navigateUp: () -> Unit,
)

@KoinViewModel
internal class PdfReaderViewModel(
    private val context: Context,
    private val bookFileIndex: BookFileIndex,
    private val preferencesRepository: PreferencesRepository,
    private val booksPreferences: BooksPreferences,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
    @InjectedParam private val input: PdfReaderInput,
    @InjectedParam internal var output: PdfReaderOutput,
) : ViewModel() {

    private val path: String = input.path
    private val stateInternal = MutableStateFlow(PdfReaderUiState())
    val state: StateFlow<PdfReaderUiState> = stateInternal.asStateFlow()

    private var session: PdfReaderSession? = null
    private var saveJob: Job? = null
    private var targetId = 0L
    private var opened = false
    private val progressWrites = Channel<ProgressWrite>(Channel.CONFLATED)

    private data class ProgressWrite(
        val pageIndex: Int,
        val pageTop: Float,
        val percent: Float,
        val finished: Boolean,
    )

    init {
        applicationScope.launch {
            for (write in progressWrites) {
                persistPosition(write.pageIndex, write.pageTop)
                bookFileIndex.savePercentProgress(path, write.percent, write.finished)
            }
        }
        viewModelScope.launch {
            combine(
                booksPreferences.settings,
                booksPreferences.pdfInteraction,
            ) { settings, interaction ->
                settings.copy(
                    pageTurn = interaction.pageTurn,
                    oneHandMode = interaction.oneHandMode,
                )
            }.collect { settings ->
                stateInternal.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            booksPreferences.customThemes.collect { themes ->
                stateInternal.update { it.copy(customThemes = themes) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.applicationPreferences.collect { prefs ->
                stateInternal.update {
                    it.copy(bookmarks = prefs.bookPdfBookmarks[path].orEmpty())
                }
            }
        }
        open()
    }

    private fun open() {
        viewModelScope.launch {
            val book = bookFileIndex.find(path)
            val candidates = (listOf<String?>(null, input.password) +
                bookFileIndex.resolvePasswordCandidates(path)).distinct()
            var openedSession: PdfReaderSession? = null
            for (candidate in candidates) {
                try {
                    openedSession = withContext(Dispatchers.IO) {
                        PdfReaderSession.initialize(context)
                        PdfReaderSession.open(File(path), candidate)
                    }
                    break
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    // 尝试下一个已保存密码。
                }
            }
            if (openedSession == null) {
                stateInternal.update { it.copy(loading = false, error = true, book = book) }
                return@launch
            }
            session = openedSession
            val count = openedSession.info.pageCount.coerceAtLeast(1)
            val prefs = preferencesRepository.applicationPreferences.value
            val pendingPercent = prefs.bookPendingPercent[path]
            val savedPosition = prefs.bookPdfPositions[path]
            val initialPage = when {
                savedPosition != null -> savedPosition.pageIndex
                pendingPercent != null -> percentToPage(pendingPercent, count)
                (book?.lastOpenedAt ?: 0L) > 0L -> percentToPage(book?.percent ?: 0f, count)
                else -> 0
            }.coerceIn(0, count - 1)
            val shouldConsumePendingPercent = savedPosition == null && pendingPercent != null
            val initialTop = savedPosition?.takeIf { savedPosition.pageIndex == initialPage }?.pageTop ?: 0f
            val percent = pagePercent(initialPage, count)
            val initiallyFinished = book?.finished == true ||
                isFinishedPosition(initialPage, count, percent)
            stateInternal.update {
                it.copy(
                    loading = false,
                    book = book,
                    pageCount = count,
                    pageAspects = openedSession.info.pageAspects,
                    outline = openedSession.info.outline,
                    currentPage = initialPage,
                    currentTop = initialTop,
                    initialPage = initialPage,
                    initialTop = initialTop,
                    percent = percent,
                    finished = initiallyFinished,
                )
            }
            persistPosition(initialPage, initialTop)
            if (shouldConsumePendingPercent) {
                preferencesRepository.updateApplicationPreferences { current ->
                    current.copy(bookPendingPercent = current.bookPendingPercent - path)
                }
            }
            markOpened()
        }
    }

    private fun markOpened() {
        if (opened) return
        opened = true
        applicationScope.launch {
            delay(400)
            bookFileIndex.touch(path)
            preferencesRepository.updateApplicationPreferences { prefs ->
                prefs.copy(
                    lastViewedBookPath = path,
                    bookLastViewedAt = prefs.bookLastViewedAt +
                        (path to System.currentTimeMillis()),
                )
            }
        }
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) {
            val current = session ?: return@withContext null
            if (current !== session) null else current.renderPage(pageIndex, targetWidthPx)
        }

    fun onHorizontalPageChanged(pageIndex: Int) {
        val current = stateInternal.value
        val top = if (current.currentPage == pageIndex) current.currentTop else 0f
        onPositionChanged(pageIndex, top)
    }

    fun onPositionChanged(pageIndex: Int, pageTop: Float) {
        val current = stateInternal.value
        if (pageIndex !in 0 until current.pageCount) return
        val percent = pagePercent(pageIndex, current.pageCount)
        val finished = current.finished || isFinishedPosition(pageIndex, current.pageCount, percent)
        val positionUnchanged = current.currentPage == pageIndex &&
            kotlin.math.abs(current.currentTop - pageTop) < 0.01f
        if (positionUnchanged && current.finished == finished) return
        stateInternal.update {
            it.copy(
                currentPage = pageIndex,
                currentTop = pageTop,
                percent = percent,
                finished = finished,
            )
        }
        scheduleSave(pageIndex, pageTop, percent, finished)
    }

    fun seekToPage(pageIndex: Int, pageTop: Float = 0f) {
        val count = stateInternal.value.pageCount
        if (count <= 0) return
        val target = pageIndex.coerceIn(0, count - 1)
        val percent = pagePercent(target, count)
        targetId++
        stateInternal.update { latest ->
            latest.copy(
                target = PdfPageTarget(targetId, target, pageTop),
                currentPage = target,
                currentTop = pageTop,
                percent = percent,
                finished = latest.finished || isFinishedPosition(target, count, percent),
            )
        }
        saveNow()
    }

    private fun isFinishedPosition(pageIndex: Int, pageCount: Int, percent: Float): Boolean =
        pageIndex == pageCount - 1 ||
            percent >= preferencesRepository.applicationPreferences.value.bookWatchedThreshold / 100f

    private fun scheduleSave(pageIndex: Int, pageTop: Float, percent: Float, finished: Boolean) {
        saveJob?.cancel()
        saveJob = applicationScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            // onCleared 会关闭通道；已取消但越过 delay 的旧任务不能因 send 抛异常。
            progressWrites.trySend(ProgressWrite(pageIndex, pageTop, percent, finished))
        }
    }

    fun previousChapter() {
        val current = stateInternal.value
        val target = current.chapterTargets
            .filter { it.isBefore(current.currentPage, current.currentTop) }
            .maxWithOrNull(PDF_TARGET_ORDER) ?: return
        seekToPage(target.pageIndex, target.pageTop ?: 0f)
    }

    fun nextChapter() {
        val current = stateInternal.value
        val target = current.chapterTargets
            .filter { it.isAfter(current.currentPage, current.currentTop) }
            .minWithOrNull(PDF_TARGET_ORDER) ?: return
        seekToPage(target.pageIndex, target.pageTop ?: 0f)
    }

    fun toggleBookmark() {
        val current = stateInternal.value
        val existing = current.bookmarks.firstOrNull {
            it.pageIndex == current.currentPage &&
                kotlin.math.abs(it.pageTop - current.currentTop) < 0.03f
        }
        if (existing != null) {
            deleteBookmark(existing.id)
            return
        }
        val bookmark = PdfBookmark(
            id = System.currentTimeMillis(),
            pageIndex = current.currentPage,
            pageTop = current.currentTop,
            percent = current.percent,
            chapterTitle = current.chapterTitle,
            createdAt = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { prefs ->
                val list = prefs.bookPdfBookmarks[path].orEmpty()
                prefs.copy(
                    bookPdfBookmarks = prefs.bookPdfBookmarks +
                        (path to (list + bookmark).distinctBy { it.id }),
                )
            }
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { prefs ->
                val list = prefs.bookPdfBookmarks[path].orEmpty().filterNot { it.id == id }
                prefs.copy(bookPdfBookmarks = prefs.bookPdfBookmarks + (path to list))
            }
        }
    }

    fun openBookmark(bookmark: PdfBookmark) {
        seekToPage(bookmark.pageIndex, bookmark.pageTop)
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        booksPreferences.updateSettings(transform)
    }

    fun updateInteraction(transform: (PdfReaderInteraction) -> PdfReaderInteraction) {
        booksPreferences.updatePdfInteraction(transform)
    }

    fun saveTheme(theme: ReaderTheme.Custom) = booksPreferences.saveCustomTheme(theme)

    fun deleteTheme(key: String) = booksPreferences.deleteCustomTheme(key)

    fun pickThemeImage(uri: Uri) {
        viewModelScope.launch {
            stateInternal.update { it.copy(pendingThemeImagePath = booksPreferences.importBackgroundImage(uri)) }
        }
    }

    fun clearPendingThemeImage() {
        stateInternal.update { it.copy(pendingThemeImagePath = null) }
    }

    fun saveNow() {
        val current = stateInternal.value
        if (current.pageCount <= 0) return
        saveJob?.cancel()
        val page = current.currentPage
        val top = current.currentTop
        val percent = current.percent
        val finished = current.finished
        progressWrites.trySend(ProgressWrite(page, top, percent, finished))
    }

    private suspend fun persistPosition(page: Int, top: Float) {
        preferencesRepository.updateApplicationPreferences { prefs ->
            prefs.copy(
                bookPdfPositions = prefs.bookPdfPositions +
                    (path to PdfReadingPosition(page, top)),
            )
        }
    }

    fun navigateUp() {
        saveNow()
        output.navigateUp()
    }

    override fun onCleared() {
        saveNow()
        progressWrites.close()
        val closingSession = session
        session = null
        applicationScope.launch(Dispatchers.IO) { closingSession?.close() }
        super.onCleared()
    }

    private companion object {
        const val SAVE_DEBOUNCE_MS = 450L
    }
}

internal fun List<PdfOutlineEntry>.currentChapterTitle(page: Int, top: Float): String {
    val candidates = filter { entry ->
        entry.pageIndex < page ||
            (entry.pageIndex == page && (entry.pageTop == null || entry.pageTop <= top + 0.03f))
    }
    return candidates.maxWithOrNull(
        compareBy<PdfOutlineEntry> { it.pageIndex }
            .thenBy { it.pageTop ?: 0f }
            .thenBy { it.level },
    )?.title.orEmpty()
}

private val PDF_TARGET_ORDER = compareBy<PdfOutlineEntry> { it.pageIndex }
    .thenBy { it.pageTop ?: 0f }

private fun PdfOutlineEntry.isBefore(page: Int, top: Float): Boolean =
    pageIndex < page || (pageIndex == page && (pageTop ?: 0f) < top - 0.03f)

private fun PdfOutlineEntry.isAfter(page: Int, top: Float): Boolean =
    pageIndex > page || (pageIndex == page && (pageTop ?: 0f) > top + 0.03f)

internal fun pagePercent(pageIndex: Int, pageCount: Int): Float =
    if (pageCount <= 1) 1f else pageIndex.coerceIn(0, pageCount - 1).toFloat() / (pageCount - 1)

internal fun percentToPage(percent: Float, pageCount: Int): Int =
    if (pageCount <= 1) 0 else (percent.coerceIn(0f, 1f) * (pageCount - 1)).toInt()
