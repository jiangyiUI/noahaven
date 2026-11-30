package dev.anilbeesetti.nextplayer.feature.books.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.os.BatteryManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import coil3.compose.AsyncImage
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.model.ChapterRule
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalDarkTheme
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ReaderScreen(viewModel: ReaderViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    BackHandler {
        viewModel.saveNow()
        viewModel.output.onNavigateUp()
    }

    val content = state.content
    val settings = state.settings
    val theme = if (LocalDarkTheme.current) settings.darkTheme else settings.lightTheme
    when {
        state.loading -> ReaderPlaceholder(
            theme = theme,
            message = stringResource(R.string.reader_loading),
            actionLabel = stringResource(R.string.reader_back),
            onAction = { viewModel.output.onNavigateUp() },
            loading = true,
        )

        state.error != null || content == null -> ReaderPlaceholder(
            theme = theme,
            message = stringResource(
                if (state.error == ReaderError.CONTENT_MISSING) {
                    R.string.reader_error_content_missing
                } else {
                    R.string.reader_error_book_missing
                },
            ),
            actionLabel = stringResource(R.string.reader_back),
            onAction = { viewModel.output.onNavigateUp() },
            loading = false,
        )

        else -> ReaderContent(
            state = state,
            content = content,
            viewModel = viewModel,
        )
    }
}

@Composable
private fun ReaderContent(
    state: ReaderUiState,
    content: BookContent,
    viewModel: ReaderViewModel,
) {
    val settings = state.settings
    val theme = if (LocalDarkTheme.current) settings.darkTheme else settings.lightTheme
    val chapterRules by viewModel.chapterRules.collectAsStateWithLifecycle()
    val defaultRuleId by viewModel.defaultRuleId.collectAsStateWithLifecycle()
    val chapterCounts by viewModel.chapterCounts.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 64)

    // 自定义字体按路径加载一次；文件损坏或已被删除时回落到系统默认字体。
    val customTypeface = remember(settings.customFontPath) {
        settings.customFontPath?.let { path ->
            runCatching { Typeface.createFromFile(path) }.getOrNull()
        }
    }

    // 参考实现用字体度量高度（descent - ascent）而不是字号来算行高。
    // 中文字体这个值约为字号的 1.3 倍，所以同样把行距拉满时，行与行之间会明显比按字号算更开。
    val fontMetricsRatio = remember(customTypeface) {
        val typeface = customTypeface ?: Typeface.SANS_SERIF
        val metrics = Paint().apply {
            this.typeface = typeface
            textSize = 100f
        }.fontMetrics
        (metrics.descent - metrics.ascent) / 100f
    }

    val bodyStyle = remember(settings, theme, fontMetricsRatio, customTypeface) {
        val family = customTypeface?.let { FontFamily(it) } ?: FontFamily.SansSerif
        TextStyle(
            color = theme.text,
            fontSize = settings.fontSizeSp.sp,
            // 行高 = 字体度量高度 × (行距 + 0.16)，与参考实现的 setLineSpacing 完全一致
            lineHeight = (
                settings.fontSizeSp * fontMetricsRatio * (settings.lineSpacing + 0.16f)
                ).sp,
            fontFamily = family,
            fontWeight = settings.fontWeightValue,
            // 参考排版关闭了字体额外内边距，行高由我们给的值决定，避免每行再被垫高
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            // 多出来的行距全部留在行底，和 StaticLayout 加行距的方向一致；
            // 裁掉最后一行底部多出来的行高空间——末行下面没有下一行，那段空白是多余的，
            // 否则最后一行正文到页脚之间会凭空留一截行间距。段间距由 paragraphSpacing
            // 这个 Spacer 单独控制，和 trim 无关，所以这里全局裁底即可。
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Top,
                trim = LineHeightStyle.Trim.LastLineBottom,
            ),
        )
    }
    val headingStyle = remember(settings, theme, fontMetricsRatio, customTypeface) {
        TextStyle(
            color = theme.text,
            fontSize = (settings.fontSizeSp * 1.32f).sp,
            // 标题行高同样按度量高度算：1.32 倍字号的行 × 行距，再加 0.16 的底空
            lineHeight = (
                settings.fontSizeSp * fontMetricsRatio *
                    (1.32f * settings.lineSpacing + 0.16f)
                ).sp,
            fontWeight = FontWeight.Bold,
            fontFamily = customTypeface?.let { FontFamily(it) } ?: FontFamily.SansSerif,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Top,
                trim = LineHeightStyle.Trim.LastLineBottom,
            ),
        )
    }
    val paragraphSpacingPx = with(density) {
        // 参考实现是在两段之间插一行「零宽字符」，这一行同样会被行距倍数放大，
        // 所以段间距 = 字体度量高度 ×(段距 × 行距 + 0.16)；段距为 0 时不插这一行。
        val gapFactor = if (settings.paragraphSpacing <= 0.04f) {
            0f
        } else {
            settings.paragraphSpacing * settings.lineSpacing + 0.16f
        }
        (settings.fontSizeSp * fontMetricsRatio * gapFactor).sp.toPx()
    }
    // 参考实现的标题与正文之间固定留 0.6 倍字体度量高度
    val headingSpacingPx = with(density) {
        (settings.fontSizeSp * fontMetricsRatio * 0.6f).sp.toPx()
    }
    val pageHorizontalPadding = settings.horizontalPaddingDp.dp

    // 阅读亮度直接改宿主窗口，0 表示跟随系统；离开阅读页时还原原亮度。
    val context = LocalContext.current
    DisposableEffect(settings.brightness) {
        val window = context.findActivity()?.window ?: return@DisposableEffect onDispose {}
        val params = window.attributes
        val previous = params.screenBrightness
        params.screenBrightness = if (settings.brightness <= 0.02f) {
            -1f
        } else {
            settings.brightness
        }
        window.attributes = params
        onDispose {
            params.screenBrightness = previous
            window.attributes = params
        }
    }

    var barsVisible by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showChapterRules by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<ChapterRule?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var pager by remember { mutableStateOf<ReaderPager?>(null) }

    // 全文搜索：搜索词与结果保留到退出本书或按清除，跨面板开关不丢失。
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var paginatorState by remember { mutableStateOf<ChapterPaginator?>(null) }
    val searchScope = rememberCoroutineScope()

    val latestPosition = rememberUpdatedState(state.positionChapter to state.positionOffset)

    Box(modifier = Modifier.fillMaxSize()) {
        ReaderBackground(theme = theme)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            val outerWidthPx = with(density) { maxWidth.toPx() }
        val outerHeightPx = with(density) { maxHeight.toPx() }
        val contentWidthPx = (outerWidthPx - with(density) { (pageHorizontalPadding * 2).toPx() }).toInt()
        val contentHeightPx = (
            outerHeightPx -
                with(density) { PageTopPadding.toPx() } -
                with(density) { PageBottomPadding.toPx() } -
                with(density) { PageFooterHeight.toPx() } -
                with(density) { (PageContentVerticalGap * 2).toPx() }
            ).toInt()

        LaunchedEffect(
            contentWidthPx,
            contentHeightPx,
            bodyStyle,
            headingStyle,
            paragraphSpacingPx,
            headingSpacingPx,
            settings.firstLineIndent,
            settings.justifyText,
            content,
            textMeasurer,
        ) {
            if (contentWidthPx <= 0 || contentHeightPx <= 0) return@LaunchedEffect
            val paginator = ChapterPaginator(
                textMeasurer = textMeasurer,
                bodyStyle = bodyStyle,
                headingStyle = headingStyle,
                widthPx = contentWidthPx,
                heightPx = contentHeightPx,
                paragraphSpacingPx = paragraphSpacingPx,
                headingSpacingPx = headingSpacingPx,
                imageAspect = content::imageAspect,
                firstLineIndent = settings.firstLineIndent,
                justifyText = settings.justifyText,
            )
            val created = ReaderPager(content = content, paginator = paginator)
            val (chapter, offset) = latestPosition.value
            if (!created.openAt(chapterIndex = chapter, charOffset = offset)) {
                created.open(chapterIndex = 0, charOffset = 0)
            }
            paginatorState = paginator
            pager = created
            revision++
        }

        fun notifyPosition() {
            val current = pager ?: return
            val page = current.currentPage
            viewModel.onAction(
                ReaderAction.OnPageChanged(
                    chapterIndex = current.chapterIndex,
                    charOffset = page?.startOffset ?: 0,
                    percent = current.bookPercent,
                    reachedEnd = current.isAtBookEnd,
                ),
            )
        }

        fun turnNext() {
            val current = pager ?: return
            if (current.goNext()) {
                revision++
                notifyPosition()
            } else {
                barsVisible = true
            }
        }

        fun turnPrevious() {
            val current = pager ?: return
            if (current.goPrevious()) {
                revision++
                notifyPosition()
            }
        }

        fun jumpToChapter(index: Int) {
            val current = pager ?: return
            if (current.jumpToChapter(index)) {
                revision++
                notifyPosition()
            }
        }

        fun jumpToBookmark(chapterIndex: Int, charOffset: Int) {
            val current = pager ?: return
            if (current.openAt(chapterIndex = chapterIndex, charOffset = charOffset)) {
                revision++
                notifyPosition()
            }
        }

        /**
         * 全文搜索：忽略大小写，结果与页码在 Default 调度器计算，避免卡 UI。
         *
         * 分两阶段，核心是**避免为没有命中的章节分页**：
         * 分页（ChapterPaginator.paginate）要用 TextMeasurer 做真实排版测量，是阅读器最昂贵的
         * 操作。旧实现对每一章都无条件分页，11MB 的书每次搜索等于把整本书重排一遍，所以很慢。
         * 现在先用纯字符串 indexOf 扫完所有章节（极快），只为「确实有命中」的章节算页号。
         */
        fun performSearch(rawQuery: String) {
            val q = rawQuery.trim()
            if (q.isEmpty()) {
                searchResults = emptyList()
                searching = false
                return
            }
            searching = true
            val currentPaginator = paginatorState
            searchScope.launch {
                val hits = withContext(Dispatchers.Default) {
                    val queryLower = q.lowercase()
                    val queryLen = q.length
                    val maxHits = 500
                    val chapters = content.chapters

                    // 第一阶段：纯字符串扫描，不做任何排版测量。
                    data class RawHit(val chapterIndex: Int, val charOffset: Int)
                    val rawHits = ArrayList<RawHit>()
                    for ((index, chapter) in chapters.withIndex()) {
                        if (rawHits.size >= maxHits) break
                        val text = chapter.text
                        if (text.isEmpty()) continue
                        val textLower = text.lowercase()
                        var from = 0
                        while (rawHits.size < maxHits) {
                            val found = textLower.indexOf(queryLower, from)
                            if (found < 0) break
                            rawHits += RawHit(index, found)
                            from = found + queryLen
                        }
                    }
                    if (rawHits.isEmpty()) return@withContext ArrayList<SearchHit>()

                    // 第二阶段：只为有命中的章节分页（最贵的一步），再用二分查页号。
                    // 命中散布的章节太多时（常见字，如「的」），直接跳过页号计算——
                    // 为 P.XX 这点信息让整本大书重排不值得；UI 对 pageNumber==0 本来就不显示页号行。
                    val hitChapterIndexes = rawHits.map { it.chapterIndex }.distinct()
                    val pagesByChapter = HashMap<Int, List<ReaderPage>>()
                    if (currentPaginator != null && hitChapterIndexes.size <= MAX_SEARCH_PAGE_CHAPTERS) {
                        for (index in hitChapterIndexes) {
                            pagesByChapter[index] = currentPaginator.paginate(
                                chapterIndex = index,
                                chapter = chapters[index],
                                startOffset = 0,
                            )
                        }
                    }

                    val prevLen = 16
                    val nextLen = 28
                    val out = ArrayList<SearchHit>(rawHits.size)
                    for (hit in rawHits) {
                        val chapter = chapters[hit.chapterIndex]
                        val text = chapter.text
                        val found = hit.charOffset
                        val pageNumber = pagesByChapter[hit.chapterIndex]
                            ?.let { pageNumberOf(it, found) }
                            ?: 0
                        val prevStart = (found - prevLen).coerceAtLeast(0)
                        val nextEnd = (found + queryLen + nextLen).coerceAtMost(text.length)
                        val preview = text.substring(prevStart, nextEnd)
                        out += SearchHit(
                            chapterIndex = hit.chapterIndex,
                            chapterTitle = chapter.title,
                            charOffset = found,
                            preview = preview,
                            highlightStart = found - prevStart,
                            highlightEnd = found - prevStart + queryLen,
                            pageNumber = pageNumber,
                        )
                    }
                    out
                }
                searchResults = hits
                searching = false
            }
        }

        fun jumpToSearchResult(chapterIndex: Int, charOffset: Int) {
            val current = pager ?: return
            if (current.openAt(chapterIndex = chapterIndex, charOffset = charOffset)) {
                revision++
                notifyPosition()
            }
        }

        fun jumpToPageInChapter(progress: Float) {
            val current = pager ?: return
            if (current.jumpToPageInChapter(progress)) {
                revision++
                notifyPosition()
            }
        }

        fun jumpToBookPercent(percent: Float) {
            val current = pager ?: return
            if (current.jumpToPercent(percent)) {
                revision++
                notifyPosition()
            }
        }

        // 仅显式提交（按键盘搜索键 / 点历史词）时才搜索并记录历史，避免边打字边搜导致拼音片段污染历史。
        fun submitSearch() {
            val q = searchQuery.trim()
            if (q.isEmpty()) return
            viewModel.addReaderSearchQuery(q)
            performSearch(searchQuery)
        }

        fun jumpToPreviousChapter() {
            val current = pager ?: return
            if (current.chapterIndex > 0) jumpToChapter(current.chapterIndex - 1)
        }

        fun jumpToNextChapter() {
            val current = pager ?: return
            jumpToChapter(current.chapterIndex + 1)
        }

        val snapshot = remember(revision, pager) {
            pager?.let { current ->
                ReaderSnapshot(
                    page = current.currentPage,
                    chapterIndex = current.chapterIndex,
                    pageIndex = current.pageIndex,
                    pageCount = current.pages.size,
                    chapterTitle = current.chapterTitle,
                    percent = current.bookPercent,
                )
            }
        }

        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
        LaunchedEffect(showToc, showSettings) {
            if (!showToc && !showSettings) focusRequester.requestFocus()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft, Key.PageUp -> {
                            turnPrevious()
                            true
                        }

                        Key.DirectionRight, Key.PageDown, Key.Spacebar -> {
                            turnNext()
                            true
                        }

                        else -> false
                    }
                }
                .focusable()
                .pointerInput(settings.pageTurn, settings.oneHandMode) {
                    detectTapGestures { offset ->
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        if (settings.pageTurn == ReaderPageTurn.VERTICAL) {
                            // 上下滑动：单击上侧 = 上一页，下侧 = 下一页，中间 = 菜单。单手模式不生效。
                            when {
                                offset.y < height * 0.30f -> turnPrevious()
                                offset.y > height * 0.70f -> turnNext()
                                else -> barsVisible = !barsVisible
                            }
                        } else {
                            // 单手模式开启时，左右两侧都翻到下一页。
                            val oneHand = settings.oneHandMode
                            when {
                                offset.x < width * 0.28f -> if (oneHand) turnNext() else turnPrevious()
                                offset.x > width * 0.72f -> turnNext()
                                else -> barsVisible = !barsVisible
                            }
                        }
                    }
                }
                .pointerInput(settings.pageTurn) {
                    if (settings.pageTurn == ReaderPageTurn.VERTICAL) {
                        var totalDrag = 0f
                        detectVerticalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onDragCancel = { totalDrag = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                totalDrag += dragAmount
                            },
                            onDragEnd = {
                                // 上下滑动翻页触发距离：与左右保持一致手感。
                                val threshold = 40.dp.toPx()
                                when {
                                    totalDrag < -threshold -> turnNext()
                                    totalDrag > threshold -> turnPrevious()
                                }
                                totalDrag = 0f
                            },
                        )
                    } else {
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onDragCancel = { totalDrag = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                totalDrag += dragAmount
                            },
                            onDragEnd = {
                                // 左右滑动翻页触发距离：缩短阈值，短划也能响应（另含系统 touch slop 约 8dp）。
                                val threshold = 40.dp.toPx()
                                when {
                                    totalDrag < -threshold -> turnNext()
                                    totalDrag > threshold -> turnPrevious()
                                }
                                totalDrag = 0f
                            },
                        )
                    }
                },
        ) {
            AnimatedContent(
                targetState = snapshot,
                transitionSpec = {
                    val fromChapter = initialState?.chapterIndex ?: 0
                    val fromPage = initialState?.pageIndex ?: 0
                    val toChapter = targetState?.chapterIndex ?: 0
                    val toPage = targetState?.pageIndex ?: 0
                    val forward = toChapter > fromChapter || (toChapter == fromChapter && toPage >= fromPage)
                    when (settings.pageTurn) {
                        ReaderPageTurn.NONE ->
                            EnterTransition.None togetherWith ExitTransition.None

                        ReaderPageTurn.COVER -> {
                            // 新页从翻页方向盖上来，旧页保持不动。
                            slideInHorizontally(animationSpec = tween(260)) { width ->
                                if (forward) width else -width
                            } togetherWith ExitTransition.None
                        }

                        ReaderPageTurn.VERTICAL -> {
                            (
                                slideInVertically(animationSpec = tween(260)) { height ->
                                    if (forward) height else -height
                                }
                                ) togetherWith (
                                slideOutVertically(animationSpec = tween(260)) { height ->
                                    if (forward) -height else height
                                }
                                )
                        }

                        ReaderPageTurn.SLIDE -> {
                            if (forward) {
                                (
                                    slideInHorizontally(animationSpec = tween(240)) { it } +
                                        fadeIn(animationSpec = tween(180))
                                    ) togetherWith (
                                    slideOutHorizontally(animationSpec = tween(240)) { -it } +
                                        fadeOut(animationSpec = tween(180))
                                    )
                            } else {
                                (
                                    slideInHorizontally(animationSpec = tween(240)) { -it } +
                                        fadeIn(animationSpec = tween(180))
                                    ) togetherWith (
                                    slideOutHorizontally(animationSpec = tween(240)) { it } +
                                        fadeOut(animationSpec = tween(180))
                                    )
                            }
                        }
                    }
                },
                label = "reader_page",
                modifier = Modifier.fillMaxSize(),
            ) { target ->
                ReaderPageLayout(
                    snapshot = target,
                    content = content,
                    theme = theme,
                    bodyStyle = bodyStyle,
                    headingStyle = headingStyle,
                    paragraphSpacing = with(density) { paragraphSpacingPx.toDp() },
                    headingSpacing = with(density) { headingSpacingPx.toDp() },
                    horizontalPadding = pageHorizontalPadding,
                    firstLineIndent = settings.firstLineIndent,
                    justifyText = settings.justifyText,
                    showChapterTitle = settings.showChapterTitle,
                    showTimeBattery = settings.showTimeBattery,
                )
            }

            val currentPage = snapshot?.page
            val currentPreview = currentPage?.blocks
                ?.firstOrNull { it is PageBlock.Text || it is PageBlock.Heading }
                ?.let { block ->
                    (block as? PageBlock.Text)?.text ?: (block as? PageBlock.Heading)?.text
                }
                .orEmpty()
            val isCurrentBookmarked = remember(snapshot, state.bookmarks) {
                val page = snapshot?.page
                page != null && state.bookmarks.any {
                    it.chapterIndex == snapshot?.chapterIndex && it.charOffset == page.startOffset
                }
            }

            ReaderTopBar(
                visible = barsVisible,
                theme = theme,
                bookTitle = state.book?.title.orEmpty(),
                chapterTitle = snapshot?.chapterTitle.orEmpty(),
                onBack = {
                    viewModel.saveNow()
                    viewModel.output.onNavigateUp()
                },
                isBookmarked = isCurrentBookmarked,
                onToggleBookmark = {
                    snapshot?.let { s ->
                        viewModel.onAction(
                            ReaderAction.ToggleBookmark(
                                chapterIndex = s.chapterIndex,
                                charOffset = s.page?.startOffset ?: 0,
                                percent = s.percent,
                                chapterTitle = s.chapterTitle,
                                previewText = currentPreview,
                            ),
                        )
                    }
                },
                onSearch = { showSearch = true },
            )

            ReaderBottomBar(
                visible = barsVisible,
                theme = theme,
                percent = snapshot?.percent ?: state.percent,
                pageIndex = snapshot?.pageIndex ?: 0,
                pageCount = snapshot?.pageCount ?: 0,
                hasPreviousChapter = (snapshot?.chapterIndex ?: 0) > 0,
                hasNextChapter = (snapshot?.chapterIndex ?: 0) < content.chapters.lastIndex,
                progressScope = settings.progressScope,
                onSeekBook = ::jumpToBookPercent,
                onSeekChapter = ::jumpToPageInChapter,
                onPreviousChapter = ::jumpToPreviousChapter,
                onNextChapter = ::jumpToNextChapter,
                onToc = { showToc = true },
                onSettings = { showSettings = true },
            )
        }

        if (showToc) {
            ReaderTocSheet(
                theme = theme,
                content = content,
                currentChapter = snapshot?.chapterIndex ?: state.positionChapter,
                bookmarks = state.bookmarks,
                onSelectChapter = { index ->
                    showToc = false
                    jumpToChapter(index)
                },
                onOpenBookmark = { bookmark ->
                    showToc = false
                    jumpToBookmark(bookmark.chapterIndex, bookmark.charOffset)
                },
                onDeleteBookmark = { id ->
                    viewModel.onAction(ReaderAction.RemoveBookmark(id))
                },
                onRechapter = { showChapterRules = true },
                onRemoveChapter = { index ->
                    viewModel.onAction(ReaderAction.RemoveChapter(index))
                },
                removable = viewModel.isTxtBook,
                onDismiss = { showToc = false },
            )
        }

        if (showSearch) {
            ReaderSearchSheet(
                theme = theme,
                query = searchQuery,
                results = searchResults,
                searching = searching,
                history = state.searchHistory,
                onHistoryClick = { q ->
                    viewModel.addReaderSearchQuery(q)
                    searchQuery = q
                    performSearch(q)
                },
                onRemoveHistory = viewModel::removeReaderSearchQuery,
                onClearHistory = viewModel::clearReaderSearchHistory,
                onQueryChange = {
                    searchQuery = it
                    if (it.isEmpty()) {
                        searchResults = emptyList()
                        searching = false
                    }
                },
                onSearch = { submitSearch() },
                onClear = {
                    searchQuery = ""
                    searchResults = emptyList()
                },
                onSelect = { hit ->
                    showSearch = false
                    jumpToSearchResult(hit.chapterIndex, hit.charOffset)
                },
                onDismiss = { showSearch = false },
            )
        }

        LaunchedEffect(showChapterRules) {
            if (showChapterRules) viewModel.previewChapterCounts()
        }

        if (showChapterRules) {
            ChapterRuleListSheet(
                theme = theme,
                rules = chapterRules,
                counts = chapterCounts,
                defaultRuleId = defaultRuleId,
                onDismiss = { showChapterRules = false },
                onNewRule = { editingRule = ChapterRule(id = "", name = "", sortOrder = 0) },
                onEditRule = { rule -> editingRule = rule },
                onDeleteRule = { id ->
                    viewModel.onAction(ReaderAction.DeleteChapterRule(id))
                },
                onSetDefault = { id ->
                    viewModel.onAction(ReaderAction.SetDefaultChapterRule(id))
                },
                onRechapter = { ids, onDone ->
                    viewModel.onAction(
                        ReaderAction.Rechapter(ruleIds = ids) { success ->
                            onDone(success)
                            if (success) showChapterRules = false
                        },
                    )
                },
            )
        }

        editingRule?.let { rule ->
            ChapterRuleEditSheet(
                theme = theme,
                rule = rule,
                defaultRuleId = defaultRuleId,
                onDismiss = { editingRule = null },
                onSave = { saved, setAsDefault ->
                    viewModel.onAction(ReaderAction.SaveChapterRule(saved, setAsDefault))
                    editingRule = null
                },
            )
        }

        if (showSettings) {
            ReaderSettingsSheet(
                theme = theme,
                settings = settings,
                customFonts = state.customFonts,
                customThemes = state.customThemes,
                pendingThemeImagePath = state.pendingThemeImagePath,
                onSettingsChange = { transform ->
                    viewModel.onAction(ReaderAction.UpdateSettings(transform))
                },
                onImportFont = { uri -> viewModel.onAction(ReaderAction.ImportFont(uri)) },
                onDeleteFont = { path -> viewModel.onAction(ReaderAction.RemoveFont(path)) },
                onSaveTheme = { t -> viewModel.onAction(ReaderAction.SaveCustomTheme(t)) },
                onDeleteTheme = { k -> viewModel.onAction(ReaderAction.DeleteCustomTheme(k)) },
                onPickThemeImage = { uri -> viewModel.onAction(ReaderAction.PickThemeImage(uri)) },
                onClearPendingImage = { viewModel.onAction(ReaderAction.ClearPendingThemeImage) },
                onDismiss = { showSettings = false },
            )
        }
        }

        // 顶栏 / 底栏的纯色背景延伸到状态栏 / 导航栏区域，与栏体拼接成一整块，消除系统栏处的割裂
        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.background.copy(alpha = 0.97f))
                    .statusBarsPadding(),
            )
        }
        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.background.copy(alpha = 0.97f))
                    .navigationBarsPadding(),
            )
        }
    }
}

/**
 * 阅读页背景：有背景图则铺满并叠一层 background 色半透明遮罩，否则纯色背景。
 * 文件不存在（如导入备份后图丢失）时自动降级为纯色。
 */
@Composable
private fun ReaderBackground(theme: ReaderTheme) {
    val file = theme.backgroundImagePath?.let { File(it) }?.takeIf { it.exists() }
    if (file != null) {
        AsyncImage(
            model = file,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.background.copy(alpha = theme.maskAlpha)),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.background),
        )
    }
}

@Composable
private fun ReaderPlaceholder(
    theme: ReaderTheme,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    loading: Boolean,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(color = theme.accent)
            }
            Text(
                text = message,
                style = TextStyle(color = theme.text, fontSize = 16.sp),
                textAlign = TextAlign.Center,
            )
            TextButton(onClick = onAction) {
                Text(text = actionLabel, color = theme.accent)
            }
        }
    }
}

private data class ReaderSnapshot(
    val page: ReaderPage?,
    val chapterIndex: Int,
    val pageIndex: Int,
    val pageCount: Int,
    val chapterTitle: String,
    val percent: Float,
)

@Composable
private fun ReaderPageLayout(
    snapshot: ReaderSnapshot?,
    content: BookContent,
    theme: ReaderTheme,
    bodyStyle: TextStyle,
    headingStyle: TextStyle,
    paragraphSpacing: Dp,
    headingSpacing: Dp,
    horizontalPadding: Dp,
    firstLineIndent: Boolean,
    justifyText: Boolean,
    showChapterTitle: Boolean,
    showTimeBattery: Boolean,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = PageTopPadding + PageContentVerticalGap,
                    bottom = PageBottomPadding + PageFooterHeight + PageContentVerticalGap,
                )
                .clipToBounds(),
        ) {
            val pageBlocks = snapshot?.page?.blocks
            pageBlocks?.forEachIndexed { index, block ->
                val isLast = index == pageBlocks.lastIndex
                when (block) {
                    is PageBlock.Heading -> {
                        Text(
                            text = block.text,
                            style = headingStyle,
                            modifier = Modifier.padding(bottom = if (isLast) 0.dp else headingSpacing),
                        )
                    }

                    is PageBlock.Text -> {
                        val annotated = remember(block.text, block.indent, firstLineIndent, justifyText) {
                            val indentEnabled = block.indent && firstLineIndent
                            when {
                                indentEnabled && justifyText -> AnnotatedString(
                                    text = block.text,
                                    paragraphStyle = ParagraphStyle(
                                        textIndent = TextIndent(firstLine = 2.em),
                                        textAlign = TextAlign.Justify,
                                    ),
                                )

                                indentEnabled -> AnnotatedString(
                                    text = block.text,
                                    paragraphStyle = ParagraphStyle(textIndent = TextIndent(firstLine = 2.em)),
                                )

                                justifyText -> AnnotatedString(
                                    text = block.text,
                                    paragraphStyle = ParagraphStyle(textAlign = TextAlign.Justify),
                                )

                                else -> AnnotatedString(text = block.text)
                            }
                        }
                        Text(text = annotated, style = bodyStyle)
                        if (!isLast) {
                            Spacer(modifier = Modifier.height(paragraphSpacing))
                        }
                    }

                    is PageBlock.Image -> {
                        BookImageBlock(path = block.path, heightPx = block.heightPx, content = content)
                        if (!isLast) {
                            Spacer(modifier = Modifier.height(paragraphSpacing))
                        }
                    }
                }
            }
        }

        if (snapshot != null) {
            if (showChapterTitle) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp)
                        .height(PageTopPadding - 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = snapshot.chapterTitle,
                        style = TextStyle(
                            color = theme.secondaryText.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        bottom = PageBottomPadding,
                    )
                    .height(PageFooterHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${snapshot.pageIndex + 1} / ${snapshot.pageCount}",
                    style = TextStyle(color = theme.secondaryText.copy(alpha = 0.75f), fontSize = 11.sp),
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (showTimeBattery) {
                    Text(
                        text = readerStatusText(enabled = true),
                        style = TextStyle(color = theme.secondaryText.copy(alpha = 0.75f), fontSize = 11.sp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 页脚时间与电量，按分钟刷新。 */
@Composable
private fun readerStatusText(enabled: Boolean): String {
    val context = LocalContext.current
    val status by produceState(initialValue = "", enabled) {
        if (!enabled) {
            value = ""
            return@produceState
        }
        val battery = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            val time = formatter.format(Date())
            val percent = runCatching {
                battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrNull() ?: -1
            value = if (percent >= 0) "$time  $percent%" else time
            delay(30_000L)
        }
    }
    return status
}

/** 搜索时最多为多少个命中章节计算页号；超过则跳过页号，优先保证大书搜索速度。 */
private const val MAX_SEARCH_PAGE_CHAPTERS = 40

/**
 * 搜索结果用：pages 按 startOffset 升序，二分找到 charOffset 所在页（1-based）。
 * 等价于旧的 (pages.indexOfLast { it.startOffset <= found } + 1).coerceAtLeast(1)，
 * 但对上千页的章节是 O(log n) 而非 O(n)。
 */
private fun pageNumberOf(pages: List<ReaderPage>, charOffset: Int): Int {
    var lo = 0
    var hi = pages.size - 1
    var result = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (pages[mid].startOffset <= charOffset) {
            result = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return result + 1
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (true) {
        current = when (current) {
            is Activity -> return current
            is ContextWrapper -> current.baseContext
            else -> return null
        }
    }
}

@Composable
private fun BookImageBlock(path: String, heightPx: Int, content: BookContent) {
    val density = LocalDensity.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path, heightPx) {
        value = withContext(Dispatchers.IO) {
            decodeScaledBitmap(file = content.imageFile(path), targetHeightPx = heightPx)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(with(density) { heightPx.toDp() }),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { image ->
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

private fun decodeScaledBitmap(file: File, targetHeightPx: Int): ImageBitmap? {
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    val target = targetHeightPx.coerceAtLeast(1)
    while (bounds.outHeight / (sampleSize * 2) >= target) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return runCatching {
        BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
    }.getOrNull()
}

@Composable
private fun BoxScope.ReaderTopBar(
    visible: Boolean,
    theme: ReaderTheme,
    bookTitle: String,
    chapterTitle: String,
    onBack: () -> Unit,
    isBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onSearch: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopCenter),
        enter = slideInVertically(animationSpec = tween(200)) { -it } + fadeIn(tween(200)),
        exit = slideOutVertically(animationSpec = tween(200)) { -it } + fadeOut(tween(200)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.background.copy(alpha = 0.97f))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(imageVector = NextIcons.ArrowBack, contentDescription = null, tint = theme.text)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bookTitle,
                    style = TextStyle(color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = chapterTitle,
                    style = TextStyle(color = theme.secondaryText, fontSize = 12.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onSearch) {
                Icon(
                    imageVector = NextIcons.Search,
                    contentDescription = stringResource(R.string.reader_search),
                    tint = theme.text,
                )
            }
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    imageVector = if (isBookmarked) NextIcons.Bookmark else NextIcons.BookmarkBorder,
                    contentDescription = stringResource(
                        if (isBookmarked) R.string.reader_bookmark_remove else R.string.reader_bookmark_add,
                    ),
                    tint = if (isBookmarked) theme.accent else theme.text,
                )
            }
        }
    }
}

@Composable
private fun BoxScope.ReaderBottomBar(
    visible: Boolean,
    theme: ReaderTheme,
    percent: Float,
    pageIndex: Int,
    pageCount: Int,
    hasPreviousChapter: Boolean,
    hasNextChapter: Boolean,
    progressScope: ReaderProgressScope,
    onSeekBook: (Float) -> Unit,
    onSeekChapter: (Float) -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onToc: () -> Unit,
    onSettings: () -> Unit,
) {
    val chapterProgress = if (pageCount > 1) pageIndex.toFloat() / (pageCount - 1) else 0f
    var sliderValue by remember(progressScope) {
        mutableFloatStateOf(if (progressScope == ReaderProgressScope.BOOK) percent else chapterProgress)
    }
    LaunchedEffect(progressScope, percent, chapterProgress) {
        sliderValue = if (progressScope == ReaderProgressScope.BOOK) percent else chapterProgress
    }

    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(animationSpec = tween(200)) { it } + fadeIn(tween(200)),
        exit = slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(tween(200)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.background.copy(alpha = 0.97f))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val shownPercent = if (progressScope == ReaderProgressScope.BOOK) {
                    sliderValue
                } else {
                    percent
                }
                Text(
                    text = "${(shownPercent * 100).roundToInt()}%",
                    style = TextStyle(color = theme.secondaryText, fontSize = 12.sp),
                )
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    onValueChangeFinished = {
                        if (progressScope == ReaderProgressScope.BOOK) {
                            onSeekBook(sliderValue)
                        } else {
                            onSeekChapter(sliderValue)
                        }
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = theme.accent,
                        activeTrackColor = theme.accent,
                        inactiveTrackColor = theme.secondaryText.copy(alpha = 0.35f),
                    ),
                    modifier = Modifier.weight(1f),
                )
                val shownPage = if (progressScope == ReaderProgressScope.CHAPTER && pageCount > 0) {
                    (sliderValue * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1) + 1
                } else {
                    pageIndex + 1
                }
                Text(
                    text = if (pageCount > 0) "$shownPage/$pageCount" else "",
                    style = TextStyle(color = theme.secondaryText, fontSize = 12.sp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onPreviousChapter,
                    enabled = hasPreviousChapter,
                ) {
                    Icon(
                        imageVector = NextIcons.ChevronLeft,
                        contentDescription = null,
                        tint = theme.text.copy(alpha = if (hasPreviousChapter) 1f else 0.35f),
                    )
                }
                TextButton(onClick = onToc) {
                    Icon(
                        imageVector = NextIcons.Toc,
                        contentDescription = null,
                        tint = theme.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.reader_toc), color = theme.text)
                }
                TextButton(onClick = onSettings) {
                    Icon(
                        imageVector = NextIcons.Settings,
                        contentDescription = null,
                        tint = theme.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.reader_settings), color = theme.text)
                }
                IconButton(
                    onClick = onNextChapter,
                    enabled = hasNextChapter,
                ) {
                    Icon(
                        imageVector = NextIcons.ChevronRight,
                        contentDescription = null,
                        tint = theme.text.copy(alpha = if (hasNextChapter) 1f else 0.35f),
                    )
                }
            }
        }
    }
}

private val PageTopPadding = 36.dp
private val PageBottomPadding = 14.dp
private val PageFooterHeight = 22.dp
// 正文与页头 / 页脚之间的呼吸间距（正文渲染区域上下各内缩这么多）。
private val PageContentVerticalGap = 8.dp
