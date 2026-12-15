package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalDarkTheme
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderPageTurn
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderTheme
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderThemeEditorSheet
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun PdfReaderScreen(viewModel: PdfReaderViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val density = LocalDensity.current
    val navBarBottomPx = WindowInsets.navigationBars.getBottom(density)
    val currentNavBarBottomPx = rememberUpdatedState(navBarBottomPx)
    val initialNavBarBottom = remember(density) {
        with(density) { navBarBottomPx.toDp() }
    }
    val settings = state.settings
    val theme = if (LocalDarkTheme.current) settings.darkTheme else settings.lightTheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var isExiting by remember { mutableStateOf(false) }
    var barsVisible by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var editingTheme by remember { mutableStateOf<ReaderTheme.Custom?>(null) }
    var creatingDark by remember { mutableStateOf<Boolean?>(null) }
    var brightness by remember(settings.brightness) { mutableFloatStateOf(settings.brightness) }
    val focusRequester = remember { FocusRequester() }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.pickThemeImage(uri)
    }

    fun exitReader() {
        if (isExiting) return
        isExiting = true
        viewModel.saveNow()
        scope.launch {
            try {
                val window = activity?.window
                window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
                if (initialNavBarBottom > 0.dp) {
                    val targetBottomPx = with(density) { initialNavBarBottom.roundToPx() }
                    // 先恢复列表页需要的底部 inset，再返回，避免底栏随后被系统手势条顶起后回落。
                    withTimeoutOrNull(350) {
                        snapshotFlow { currentNavBarBottomPx.value }
                            .first { bottom -> bottom >= targetBottomPx }
                    }
                }
                if (activity?.isFinishing != true) viewModel.navigateUp()
                // 退出转场期间忽略连点，避免多弹出一层。
                delay(500)
            } finally {
                isExiting = false
            }
        }
    }

    DisposableEffect(settings.brightness) {
        val window = activity?.window ?: return@DisposableEffect onDispose {}
        val attributes = window.attributes
        val previous = attributes.screenBrightness
        attributes.screenBrightness = if (brightness <= 0.02f) -1f else brightness
        window.attributes = attributes
        onDispose {
            attributes.screenBrightness = previous
            window.attributes = attributes
        }
    }
    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }
    LaunchedEffect(barsVisible) {
        activity?.window?.decorView?.systemUiVisibility = if (barsVisible) {
            View.SYSTEM_UI_FLAG_VISIBLE
        } else {
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (barsVisible) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        else activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    }
    LaunchedEffect(showToc, showSettings) {
        if (!showToc && !showSettings) focusRequester.requestFocus()
    }
    BackHandler {
        when {
            showToc -> showToc = false
            showSettings -> showSettings = false
            else -> exitReader()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        viewModel.seekToPage(state.currentPage + 1)
                        true
                    }
                    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_DPAD_LEFT -> {
                        viewModel.seekToPage(state.currentPage - 1)
                        true
                    }
                    else -> false
                }
            },
    ) {
        theme.backgroundImagePath?.let { path ->
            val imageFile = java.io.File(path).takeIf { it.exists() }
            if (imageFile != null) {
                coil3.compose.AsyncImage(
                    model = imageFile,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(theme.background.copy(alpha = theme.maskAlpha)),
                )
            }
        }
        when {
            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            state.error || state.pageCount == 0 -> Text(
                text = stringResource(R.string.reader_error_content_missing),
                color = theme.text,
                modifier = Modifier.align(Alignment.Center),
            )
            else -> PdfReaderContent(
                state = state,
                theme = theme,
                viewModel = viewModel,
                barsVisible = barsVisible,
                onToggleBars = { barsVisible = !barsVisible },
            )
        }

        PdfReaderTopBar(
            visible = barsVisible && !state.loading && !state.error,
            theme = theme,
            bookTitle = state.book?.title.orEmpty(),
            chapterTitle = state.chapterTitle,
            bookmarked = state.isBookmarked,
            onBack = { exitReader() },
            onToggleBookmark = viewModel::toggleBookmark,
        )
        PdfReaderBottomBar(
            visible = barsVisible && !state.loading && !state.error,
            theme = theme,
            pageIndex = state.currentPage,
            pageCount = state.pageCount,
            hasPrevious = state.hasPreviousChapter,
            hasNext = state.hasNextChapter,
            bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            onSeek = { viewModel.seekToPage(it) },
            onPrevious = viewModel::previousChapter,
            onNext = viewModel::nextChapter,
            onToc = { showToc = true },
            onSettings = { showSettings = true },
        )
    }

    if (showToc) {
        PdfTocSheet(
            theme = theme,
            outline = state.outline,
            bookmarks = state.bookmarks,
            currentPage = state.currentPage,
            onSelectOutline = { entry ->
                viewModel.seekToPage(entry.pageIndex, entry.pageTop ?: 0f)
                showToc = false
            },
            onSelectBookmark = { bookmark ->
                viewModel.openBookmark(bookmark)
                showToc = false
            },
            onDeleteBookmark = viewModel::deleteBookmark,
            onDismiss = { showToc = false },
        )
    }
    if (showSettings) {
        PdfReaderSettingsSheet(
            theme = theme,
            settings = settings,
            customThemes = state.customThemes,
            pendingThemeImagePath = state.pendingThemeImagePath,
            onSettingsChange = viewModel::updateSettings,
            onInteractionChange = viewModel::updateInteraction,
            onSaveTheme = viewModel::saveTheme,
            onDeleteTheme = viewModel::deleteTheme,
            onPickThemeImage = { imagePicker.launch("image/*") },
            onClearPendingImage = viewModel::clearPendingThemeImage,
            onDismiss = { showSettings = false },
            onEditTheme = { editingTheme = it },
            onCreateTheme = { creatingDark = it },
        )
    }
    val creating = creatingDark
    if (editingTheme != null || creating != null) {
        ReaderThemeEditorSheet(
            sheetTheme = theme,
            isDark = editingTheme?.isDark ?: creating ?: false,
            initial = editingTheme,
            pendingImagePath = state.pendingThemeImagePath,
            onPickImage = { imagePicker.launch("image/*") },
            onImageConsumed = viewModel::clearPendingThemeImage,
            onDismiss = {
                editingTheme = null
                creatingDark = null
            },
            onSave = viewModel::saveTheme,
            onDelete = viewModel::deleteTheme,
        )
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.saveNow()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
}

@Composable
private fun PdfReaderContent(
    state: PdfReaderUiState,
    theme: ReaderTheme,
    viewModel: PdfReaderViewModel,
    barsVisible: Boolean,
    onToggleBars: () -> Unit,
) {
    val mode = when (state.settings.pageTurn) {
        ReaderPageTurn.VERTICAL -> ReaderPageTurn.VERTICAL
        ReaderPageTurn.SLIDE -> ReaderPageTurn.SLIDE
        else -> ReaderPageTurn.NONE
    }
    val imageRects = remember { androidx.compose.runtime.mutableStateMapOf<Int, Rect>() }
    val overlayRects = remember {
        androidx.compose.runtime.mutableStateMapOf<PdfOverlayArea, Rect>()
    }
    val onImageRectChanged = remember {
        { pageIndex: Int, rect: Rect? ->
            if (rect == null) {
                if (imageRects.containsKey(pageIndex)) imageRects.remove(pageIndex)
            } else if (imageRects[pageIndex] != rect) {
                imageRects[pageIndex] = rect
            }
        }
    }
    LaunchedEffect(mode) { imageRects.clear() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        when (mode) {
            ReaderPageTurn.VERTICAL -> PdfVerticalPages(state, widthPx, viewModel, onToggleBars)
            ReaderPageTurn.SLIDE -> PdfPagedPages(
                state, widthPx, viewModel, animated = true, barsVisible, onToggleBars,
                onImageRectChanged,
            )
            else -> PdfPagedPages(
                state, widthPx, viewModel, animated = false, barsVisible, onToggleBars,
                onImageRectChanged,
            )
        }

        fun capsuleVisible(area: PdfOverlayArea): Boolean {
            // 上下滚动时页眉页脚总会压到相邻页，按需求常显；平移/无动画只在实际与图片相交时显示。
            if (mode == ReaderPageTurn.VERTICAL) return true
            val overlay = overlayRects[area] ?: return false
            return imageRects.values.any { image ->
                overlay.left < image.right && overlay.right > image.left &&
                    overlay.top < image.bottom && overlay.bottom > image.top
            }
        }

        val titleCapsule = state.chapterTitle.isNotBlank() && capsuleVisible(PdfOverlayArea.TITLE)
        val statusCapsule = capsuleVisible(PdfOverlayArea.STATUS)
        val pageCapsule = capsuleVisible(PdfOverlayArea.PAGE)
        val percentCapsule = capsuleVisible(PdfOverlayArea.PERCENT)

        // 页眉在页面之后绘制，避免被不透明的扫描页盖住；位置与旧阅读器一致。
        if (state.settings.showChapterTitle || state.settings.showTimeBattery) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(
                        start = state.settings.horizontalPaddingDp.dp,
                        end = state.settings.horizontalPaddingDp.dp,
                        top = 28.dp,
                    )
                    .height(30.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.settings.showChapterTitle) {
                    Box(Modifier.weight(1f)) {
                        Text(
                            text = state.chapterTitle,
                            color = if (titleCapsule) Color.White else theme.secondaryText.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .onPdfOverlayPositioned { overlayRects[PdfOverlayArea.TITLE] = it }
                                .pdfOverlayCapsule(titleCapsule),
                        )
                    }
                }
                Spacer(Modifier.width(24.dp))
                PdfReaderSystemStatus(
                    enabled = state.settings.showTimeBattery,
                    color = if (statusCapsule) {
                        Color.White
                    } else {
                        theme.secondaryText.copy(alpha = 0.75f)
                    },
                    modifier = Modifier
                        .onPdfOverlayPositioned { overlayRects[PdfOverlayArea.STATUS] = it }
                        .pdfOverlayCapsule(statusCapsule),
                )
            }
        }
        // 页脚：当前页 / 总页数 + 全书百分比，与旧阅读器一致；始终显示文字。
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(
                    start = state.settings.horizontalPaddingDp.dp,
                    end = state.settings.horizontalPaddingDp.dp,
                    bottom = 30.dp,
                )
                .height(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Text(
                    text = "${state.currentPage + 1} / ${state.pageCount}",
                    color = if (pageCapsule) Color.White else theme.secondaryText.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .onPdfOverlayPositioned { overlayRects[PdfOverlayArea.PAGE] = it }
                        .pdfOverlayCapsule(pageCapsule),
                )
            }
            if (state.pageCount > 0) {
                Text(
                    text = "${(state.percent * 100).roundToInt()}%",
                    color = if (percentCapsule) Color.White else theme.secondaryText.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .onPdfOverlayPositioned { overlayRects[PdfOverlayArea.PERCENT] = it }
                        .pdfOverlayCapsule(percentCapsule),
                )
            }
        }
    }
}

private enum class PdfOverlayArea { TITLE, STATUS, PAGE, PERCENT }

private fun Modifier.onPdfOverlayPositioned(onRect: (Rect) -> Unit): Modifier =
    onGloballyPositioned { coordinates ->
        val position = coordinates.positionInRoot()
        val width = coordinates.size.width.toFloat()
        val height = coordinates.size.height.toFloat()
        onRect(
            Rect(
                left = position.x,
                top = position.y,
                right = position.x + width,
                bottom = position.y + height,
            ),
        )
    }

/** 只绘制文字背后的胶囊，不改变测量尺寸，因此不会移动原有页眉页脚位置。 */
private fun Modifier.pdfOverlayCapsule(visible: Boolean): Modifier {
    if (!visible) return this
    return this.drawBehind {
        val horizontal = 7.dp.toPx()
        // 不使用各段文字/状态行的测量高度：中文、数字和电池图标的字体度量不同。
        val capsuleHeight = 20.dp.toPx()
        val left = -horizontal
        val top = (size.height - capsuleHeight) / 2f
        val width = size.width + horizontal * 2
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.50f),
            topLeft = androidx.compose.ui.geometry.Offset(left, top),
            size = androidx.compose.ui.geometry.Size(width, capsuleHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(capsuleHeight / 2f),
        )
    }
}

@Composable
private fun PdfPagedPages(
    state: PdfReaderUiState,
    widthPx: Int,
    viewModel: PdfReaderViewModel,
    animated: Boolean,
    barsVisible: Boolean,
    onToggleBars: () -> Unit,
    onImageRectChanged: (Int, Rect?) -> Unit,
) {
    val initial = state.currentPage.coerceIn(0, state.pageCount - 1)
    val pager = rememberPagerState(initialPage = initial) { state.pageCount }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val latestState by rememberUpdatedState(state)
    val latestBarsVisible by rememberUpdatedState(barsVisible)
    LaunchedEffect(state.target?.id) {
        val target = state.target ?: return@LaunchedEffect
        if (target.pageIndex != pager.currentPage) {
            if (animated) pager.animateScrollToPage(target.pageIndex) else pager.scrollToPage(target.pageIndex)
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.isScrollInProgress to pager.currentPage }
            .distinctUntilChanged()
            .collect { (scrolling, page) ->
                // 只在拖动/动画停稳后记录，避免跳目录途中的中间页覆盖目标页坐标。
                if (!scrolling) viewModel.onHorizontalPageChanged(page)
            }
    }
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), userScrollEnabled = true) { page ->
        ZoomablePdfPage(
            pageIndex = page,
            targetWidthPx = widthPx,
            renderPage = viewModel::renderPage,
            onTapLeft = {
                if (latestBarsVisible) {
                    onToggleBars()
                } else {
                    val oneHandMode = latestState.settings.oneHandMode
                    val pageCount = latestState.pageCount
                    scope.launch {
                        val delta = if (oneHandMode) 1 else -1
                        val destination = (pager.currentPage + delta).coerceIn(0, pageCount - 1)
                        if (destination == pager.currentPage) return@launch
                        if (animated) pager.animateScrollToPage(destination)
                        else pager.scrollToPage(destination)
                    }
                }
            },
            onTapRight = {
                if (latestBarsVisible) {
                    onToggleBars()
                } else {
                    val pageCount = latestState.pageCount
                    scope.launch {
                        val destination = (pager.currentPage + 1).coerceIn(0, pageCount - 1)
                        if (destination == pager.currentPage) return@launch
                        if (animated) pager.animateScrollToPage(destination)
                        else pager.scrollToPage(destination)
                    }
                }
            },
            onTapCenter = onToggleBars,
            modifier = Modifier.fillMaxSize(),
            onImageRectChanged = onImageRectChanged,
        )
    }
}

@Composable
private fun PdfVerticalPages(
    state: PdfReaderUiState,
    widthPx: Int,
    viewModel: PdfReaderViewModel,
    onToggleBars: () -> Unit,
) {
    val initialPage = state.currentPage.coerceIn(0, state.pageCount - 1)
    val initialAspect = state.pageAspects.getOrNull(initialPage) ?: 0.7f
    val initialOffset = (state.currentTop * widthPx / initialAspect).toInt()
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialPage,
        initialFirstVisibleItemScrollOffset = initialOffset.coerceAtLeast(0),
    )
    LaunchedEffect(state.target?.id) {
        val target = state.target ?: return@LaunchedEffect
        val aspect = state.pageAspects.getOrNull(target.pageIndex) ?: 0.7f
        val offset = (target.pageTop * widthPx / aspect).toInt()
        listState.scrollToItem(target.pageIndex, offset.coerceAtLeast(0))
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val viewportStart = layout.viewportStartOffset
            val viewportEnd = layout.viewportEndOffset
            val visibleItems = layout.visibleItemsInfo
            val lastIndex = state.pageCount - 1
            val atEnd = !listState.canScrollForward && visibleItems.any { it.index == lastIndex }
            val selected = if (atEnd) {
                visibleItems.firstOrNull { it.index == lastIndex }
            } else {
                visibleItems.maxByOrNull { item ->
                    minOf(item.offset + item.size, viewportEnd) -
                        maxOf(item.offset, viewportStart)
                }
            }
            if (selected == null) {
                null
            } else {
                val hiddenAbove = (viewportStart - selected.offset).coerceAtLeast(0)
                val top = (hiddenAbove.toFloat() / selected.size.coerceAtLeast(1))
                    .coerceIn(0f, 1f)
                selected.index to top
            }
        }.distinctUntilChanged().collect { position ->
            if (position != null) viewModel.onPositionChanged(position.first, position.second)
        }
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        items(state.pageCount, key = { it }) { page ->
            val aspect = state.pageAspects.getOrNull(page) ?: 0.7f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(with(androidx.compose.ui.platform.LocalDensity.current) { (widthPx / aspect).toDp() }),
            ) {
                ZoomablePdfPage(
                    pageIndex = page,
                    targetWidthPx = widthPx,
                    renderPage = viewModel::renderPage,
                    onTapLeft = onToggleBars,
                    onTapCenter = onToggleBars,
                    onTapRight = onToggleBars,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
