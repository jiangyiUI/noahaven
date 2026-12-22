package dev.anilbeesetti.nextplayer.feature.books.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.index.BookFileIndex
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookSession
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderScreen
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderViewModel
import dev.anilbeesetti.nextplayer.feature.books.reader.pdf.PdfModeDetector
import dev.anilbeesetti.nextplayer.feature.books.reader.pdf.PdfReaderInput
import dev.anilbeesetti.nextplayer.feature.books.reader.pdf.PdfReaderOutput
import dev.anilbeesetti.nextplayer.feature.books.reader.pdf.PdfReaderScreen
import dev.anilbeesetti.nextplayer.feature.books.reader.pdf.PdfReaderViewModel
import dev.anilbeesetti.nextplayer.feature.books.search.BookSearchScreen
import dev.anilbeesetti.nextplayer.feature.books.search.BookSearchViewModel
import dev.anilbeesetti.nextplayer.feature.books.shelf.BookTabsViewModel
import dev.anilbeesetti.nextplayer.feature.books.shelf.BooksLibraryScreen
import dev.anilbeesetti.nextplayer.feature.books.shelf.BookshelfViewModel
import dev.anilbeesetti.nextplayer.feature.books.shelf.ShelfViewModel
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Serializable
data object BookshelfRoute : NavKey

@Serializable
data class BookSearchRoute(
    /** true = 书架专用搜索，只搜书架里的书，不搜文件夹。false = 浏览 tab 的全局搜索。 */
    val shelfOnly: Boolean = false,
) : NavKey

/** 阅读页按白名单里的文件绝对路径打开，不再复制到私有目录。 */
@Serializable
data class BookReaderRoute(
    val path: String,
    /** true=书架入口，false=浏览入口，null=旧版本/未知入口。 */
    val fromShelf: Boolean? = null,
) : NavKey

fun NavBackStack<NavKey>.navigateToBookshelf() {
    add(element = BookshelfRoute)
}

fun NavBackStack<NavKey>.navigateToBookSearch(shelfOnly: Boolean = false) {
    add(element = BookSearchRoute(shelfOnly = shelfOnly))
}

fun NavBackStack<NavKey>.navigateToBookReader(
    path: String,
    fromShelf: Boolean? = null,
) {
    add(element = BookReaderRoute(path = path, fromShelf = fromShelf))
}

fun EntryProviderScope<NavKey>.bookshelfEntry(
    onOpenBook: (String, fromShelf: Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBookFolders: () -> Unit,
    onOpenSearch: (Boolean) -> Unit,
) {
    entry<BookshelfRoute> {
        val context = LocalContext.current
        val defaultGroupName = context.getString(R.string.book_shelf_ungrouped)
        val browseViewModel = koinViewModel<BookshelfViewModel>()
        val shelfViewModel = koinViewModel<ShelfViewModel>()
        val tabsViewModel = koinViewModel<BookTabsViewModel>()
        SideEffect {
            browseViewModel.output = BookshelfViewModel.Output(
                openBook = { path -> onOpenBook(path, false) },
                openSettings = onOpenSettings,
                openBookFolders = onOpenBookFolders,
                openSearch = { onOpenSearch(false) },
            )
            shelfViewModel.output = ShelfViewModel.Output(
                openBook = { path -> onOpenBook(path, true) },
                openSettings = onOpenSettings,
                openSearch = { onOpenSearch(true) },
                openBookFolders = onOpenBookFolders,
                defaultGroupName = defaultGroupName,
            )
        }
        BooksLibraryScreen(
            browseViewModel = browseViewModel,
            shelfViewModel = shelfViewModel,
            tabsViewModel = tabsViewModel,
            defaultGroupName = defaultGroupName,
        )
    }
}

fun EntryProviderScope<NavKey>.bookSearchEntry(
    onNavigateUp: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenBook: (String, shelfOnly: Boolean) -> Unit,
    onLocateBook: (String) -> Unit = {},
) {
    entry<BookSearchRoute> { route ->
        val context = LocalContext.current
        val defaultGroupName = context.getString(R.string.book_shelf_ungrouped)
        val output = BookSearchViewModel.Output(
            navigateUp = onNavigateUp,
            openFolder = onOpenFolder,
            defaultGroupName = defaultGroupName,
        )
        // 浏览 tab 搜索也要支持「加入书架」，所以两种模式都注入书架仓库。
        val shelfRepo = org.koin.compose.koinInject<dev.anilbeesetti.nextplayer.feature.books.data.BookShelfRepository>()
        val viewModel = koinViewModel<BookSearchViewModel>(
            parameters = { parametersOf(output, route.shelfOnly, shelfRepo) },
        )
        SideEffect { viewModel.output = output }
        BookSearchScreen(
            viewModel = viewModel,
            onOpenBook = { path -> onOpenBook(path, route.shelfOnly) },
            onLocateBook = onLocateBook,
        )
    }
}

fun EntryProviderScope<NavKey>.bookReaderEntry(
    onNavigateUp: () -> Unit,
) {
    entry<BookReaderRoute> { route ->
        val context = LocalContext.current
        val bookFileIndex = org.koin.compose.koinInject<BookFileIndex>()
        val preferencesRepository = org.koin.compose.koinInject<PreferencesRepository>()
        // 互斥规则：打开另一本书的阅读器时结束当前听书；同一路径（重组 / 旋转 / 返回同一本书）不打断。
        // 漫画、图片走独立的 images 导航图，不会进入这里，因此看漫画 / 图片时听书继续。
        LaunchedEffect(route.path) {
            AudiobookSession.onReaderBookOpened(route.path)
        }
        LaunchedEffect(route.path, route.fromShelf) {
            val fromShelf = route.fromShelf ?: return@LaunchedEffect
            // 记录入口 tab 的最近打开书籍；全局 lastViewedBookPath 仍由阅读器按原时机维护。
            preferencesRepository.updateApplicationPreferences { prefs ->
                if (fromShelf) {
                    if (prefs.lastViewedShelfBookPath == route.path) {
                        prefs
                    } else {
                        prefs.copy(lastViewedShelfBookPath = route.path)
                    }
                } else {
                    if (prefs.lastViewedBrowseBookPath == route.path) {
                        prefs
                    } else {
                        prefs.copy(lastViewedBrowseBookPath = route.path)
                    }
                }
            }
        }
        var detection by remember(route.path) {
            mutableStateOf<PdfModeDetector.Detection?>(null)
        }
        var readerGeneration by remember(route.path) { mutableStateOf(0) }
        LaunchedEffect(route.path) {
            bookFileIndex.passwordChanges.collect { changedPath ->
                if (changedPath == route.path) {
                    detection = null
                    readerGeneration++
                }
            }
        }
        LaunchedEffect(route.path, readerGeneration) {
            val isPdf = route.path.substringAfterLast('.', "").equals("pdf", ignoreCase = true)
            detection = if (!isPdf) {
                PdfModeDetector.Detection(false, null)
            } else {
                val passwords = bookFileIndex.resolvePasswordCandidates(route.path)
                PdfModeDetector.detect(context, route.path, passwords)
            }
        }
        val detected = detection
        when {
            detected == null -> Box(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            detected.scanned -> {
                val output = PdfReaderOutput(navigateUp = onNavigateUp)
                val input = PdfReaderInput(route.path, detected.password)
                val viewModel = koinViewModel<PdfReaderViewModel>(
                    key = "pdf-$readerGeneration",
                    parameters = { parametersOf(input, output) },
                )
                SideEffect { viewModel.output = output }
                PdfReaderScreen(viewModel = viewModel)
            }

            else -> {
                val output = ReaderViewModel.Output(onNavigateUp = onNavigateUp)
                val viewModel = koinViewModel<ReaderViewModel>(
                    key = "legacy-$readerGeneration",
                    parameters = { parametersOf(route.path, output) },
                )
                SideEffect { viewModel.output = output }
                ReaderScreen(viewModel = viewModel)
            }
        }
    }
}

/**
 * 搜索页点击文件夹后写入，书架重新可见时消费。
 * 与 PendingComicFolder / PendingImageFolder 同一套做法。
 */
object PendingBookFolder {
    private var path: String? = null

    fun request(folderPath: String) {
        path = folderPath
    }

    fun consume(): String? = path.also { path = null }
}

/**
 * 搜索页（浏览 tab）点击书籍后写入，书架重新可见时消费：
 * 进入该书所在文件夹并把滚动位置定位到该书，避免用户从文件夹顶部翻找。
 * 与 PendingBookFolder 同一套做法。
 */
object PendingBookLocate {
    private var path: String? = null

    fun request(bookPath: String) {
        path = bookPath
    }

    fun consume(): String? = path.also { path = null }
}
