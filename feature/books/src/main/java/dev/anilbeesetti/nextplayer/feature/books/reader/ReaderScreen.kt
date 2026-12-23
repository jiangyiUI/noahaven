package dev.anilbeesetti.nextplayer.feature.books.reader

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import coil3.compose.AsyncImage
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.ContextCompat
import dev.anilbeesetti.nextplayer.core.model.ChapterRule
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalDarkTheme
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookCapsule
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookCapsuleHeight
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookPanel
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookSession
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun ReaderScreen(viewModel: ReaderViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val density = LocalDensity.current
    val navBarInsets = WindowInsets.navigationBars
    val navBarBottomPx = navBarInsets.getBottom(density)
    val currentNavBarBottomPx = rememberUpdatedState(navBarBottomPx)
    val initialNavBarBottom = remember(density) {
        with(density) { navBarBottomPx.toDp() }
    }
    val scope = rememberCoroutineScope()
    var isExiting by remember { mutableStateOf(false) }

    fun exitReader() {
        if (isExiting) return
        isExiting = true
        viewModel.saveNow()
        scope.launch {
            try {
                val window = context.findActivity()?.window
                window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                window?.setReaderNavigationBarsHidden(hidden = false)
                if (initialNavBarBottom > 0.dp) {
                    val targetBottomPx = with(density) { initialNavBarBottom.roundToPx() }
                    // 先让首页需要的底部 inset 恢复，再返回，避免首页底栏随后被系统手势条往上挤。
                    withTimeoutOrNull(350) {
                        snapshotFlow { currentNavBarBottomPx.value }
                            .first { bottom -> bottom >= targetBottomPx }
                    }
                }
                if (context.findActivity()?.isFinishing != true) {
                    viewModel.output.onNavigateUp()
                }
                // 退出转场期间忽略连点，避免多弹出一层；若导航回调没有移除当前页，
                // 转场结束后会解除锁定，用户仍可再次返回，而不是永久停在阅读页。
                delay(500)
            } finally {
                isExiting = false
            }
        }
    }

    // 进入阅读页立即隐藏状态栏和底部导航 / 手势条；离开时恢复。
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window?.setReaderNavigationBarsHidden(hidden = true)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window?.setReaderNavigationBarsHidden(hidden = false)
        }
    }

    BackHandler {
        exitReader()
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

        state.passwordRequired -> PasswordEntryScreen(
            theme = theme,
            fileName = state.book?.displayName.orEmpty(),
            wrongPassword = state.error == ReaderError.PASSWORD_WRONG,
            loading = state.loading,
            onBack = { viewModel.output.onNavigateUp() },
            onSubmit = { input ->
                viewModel.onAction(ReaderAction.SubmitPassword(input))
            },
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
            stableNavBarBottom = initialNavBarBottom,
            onExit = ::exitReader,
        )
    }
}

@Composable
private fun ReaderContent(
    state: ReaderUiState,
    content: BookContent,
    viewModel: ReaderViewModel,
    stableNavBarBottom: Dp,
    onExit: () -> Unit,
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
            // 多行标题保持紧凑的固定行距，不跟随正文的大行距倍数，
            // 否则标题折成两行时，两行之间会出现过大的空白。
            lineHeight = (settings.fontSizeSp * 1.32f * fontMetricsRatio * 1.05f).sp,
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
    // 章节标题与正文之间复用正文段间距，随段距和行距设置一起变化。
    val headingSpacingPx = paragraphSpacingPx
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
    val readerWindow = remember(context) { context.findActivity()?.window }
    LaunchedEffect(barsVisible, readerWindow) {
        // 直接切换系统 UI flag，避免 insets controller 的显示 / 隐藏过渡动画。
        readerWindow?.setReaderNavigationBarsHidden(hidden = !barsVisible)
        if (barsVisible) {
            readerWindow?.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } else {
            readerWindow?.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }
    // 物理全屏高度（px，根 Box 实测高 + 其窗口 y），传给 COVER / CURL 翻页让纸张铺满屏幕。
    var screenHeightPx by remember { mutableFloatStateOf(0f) }
    // 覆盖翻页的共享几何：供根级全屏层绘制阴影（突破 safeDrawing 高度限制）。
    val coverFlipState = remember { CoverFlipState() }
    var showToc by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showChapterRules by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<ChapterRule?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var pager by remember { mutableStateOf<ReaderPager?>(null) }
    val selectionLock = remember { ReaderSelectionLock() }
    BackHandler(enabled = selectionLock.active) {
        selectionLock.resetSessions()
    }

    // 听书是进程级会话：退出阅读器不释放 TTS / AudioTrack，由 AudiobookService 前台服务保活；
    // 阅读器只观察单例状态，离开组合时把 readerActive 置 false，全局迷你条随即出现。
    val audiobookController = remember(context) { AudiobookSession.init(context) }
    val audiobookState by AudiobookSession.state.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        AudiobookSession.setReaderActive(true)
        onDispose { AudiobookSession.setReaderActive(false) }
    }

    // 内容加载后同步给会话：绑定控制器，并为全局迷你条 / 通知栏提供书名与封面。
    LaunchedEffect(content) {
        AudiobookSession.onContent(content)
    }

    // 全局迷你条点「展开」回到阅读器后，自动打开听书面板（活动会话下会保留当前朗读句）。
    val pendingExpand by AudiobookSession.pendingExpand.collectAsStateWithLifecycle()
    LaunchedEffect(pendingExpand) {
        if (pendingExpand) {
            AudiobookSession.consumeExpand()
            audiobookController.showPanel(
                content = content,
                chapterIndex = state.positionChapter,
                charOffset = state.positionOffset,
            )
        }
    }

    // Android 13+ 通知运行时权限：首次打开听书面板时申请；被拒绝也不影响前台服务与熄屏朗读。
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(audiobookState.panelVisible) {
        if (
            audiobookState.panelVisible &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    BackHandler(enabled = audiobookState.panelVisible) {
        audiobookController.hidePanel()
    }

    // 听书面板打开期间强制收起阅读器顶栏 / 底栏（barsVisible 同时联动系统栏沉浸隐藏），
    // 听书卡片以 bottom sheet 形态直接贴屏幕底部。
    // 关闭面板后【不】自动恢复栏：用户要的是干净的正常阅读界面，栏只由点按屏幕中央按需唤出。
    val chromeVisible = barsVisible && !audiobookState.panelVisible
    LaunchedEffect(audiobookState.panelVisible) {
        if (audiobookState.panelVisible) {
            barsVisible = false
        }
    }

    // 上下连续滚动模式的滚动状态提升到这里：模式切换、键盘、外部导航都要能驱动它。
    val verticalListState = remember { LazyListState() }
    // 仅在「切入垂直模式 / 外部导航 / 翻章」时自增，作为垂直列表恢复滚动位置的唯一触发；
    // 用户自身滚动停止只更新 positionOffset，不会改变它，避免列表与用户的滚动打架。
    var verticalNavToken by remember { mutableIntStateOf(0) }

    // 垂直模式下标记「即将 / 正在发生的滚动来自用户手势」（手指拖动、单击上下区翻屏、实体音量/键盘翻页）。
    // 滚动停止回写时据此判断是否要把听书锚点重定位到首个可见块；程序化恢复（scrollToItem）不置位。
    var verticalUserScrollPending by remember { mutableStateOf(false) }

    // 同一次翻章可能同时走 turnNext() 与垂直滚动停止回调（overscroll 翻章后恢复滚动），
    // 用「章节+偏移+时间窗」给听书重定位去重，避免同一句被连续重启两次。
    var lastRelocateChapter by remember { mutableIntStateOf(-1) }
    var lastRelocateOffset by remember { mutableIntStateOf(-1) }
    var lastRelocateUptimeMs by remember { mutableLongStateOf(0L) }

    // 全文搜索：搜索词与结果保留到退出本书或按清除，跨面板开关不丢失。
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var paginatorState by remember { mutableStateOf<ChapterPaginator?>(null) }
    val searchScope = rememberCoroutineScope()

    val latestPosition = rememberUpdatedState(state.positionChapter to state.positionOffset)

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

    // 用户手动翻页 / 滚动后，把听书锚点重新对齐到当前阅读位置：
    // - 会话存活（播放 / 暂停 / 准备中）：立即从新页开头播放；
    // - 会话未激活但听书面板开着（还没点过播放）：仅同步面板的待播位置，下次播放从新页开始。
    // 程序化跳转（jumpToBookmark 等，包括听书自动跟随自身触发的跳转）不走这里，避免「音频→翻页→音频」回路。
    fun relocateAudiobookTo(chapterIndex: Int, charOffset: Int) {
        val audioState = AudiobookSession.state.value
        if (audioState.sessionActive) {
            val now = SystemClock.uptimeMillis()
            // 同位置短时间内的重复重定位（垂直 overscroll 翻章后，turnNext 与滚动停止回调可能同时到达）只生效一次。
            if (
                lastRelocateChapter == chapterIndex &&
                lastRelocateOffset == charOffset &&
                now - lastRelocateUptimeMs < RELOCATE_DEDUP_WINDOW_MS
            ) {
                return
            }
            lastRelocateChapter = chapterIndex
            lastRelocateOffset = charOffset
            lastRelocateUptimeMs = now
            audiobookController.relocateToPage(chapterIndex, charOffset)
        } else if (audioState.panelVisible) {
            audiobookController.showPanel(content, chapterIndex, charOffset)
        }
    }

    fun relocateAudiobookToCurrentPage() {
        val current = pager ?: return
        relocateAudiobookTo(current.chapterIndex, current.currentPage?.startOffset ?: return)
    }

    // 上下连续滚动停止时回写：同步 pager 页索引（顶/底栏、bookPercent 与切回左右模式），
    // 并把首个可见块的精确字符偏移写进状态，比左右模式的页粒度更准。
    // userInitiated=true 表示这次滚动来自用户手势（拖动 / 单击翻屏 / 键盘翻页），此时还要把听书锚点重定位到该块；
    // 听书自动跟随 / 外部跳转触发的程序化滚动恢复传 false，防止回路。
    fun onVerticalPositionChanged(chapterIndex: Int, charOffset: Int, userInitiated: Boolean) {
        val current = pager ?: return
        if (!current.syncTo(chapterIndex = chapterIndex, charOffset = charOffset)) return
        revision++
        viewModel.onAction(
            ReaderAction.OnPageChanged(
                chapterIndex = current.chapterIndex,
                charOffset = charOffset,
                percent = current.bookPercent,
                reachedEnd = current.isAtBookEnd,
            ),
        )
        if (userInitiated) relocateAudiobookTo(chapterIndex, charOffset)
    }

    fun turnNext() {
        if (selectionLock.active) return
        selectionLock.resetSessions()
        val current = pager ?: return
        if (current.goNext()) {
            revision++
            verticalNavToken++
            notifyPosition()
            // 用户手动翻到下一页：若听书会话存活，朗读立即改为从新页开头播放。
            relocateAudiobookToCurrentPage()
        } else if (!audiobookState.panelVisible) {
            barsVisible = true
        }
    }

    fun turnPrevious() {
        if (selectionLock.active) return
        selectionLock.resetSessions()
        val current = pager ?: return
        if (current.goPrevious()) {
            revision++
            verticalNavToken++
            notifyPosition()
            relocateAudiobookToCurrentPage()
        }
    }

    fun jumpToChapter(index: Int) {
        selectionLock.resetSessions()
        val current = pager ?: return
        if (current.jumpToChapter(index)) {
            revision++
            verticalNavToken++
            notifyPosition()
        }
    }

    fun jumpToBookmark(chapterIndex: Int, charOffset: Int) {
        selectionLock.resetSessions()
        val current = pager ?: return
        if (current.openAt(chapterIndex = chapterIndex, charOffset = charOffset)) {
            revision++
            verticalNavToken++
            notifyPosition()
        }
    }

    // 听书朗读到新的一句时，自动翻页 / 滚动到该句所在位置，使高亮始终可见。
    // 面板收起为胶囊 / 迷你条时朗读仍在继续，因此闸门是会话存活（sessionActive）而非面板可见。
    // 例外：面板展开期间正文被 scrim 完全遮住，此时每个切块仍执行 jumpToBookmark（内部 openAt
    // 可能重做整章排版测量、再 revision++ 触发正文重组）纯属主线程浪费，是播久后展开面板卡顿
    // 的来源之一。展开时跳过跟随；panelVisible 翻回 false 会重启本 effect，用最新 chunk 补一次
    // 定位，关闭面板即可看到当前朗读位置，胶囊态的逐句跟随不受影响。
    LaunchedEffect(
        audiobookState.sessionActive,
        audiobookState.panelVisible,
        audiobookState.chapterIndex,
        audiobookState.chunkStart,
        audiobookState.chunkEnd,
    ) {
        if (
            audiobookState.sessionActive &&
            !audiobookState.panelVisible &&
            audiobookState.chunkStart >= 0 &&
            audiobookState.chunkEnd > audiobookState.chunkStart
        ) {
            jumpToBookmark(audiobookState.chapterIndex, audiobookState.chunkStart)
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
        selectionLock.resetSessions()
        val current = pager ?: return
        if (current.openAt(chapterIndex = chapterIndex, charOffset = charOffset)) {
            revision++
            verticalNavToken++
            notifyPosition()
        }
    }

    fun jumpToPageInChapter(progress: Float) {
        selectionLock.resetSessions()
        val current = pager ?: return
        if (current.jumpToPageInChapter(progress)) {
            revision++
            verticalNavToken++
            notifyPosition()
        }
    }

    fun jumpToBookPercent(percent: Float) {
        selectionLock.resetSessions()
        val current = pager ?: return
        if (current.jumpToPercent(percent)) {
            revision++
            verticalNavToken++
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

    fun searchSelectedText(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return
        searchQuery = query
        showSearch = true
        barsVisible = false
        viewModel.addReaderSearchQuery(query)
        performSearch(query)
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

    // 只有听书章节与当前渲染章节一致时才下发高亮，避免切章间隙把旧区间画到别的章节上。
    // 面板收起后会话仍存活，胶囊态同样需要逐句高亮，故用 sessionActive 而非 panelVisible。
    val audioHighlight = audiobookState
        .takeIf {
            it.sessionActive &&
                it.chunkEnd > it.chunkStart &&
                (it.isPlaying || it.isPaused || it.isPreparing) &&
                it.chapterIndex == (snapshot?.chapterIndex ?: state.positionChapter)
        }
        ?.let {
            AudioHighlight(
                chapterIndex = it.chapterIndex,
                start = it.chunkStart,
                end = it.chunkEnd,
                color = theme.accent.copy(alpha = 0.28f),
            )
        }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                // 根 Box 可能已被祖先消费掉一部分顶部 inset（实测高度 < 物理屏高），
                // 叠上它在窗口中的 y 才是真正的物理屏高，供 COVER / CURL 纸张铺满整块屏幕。
                screenHeightPx = (coords.size.height + coords.positionInWindow().y).toFloat()
            },
    ) {
        CompositionLocalProvider(LocalAudioHighlight provides audioHighlight) {
        ReaderBackground(theme = theme)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 20.dp)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.only(
                        WindowInsetsSides.Horizontal,
                    ),
                ),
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
            selectionLock.resetSessions()
            if (contentWidthPx <= 0 || contentHeightPx <= 0) return@LaunchedEffect
            val (chapter, offset) = latestPosition.value
            val (paginator, created) = withContext(Dispatchers.Default) {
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
                if (!created.openAt(chapterIndex = chapter, charOffset = offset)) {
                    created.open(chapterIndex = 0, charOffset = 0)
                }
                paginator to created
            }
            paginatorState = paginator
            pager = created
            revision++
            // 排版参数变化重建了 pager（字号 / 行距 /  padding 等），垂直列表的项高已变、旧滚动
            // 像素失效，触发一次按保存位置的恢复。此 effect 不监听用户滚动，不会与用户操作打架。
            verticalNavToken++
        }

        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
        LaunchedEffect(showToc, showSettings) {
            if (!showToc && !showSettings) focusRequester.requestFocus()
        }

        val isVertical = settings.pageTurn == ReaderPageTurn.VERTICAL
        val uiScope = rememberCoroutineScope()
        // 切入垂直模式时触发一次滚动位置恢复（pager 实例在模式切换间保持不变，位置不会丢）。
        LaunchedEffect(settings.pageTurn) {
            selectionLock.resetSessions()
            if (settings.pageTurn == ReaderPageTurn.VERTICAL) verticalNavToken++
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (selectionLock.active) return@onPreviewKeyEvent true
                    when (event.key) {
                        Key.DirectionLeft, Key.PageUp -> {
                            if (isVertical) {
                                verticalUserScrollPending = true
                                uiScope.launch { verticalListState.animateScrollBy(-contentHeightPx.toFloat()) }
                            } else {
                                turnPrevious()
                            }
                            true
                        }

                        Key.DirectionRight, Key.PageDown, Key.Spacebar -> {
                            if (isVertical) {
                                verticalUserScrollPending = true
                                uiScope.launch { verticalListState.animateScrollBy(contentHeightPx.toFloat()) }
                            } else {
                                turnNext()
                            }
                            true
                        }

                        else -> false
                    }
                }
                .focusable()
                .pointerInput(settings.pageTurn, settings.oneHandMode, selectionLock.active) {
                    // 垂直模式：单击 / 滚动 / 翻章全部由内部 LazyColumn 处理，外层不再拦截，
                    // 否则会与列表的跟手滚动冲突。
                    if (selectionLock.active ||
                        settings.pageTurn == ReaderPageTurn.VERTICAL ||
                        settings.pageTurn == ReaderPageTurn.COVER ||
                        settings.pageTurn == ReaderPageTurn.CURL
                    ) {
                        return@pointerInput
                    }
                    detectReaderTapGestures { offset ->
                        // 上下栏展开时，点正文任意位置先收起菜单，不触发左右翻页。
                        if (barsVisible) {
                            barsVisible = false
                            return@detectReaderTapGestures
                        }
                        val width = size.width.toFloat()
                        // 单手模式开启时，左右两侧都翻到下一页。
                        val oneHand = settings.oneHandMode
                        when {
                            offset.x < width * 0.28f -> if (oneHand) turnNext() else turnPrevious()
                            offset.x > width * 0.72f -> turnNext()
                            // 听书面板展示期间禁止点按唤出顶 / 底栏（左右翻页仍可用）。
                            else -> if (!audiobookState.panelVisible) barsVisible = !barsVisible
                        }
                    }
                }
                .pointerInput(settings.pageTurn, selectionLock.active) {
                    if (selectionLock.active ||
                        settings.pageTurn == ReaderPageTurn.VERTICAL ||
                        settings.pageTurn == ReaderPageTurn.COVER ||
                        settings.pageTurn == ReaderPageTurn.CURL
                    ) {
                        return@pointerInput
                    }
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            totalDrag = 0f
                            // 上下栏展开时，左右滑动直接收起栏，同一次手势继续翻页。
                            barsVisible = false
                        },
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
                },
        ) {
            val currentPager = pager
            if (isVertical && currentPager != null) {
                ReaderVerticalPager(
                    pager = currentPager,
                    chapterIndex = currentPager.chapterIndex,
                    listState = verticalListState,
                    restoreKey = verticalNavToken,
                    oneScreenPx = contentHeightPx,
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
                    selectionLock = selectionLock,
                    onSearchSelected = ::searchSelectedText,
                    onPositionSaved = ::onVerticalPositionChanged,
                    userScrollPending = verticalUserScrollPending,
                    onUserScrollIntent = { verticalUserScrollPending = true },
                    onUserScrollHandled = { verticalUserScrollPending = false },
                    onGoNextChapter = ::turnNext,
                    onGoPrevChapter = ::turnPrevious,
                    onToggleBars = { if (!audiobookState.panelVisible) barsVisible = !barsVisible },
                    onCollapseBars = { barsVisible = false },
                    barsVisible = chromeVisible,
                )
            } else if (settings.pageTurn == ReaderPageTurn.COVER && currentPager != null && snapshot != null) {
                CoverPageReader(
                    current = snapshot,
                    pager = currentPager,
                    screenHeightPx = screenHeightPx,
                    flipState = coverFlipState,
                    onTurnNext = ::turnNext,
                    onTurnPrevious = ::turnPrevious,
                    onToggleBars = { if (!audiobookState.panelVisible) barsVisible = !barsVisible },
                    onCollapseBars = { barsVisible = false },
                    barsVisible = chromeVisible,
                    oneHandMode = settings.oneHandMode,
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
                    selectionLock = selectionLock,
                    onSearchSelected = ::searchSelectedText,
                )
            } else if (settings.pageTurn != ReaderPageTurn.CURL) {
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

                        ReaderPageTurn.COVER, ReaderPageTurn.CURL -> {
                            // CURL 在独立分支处理；这里只为 AnimatedContent 的穷举保留。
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
                    selectionLock = selectionLock,
                    selectionEnabled = target == snapshot,
                    onSearchSelected = ::searchSelectedText,
                )
            }
            }

        }

        // CURL 挂在 safeDrawing 容器内，布局骨架与 COVER 一致：文字留在 safe 区普通流，
        // 仅纸张底色与卷曲路径向系统栏区域延伸，实现沉浸且翻页时文字不位移。
        if (settings.pageTurn == ReaderPageTurn.CURL && snapshot != null) {
            pager?.let { curlPager ->
                CurlPageReader(
                    current = snapshot,
                    pager = curlPager,
                    screenHeightPx = screenHeightPx,
                    onTurnNext = ::turnNext,
                    onTurnPrevious = ::turnPrevious,
                    onToggleBars = { if (!audiobookState.panelVisible) barsVisible = !barsVisible },
                    onCollapseBars = { barsVisible = false },
                    barsVisible = chromeVisible,
                    oneHandMode = settings.oneHandMode,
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
                    selectionLock = selectionLock,
                    onSearchSelected = ::searchSelectedText,
                )
            }
        }

        if (showToc) {

            ReaderTocSheet(
                theme = theme,
                content = content,
                currentChapter = snapshot?.chapterIndex ?: state.positionChapter,
                readChapters = state.readChapters,
                bookmarks = state.bookmarks,
                onSelectChapter = { index ->
                    showToc = false
                    // 在目录里点过这一章，即使跳转没成功也算已读。
                    viewModel.onAction(ReaderAction.MarkChapterRead(index))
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
                removable = viewModel.supportsChapterOverride,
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

        // 覆盖翻页阴影：在根级全屏层绘制（坐标原点即屏幕 (0,0)、高度取全屏），
        // 突破 safeDrawing 容器高度无法溢出到导航栏的限制，阴影从屏幕顶连续铺到屏幕底。
        CoverFlipShadowOverlay(state = coverFlipState)

        // 顶/底栏提升到根级、绘制在阴影之后：确保栏及其背景盖在翻页阴影之上（否则阴影会压穿底栏）。
        // 用 safeDrawingPadding 的全屏 Box 包裹，栏的定位与原先在 BoxWithConstraints 内完全一致；
        // 空白区域无 pointerInput，不消费触摸，不会挡住页面翻页点击。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.navigationBars.only(
                        WindowInsetsSides.Horizontal,
                    ),
                ),
        ) {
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
                visible = chromeVisible,
                theme = theme,
                bookTitle = state.book?.title.orEmpty(),
                chapterTitle = snapshot?.chapterTitle.orEmpty(),
                onBack = onExit,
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
                visible = chromeVisible,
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
                onAudiobook = {
                    val targetChapter = snapshot?.chapterIndex ?: state.positionChapter
                    val targetOffset = snapshot?.page?.startOffset ?: state.positionOffset
                    audiobookController.togglePanel(content, targetChapter, targetOffset)
                },
                audiobookActive = audiobookState.panelVisible ||
                    audiobookState.isPlaying ||
                    audiobookState.isPaused,
                bottomInset = stableNavBarBottom,
            )
        }

        // 顶栏 / 底栏的纯色背景延伸到状态栏 / 导航栏区域，与栏体拼接成一整块，消除系统栏处的割裂
        AnimatedVisibility(
            visible = chromeVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.background.copy(alpha = 0.97f)),
            )
        }
        AnimatedVisibility(
            visible = chromeVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.background.copy(alpha = 0.97f))
                    .padding(bottom = stableNavBarBottom),
            )
        }
    }

        // 听书面板展开时，在阅读器区域铺一层透明点击捕获层（位于阅读器之上、面板之下）：
        // 点面板外的正文任意区域直接收起为胶囊，不必非点右上角收起按钮，行为对齐 BottomSheet scrim；
        // 同时消费本次点击，避免误触翻页 / 唤出顶底栏。面板在该层之后绘制，其按钮、滑块照常响应。
        if (audiobookState.panelVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = audiobookController::hidePanel,
                    ),
            )
        }

        // 听书控制卡片：面板打开时顶栏 / 底栏已整体收起，卡片以 bottom sheet 形态直接居底；
        // 横向避开导航栏侧边 inset，底部安全区间距由 Panel 内部用 stableNavBarBottom 补齐。
        AnimatedVisibility(
            visible = audiobookState.panelVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal),
                ),
            enter = slideInVertically(animationSpec = tween(220)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(tween(160)),
        ) {
            AudiobookPanel(
                state = audiobookState,
                onTogglePlay = audiobookController::togglePlay,
                onPrevious = audiobookController::seekPreviousChunk,
                onNext = audiobookController::seekNextChunk,
                onStop = audiobookController::stop,
                onClose = audiobookController::hidePanel,
                onVoiceSelected = audiobookController::setSid,
                onSpeedSelected = audiobookController::setSpeed,
                onToggleVoiceEnabled = audiobookController::toggleVoiceEnabled,
                onPreviewVoice = audiobookController::previewVoice,
                onStopPreview = audiobookController::stopPreview,
                onDownloadModel = audiobookController::downloadModel,
                onCancelModelDownload = audiobookController::cancelModelDownload,
                onSavePronunciationRule = audiobookController::savePronunciationRule,
                onDeletePronunciationRule = audiobookController::deletePronunciationRule,
                onTogglePronunciationRule = audiobookController::setPronunciationRuleEnabled,
                onSetDefaultsMaster = audiobookController::setDefaultsMaster,
                onClearCustomPronunciationRules = audiobookController::clearCustomPronunciationRules,
                onResetPronunciationRules = audiobookController::resetPronunciationRules,
                onImportPronunciationRules = audiobookController::importPronunciationRules,
                exportPronunciationRules = audiobookController::exportPronunciationRules,
                onClearPronunciationNotice = audiobookController::clearPronunciationNotice,
                onEngineSelected = audiobookController::setEngineKind,
                onQwenVoiceSelected = audiobookController::selectQwenVoice,
                onPreviewQwenVoice = audiobookController::previewQwenVoice,
                onDownloadQwen = audiobookController::downloadQwenComponents,
                onCancelQwenDownload = audiobookController::cancelQwenDownload,
                bottomInset = stableNavBarBottom,
                containerColor = theme.surface,
                contentColor = theme.text,
                accentColor = theme.accent,
                onAccentColor = theme.onAccent,
            )
        }

        // 听书会话活动且面板收起时，在页脚行中央显示胶囊（播放/暂停、停止、展开）。
        // 胶囊中心与页码 / 百分比页脚行中心对齐：页脚中心距底 = PageBottomPadding + PageFooterHeight/2。
        // 唤出顶 / 底栏（chromeVisible）时胶囊让位，避免与 ReaderBottomBar 重叠。
        AnimatedVisibility(
            visible = audiobookState.sessionActive &&
                !audiobookState.panelVisible &&
                !chromeVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal),
                ),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140)),
        ) {
            AudiobookCapsule(
                isPlaying = audiobookState.isPlaying,
                isPreparing = audiobookState.isPreparing,
                onTogglePlay = audiobookController::togglePlay,
                onStop = audiobookController::stop,
                onExpand = {
                    audiobookController.showPanel(
                        content = content,
                        chapterIndex = snapshot?.chapterIndex ?: state.positionChapter,
                        charOffset = snapshot?.page?.startOffset ?: state.positionOffset,
                    )
                },
                accentColor = theme.accent,
                onAccentColor = theme.onAccent,
                modifier = Modifier.padding(
                    bottom = PageBottomPadding +
                        PageFooterHeight / 2 -
                        AudiobookCapsuleHeight / 2,
                ),
            )
        }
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

/**
 * 加密 PDF 打开时的密码输入界面。全屏背景与阅读器一致，居中布局避免弹 Dialog 时
 * 先闪一下 ReaderPlaceholder 空白页的割裂感。输入框状态独立于 viewModel，避免错误重试时丢失输入。
 */
@Composable
private fun PasswordEntryScreen(
    theme: ReaderTheme,
    fileName: String,
    wrongPassword: Boolean,
    loading: Boolean,
    onBack: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    BackHandler { onBack() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background),
        contentAlignment = Alignment.Center,
    ) {
        var input by remember { mutableStateOf("") }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .padding(32.dp)
                .width(320.dp),
        ) {
            Text(
                text = "加密 PDF",
                style = TextStyle(color = theme.text, fontSize = 18.sp, fontWeight = FontWeight.Bold),
            )
            Text(
                text = fileName.ifBlank { "需要密码才能打开" },
                style = TextStyle(color = theme.text, fontSize = 14.sp),
                textAlign = TextAlign.Center,
            )
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = wrongPassword,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                label = { Text(text = "请输入密码") },
                supportingText = if (wrongPassword) {
                    { Text(text = "密码不对，再试一次") }
                } else {
                    null
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = theme.accent,
                    focusedLabelColor = theme.accent,
                    cursorColor = theme.accent,
                ),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                    Text(text = "返回", color = theme.text)
                }
                TextButton(
                    onClick = { onSubmit(input) },
                    enabled = !loading && input.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = theme.accent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(text = "打开", color = theme.accent)
                    }
                }
            }
        }
    }
}

internal data class ReaderSnapshot(
    val page: ReaderPage?,
    val chapterIndex: Int,
    val pageIndex: Int,
    val pageCount: Int,
    val chapterTitle: String,
    val percent: Float,
)

/** 听书当前朗读句的高亮区间，偏移相对当前章节原文。 */
private data class AudioHighlight(
    val chapterIndex: Int,
    val start: Int,
    val end: Int,
    val color: Color,
)

private val LocalAudioHighlight = staticCompositionLocalOf<AudioHighlight?> { null }

/**
 * 单个内容块（标题 / 正文 / 图片）的渲染，左右分页与上下连续滚动共用。
 * [isLast] 为 true 时不再追加该块尾部的段间距 / 标题间距：
 * - 左右模式：页内最后一块（页底由裁切处理）；
 * - 上下模式：整章最后一块，或与下一块属于同一段跨页续写（不应在段中插空）。
 */
@Composable
private fun PageBlockContent(
    block: PageBlock,
    isLast: Boolean,
    bodyStyle: TextStyle,
    headingStyle: TextStyle,
    paragraphSpacing: Dp,
    headingSpacing: Dp,
    firstLineIndent: Boolean,
    justifyText: Boolean,
    content: BookContent,
    selectionState: ReaderSelectionState? = null,
    blockIndex: Int = -1,
    selectionHighlight: Color = Color.Transparent,
) {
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
            // 听书当前句高亮：把章节级字符区间换算成块内区间，只给真正相交的文本块下发。
            // 实际由 ReaderSelectableText / ReaderAudioHighlightText 逐字符紧贴字形绘制
            //（与长按选择同一套画法），避免 SpanStyle 背景点亮行距与段间距。
            val audioHighlight = LocalAudioHighlight.current
            var audioLocalStart = -1
            var audioLocalEnd = -1
            if (audioHighlight != null) {
                val localStart = (audioHighlight.start - block.startOffset)
                    .coerceIn(0, block.text.length)
                val localEnd = (audioHighlight.end - block.startOffset)
                    .coerceIn(0, block.text.length)
                if (localEnd > localStart) {
                    audioLocalStart = localStart
                    audioLocalEnd = localEnd
                }
            }
            val audioHighlightColor = audioHighlight?.color ?: Color.Unspecified
            if (selectionState != null) {
                ReaderSelectableText(
                    text = annotated,
                    style = bodyStyle,
                    selectionState = selectionState,
                    blockIndex = blockIndex,
                    highlightColor = selectionHighlight,
                    audioHighlightStart = audioLocalStart,
                    audioHighlightEnd = audioLocalEnd,
                    audioHighlightColor = audioHighlightColor,
                )
            } else {
                ReaderAudioHighlightText(
                    text = annotated,
                    style = bodyStyle,
                    audioHighlightStart = audioLocalStart,
                    audioHighlightEnd = audioLocalEnd,
                    audioHighlightColor = audioHighlightColor,
                )
            }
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

/** 单击检测不消费 DOWN / UP，滚动与横向拖动继续由原有手势处理。 */
internal suspend fun PointerInputScope.detectReaderTapGestures(
    onTap: (Offset) -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial,
        )
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            waitForUpOrCancellation()
        }
        if (up != null && !up.isConsumed) {
            onTap(up.position)
        }
    }
}

/** 上下连续滚动：把整章所有页的块拍平成列表项，附带所属页号用于实时页脚页码。 */
private data class VerticalItem(
    val block: PageBlock,
    val pageIndex: Int,
    val indexInPage: Int,
)

/**
 * 上下（连续滚动）翻页模式：整章分页结果拼接成一个可跟手滚动的 [LazyColumn]。
 *
 * - 内容随手连续滚动，停在哪算哪；
 * - 底部右侧的页码随滚动实时变化（首个可见块所属页）；
 * - 滚动停止时回写首个可见块的精确字符偏移，切回左右模式只跳几行；
 * - 单击上 / 下侧 = 滚一屏，中间 = 切换菜单；
 * - 滚到章首 / 章尾后继续拖拽（overscroll）超过阈值 = 上一章 / 下一章。
 */
@Composable
private fun ReaderVerticalPager(
    pager: ReaderPager,
    chapterIndex: Int,
    listState: LazyListState,
    restoreKey: Int,
    oneScreenPx: Int,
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
    selectionLock: ReaderSelectionLock,
    onSearchSelected: (String) -> Unit,
    onPositionSaved: (chapterIndex: Int, charOffset: Int, userInitiated: Boolean) -> Unit,
    userScrollPending: Boolean,
    onUserScrollIntent: () -> Unit,
    onUserScrollHandled: () -> Unit,
    onGoNextChapter: () -> Unit,
    onGoPrevChapter: () -> Unit,
    onToggleBars: () -> Unit,
    onCollapseBars: () -> Unit,
    barsVisible: Boolean,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val selectionGeneration = selectionLock.generation
    val selectionState = remember(selectionLock, chapterIndex) {
        ReaderSelectionState().also { it.lock = selectionLock }
    }
    LaunchedEffect(selectionGeneration) {
        selectionState.clear()
    }
    DisposableEffect(selectionState) {
        onDispose { selectionState.clear() }
    }

    val pages = remember(pager, chapterIndex) { pager.allPagesOfChapter(chapterIndex) }
    val items = remember(pages) {
        pages.flatMapIndexed { pageIndex, page ->
            page.blocks.mapIndexed { indexInPage, block ->
                VerticalItem(block = block, pageIndex = pageIndex, indexInPage = indexInPage)
            }
        }
    }

    // 滚动停止时回写首个可见块的精确字符偏移（存进度 + 切回左右模式定位）。
    // 仅在发生过真实滚动后才保存，避免初始组合就覆盖位置。
    // userInitiated 只有在「滚动周期开始时存在用户手势意图」且「本周期没有被程序化恢复打断」时才为 true：
    // 听书自动跟随 / 外部跳转触发的 scrollToItem 会自增 restoreSignal，使本次停止不触发听书重定位，防止回路。
    val positionState = rememberUpdatedState(onPositionSaved)
    val userScrollPendingState = rememberUpdatedState(userScrollPending)
    val userScrollHandledState = rememberUpdatedState(onUserScrollHandled)
    var restoreSignal by remember { mutableIntStateOf(0) }
    LaunchedEffect(listState, items) {
        var hasScrolled = false
        var userCycle = false
        var handledRestoreSignal = restoreSignal
        snapshotFlow { listState.isScrollInProgress }
            .collect { inProgress ->
                if (inProgress) {
                    hasScrolled = true
                    // 滚动一开始就消费意图标志：若意图没有成功发起滚动，也不把残留标志留给后续程序化周期。
                    userCycle = userScrollPendingState.value
                    if (userCycle) userScrollHandledState.value()
                } else if (hasScrolled) {
                    hasScrolled = false
                    val contaminatedByRestore = restoreSignal != handledRestoreSignal
                    handledRestoreSignal = restoreSignal
                    val userInitiated = userCycle && !contaminatedByRestore
                    userCycle = false
                    val first = listState.firstVisibleItemIndex
                    items.getOrNull(first)?.let {
                        positionState.value(chapterIndex, it.block.startOffset, userInitiated)
                    }
                }
            }
    }

    // 手指拖动 / 快速滑动开始即标记为用户滚动（fling 的停止晚于手指抬起，不能只靠按压状态判断）。
    val userScrollIntentState = rememberUpdatedState(onUserScrollIntent)
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) userScrollIntentState.value()
        }
    }

    // 外部导航 / 切入垂直模式时，把列表滚到目标偏移所在块。
    // 只受 restoreKey 触发——用户自身滚动停止只更新 positionOffset，不会重新触发，避免与用户滚动打架。
    val targetOffset = pager.currentPage?.startOffset ?: 0
    LaunchedEffect(restoreKey) {
        if (items.isEmpty()) return@LaunchedEffect
        val index = items.indexOfLast { it.block.startOffset <= targetOffset }.coerceAtLeast(0)
        restoreSignal++
        listState.scrollToItem(index)
    }

    // 底部页码随滚动实时变化：首个可见块所属的页即当前页。
    val firstVisibleIndex by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    val visiblePageIndex = items.getOrNull(firstVisibleIndex)?.pageIndex ?: 0
    val pageCount = pages.size
    val bookPercent = if (content.totalChars > 0) {
        val chapterStart = content.chapters.getOrNull(chapterIndex)?.startChar ?: 0
        val visibleOffset = items.getOrNull(firstVisibleIndex)?.block?.startOffset ?: 0
        ((chapterStart + visibleOffset).toFloat() / content.totalChars).coerceIn(0f, 1f)
    } else {
        0f
    }

    // 章首 / 章尾 overscroll 翻章：列表自身消费不掉的滚动手势（到达边界）累计超过阈值后翻章。
    val nextChapterState = rememberUpdatedState(onGoNextChapter)
    val prevChapterState = rememberUpdatedState(onGoPrevChapter)
    val collapseBarsState = rememberUpdatedState(onCollapseBars)
    val overscrollConnection = remember {
        val threshold = with(density) { 40.dp.toPx() }
        object : NestedScrollConnection {
            private var accumulated = 0f

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source == NestedScrollSource.UserInput &&
                    (consumed.y != 0f || available.y != 0f)
                ) {
                    // 真实的用户滚动（含边界 overscroll）直接收起上下栏，不中断本次滚动 / 翻章。
                    collapseBarsState.value()
                }
                if (source != NestedScrollSource.UserInput || available.y == 0f) {
                    // 列表正常消费（非边界）时清零累计，避免跨段落残留。
                    if (available.y == 0f) accumulated = 0f
                    return Offset.Zero
                }
                accumulated += available.y
                val abs = if (accumulated >= 0) accumulated else -accumulated
                if (abs >= threshold) {
                    // available.y > 0：章首向下拖 → 上一章；< 0：章尾向上拖 → 下一章。
                    if (accumulated > 0) prevChapterState.value() else nextChapterState.value()
                    accumulated = 0f
                }
                return Offset.Zero
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(Modifier.readerSelectionGestures(selectionState))
            .pointerInput(oneScreenPx, barsVisible, selectionLock.active) {
                if (selectionLock.active) return@pointerInput
                detectReaderTapGestures { offset ->
                    // 上下栏展开时，点正文任意位置先收起菜单，不触发滚动。
                    if (barsVisible) {
                        onToggleBars()
                        return@detectReaderTapGestures
                    }
                    val height = size.height.toFloat()
                    when {
                        offset.y < height * 0.30f -> {
                            onUserScrollIntent()
                            scope.launch { listState.animateScrollBy(-oneScreenPx.toFloat()) }
                        }

                        offset.y > height * 0.70f -> {
                            onUserScrollIntent()
                            scope.launch { listState.animateScrollBy(oneScreenPx.toFloat()) }
                        }

                        else -> onToggleBars()
                    }
                }
            },
    ) {
        LazyColumn(
            state = listState,
            userScrollEnabled = !selectionLock.active,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(overscrollConnection)
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = PageTopPadding + PageContentVerticalGap,
                    bottom = PageBottomPadding + PageFooterHeight + PageContentVerticalGap,
                ),
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> "${item.pageIndex}-${item.indexInPage}" },
            ) { index, item ->
                // 同一段跨页续写（两块 Text 共享段落起始偏移）之间不插段间距，保持连贯。
                val next = items.getOrNull(index + 1)
                val continuation = next != null &&
                    item.block is PageBlock.Text &&
                    next.block is PageBlock.Text &&
                    item.block.startOffset == next.block.startOffset
                val isLast = index == items.lastIndex || continuation
                PageBlockContent(
                    block = item.block,
                    isLast = isLast,
                    bodyStyle = bodyStyle,
                    headingStyle = headingStyle,
                    paragraphSpacing = paragraphSpacing,
                    headingSpacing = headingSpacing,
                    firstLineIndent = firstLineIndent,
                    justifyText = justifyText,
                    content = content,
                    selectionState = if (item.block is PageBlock.Text) selectionState else null,
                    blockIndex = index,
                    selectionHighlight = theme.text.copy(alpha = 0.25f),
                )
            }
        }

        if (showChapterTitle || showTimeBattery) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp)
                    .height(PageTopPadding - 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showChapterTitle) {
                    // 页眉左侧章节名最多只能延伸到右侧时间/电量左侧 24dp 处，
                    // 给右侧区域预留：时间(约 28dp) + 电池 + 百分比 ≈ 56dp，再加 24dp 间距。
                    Text(
                        text = pager.chapterTitle,
                        style = TextStyle(
                            color = theme.secondaryText.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.width(24.dp))
                ReaderSystemStatus(
                    enabled = showTimeBattery,
                    color = theme.secondaryText.copy(alpha = 0.75f),
                )
            }
        }

        ReaderSelectionOverlay(
            state = selectionState,
            theme = theme,
            onSearchSelected = onSearchSelected,
        )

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
                text = "${visiblePageIndex + 1} / $pageCount",
                style = TextStyle(color = theme.secondaryText.copy(alpha = 0.75f), fontSize = 11.sp),
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
                if (pageCount > 0) {
                    Text(
                        text = "${(bookPercent * 100).roundToInt()}%",
                        style = TextStyle(color = theme.secondaryText.copy(alpha = 0.75f), fontSize = 11.sp),
                        maxLines = 1,
                        textAlign = TextAlign.End,
                    )
                }
        }
    }
}

/** 覆盖翻页的拖动方向：Next=下一页（上层从右滑入），Prev=上一页（上层从左滑入）。 */
private enum class CoverDragDir { Next, Prev }

/**
 * 覆盖翻页的共享几何状态。翻页纸张 / 阴影被限制在 safeDrawing 容器内，高度无法溢出到导航栏，
 * 因此把绘制所需的几何（容器宽、上层水平偏移、纸张全屏高度、是否在翻页）提升到根级，
 * 由根级全屏层 [CoverFlipShadowOverlay] 绘制阴影——根级坐标原点即屏幕 (0,0)，高度直接用全屏，
 * 必然能延伸到屏幕最底端（状态栏 / 导航栏后）。
 */
private class CoverFlipState {
    var containerWidth by mutableFloatStateOf(0f)
    var topOffsetX by mutableFloatStateOf(0f)
    var paperFullHeightPx by mutableFloatStateOf(0f)
    var isFlipping by mutableStateOf(false)
}

/**
 * 跟手的覆盖翻页：下层始终静止显示当前页，上层是相邻页的预览，跟随手指水平移动，
 * 后缘带投影（纸张盖上来的层次感）。松手超过半屏则完成翻页，否则回弹；点击两侧
 * 也播放一次覆盖动画再翻页。
 *
 * 关键：上层内容来自 [ReaderPager.peekNext] / [peekPrevious]，**不**改变 pager 的真实位置，
 * 只有松手确认后才回调 [onTurnNext] / [onTurnPrevious] 切换状态，避免拖动中途误写进度。
 */
@Composable
private fun CoverPageReader(
    current: ReaderSnapshot,
    pager: ReaderPager,
    // 根 Box 实测的真实全屏高度（px），用于让翻页纸张 / 阴影铺满整个屏幕（含状态栏、导航栏后）。
    screenHeightPx: Float,
    // 共享翻页几何：同步到根级，供根级全屏层绘制阴影以突破 safeDrawing 高度限制。
    flipState: CoverFlipState,
    onTurnNext: () -> Unit,
    onTurnPrevious: () -> Unit,
    onToggleBars: () -> Unit,
    onCollapseBars: () -> Unit,
    barsVisible: Boolean,
    oneHandMode: Boolean,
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
    selectionLock: ReaderSelectionLock,
    onSearchSelected: (String) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()

    // 容器宽度（px）：上层初始偏移与翻页阈值都基于它。
    var containerWidth by remember { mutableFloatStateOf(0f) }
    // 拖动累计偏移：向左拖为负（下一页），向右拖为正（上一页）。
    var dragAmount by remember { mutableFloatStateOf(0f) }
    // 当前覆盖层方向；null 表示没有上层。
    var dragDir by remember { mutableStateOf<CoverDragDir?>(null) }
    // 上层预览页；null 表示该方向已到边界（无可翻页）。
    var peeked by remember { mutableStateOf<PeekedPage?>(null) }
    // 松手 / 点击后的 settle 动画句柄，新一次拖动开始时取消。
    var settleJob by remember { mutableStateOf<Job?>(null) }

    // 容器高度（px）：根 Box onGloballyPositioned 回调，仅作首帧 screenHeightPx 未到位时的回退兜底。
    var containerHeight by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    // 翻页纸张纵向突破 safeDrawing：根容器在 safeDrawing 区（顶部已被推下状态栏高度），
    // 背景 / 阴影向上偏移到屏幕顶、向下用全屏高度铺满到屏幕底，实现沉浸。
    // 顶部偏移用 safeDrawing.getTop（可靠）；总高度用父级根 Box 实测的 screenHeightPx（= 真实全屏像素），
    // 不依赖 getBottom（部分手势导航设备上返回 0，会导致底部差一截）。
    val statusBarInsetPx = WindowInsets.safeDrawing.getTop(density).toFloat()
    val paperFullHeightPx = screenHeightPx.takeIf { it > 0f }
        ?: (containerHeight + statusBarInsetPx + WindowInsets.safeDrawing.getBottom(density))
    val paperOffsetY = -statusBarInsetPx

    val peekSnapshot = peeked?.let {
        ReaderSnapshot(
            page = it.page,
            chapterIndex = it.page.chapterIndex,
            pageIndex = it.pageIndex,
            pageCount = it.pageCount,
            chapterTitle = it.chapterTitle,
            percent = it.percent,
        )
    }

    // 上层偏移：Next(左滑)上层=当前页向左滑出，offset=dragAmount(0→-W)；
    // Prev(右滑)上层=上一页从屏幕左外滑入覆盖，offset=-containerWidth+dragAmount(-W→0)；静止为 0。
    val topOffsetX = when (dragDir) {
        null -> 0f
        CoverDragDir.Next -> dragAmount
        CoverDragDir.Prev -> -containerWidth + dragAmount
    }
    // 把翻页几何同步到根级共享状态，供根级全屏层 [CoverFlipShadowOverlay] 绘制阴影
    // （根级坐标原点即屏幕 (0,0)，阴影可铺满到屏幕最底端，突破 safeDrawing 高度限制）。
    SideEffect {
        flipState.containerWidth = containerWidth
        flipState.topOffsetX = topOffsetX
        flipState.paperFullHeightPx = paperFullHeightPx
        flipState.isFlipping = dragDir != null
    }
    // 下层(静止、被盖住的一页)：Next 时是下一页，Prev 时是当前页；静止时无下层。
    val lowerSnapshot = when (dragDir) {
        null -> null
        CoverDragDir.Next -> peekSnapshot
        CoverDragDir.Prev -> current
    }
    // 上层(跟随手指移动的一页)：Prev 时是上一页(滑入覆盖)，其余是当前页。
    val upperSnapshot = if (dragDir == CoverDragDir.Prev) peekSnapshot else current

    /** 播放覆盖动画：当前页上层滑出屏幕、露出下层目标页，完成后回调翻页；边界无页时直接回调。 */
    fun playCoverTurn(dir: CoverDragDir, onDone: () -> Unit) {
        if (settleJob?.isActive == true) return
        val page = if (dir == CoverDragDir.Next) pager.peekNext() else pager.peekPrevious()
        if (page == null) {
            onDone()
            return
        }
        peeked = page
        dragDir = dir
        dragAmount = 0f
        val target = if (dir == CoverDragDir.Next) -containerWidth else containerWidth
        settleJob = coroutineScope.launch {
            animate(initialValue = 0f, targetValue = target, animationSpec = tween(240)) { value, _ ->
                dragAmount = value
            }
            onDone()
            dragAmount = 0f
            dragDir = null
            peeked = null
            settleJob = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged {
                containerWidth = it.width.toFloat()
                containerHeight = it.height.toFloat()
            }
            .pointerInput(pager, oneHandMode, barsVisible, selectionLock.active) {
                if (selectionLock.active) return@pointerInput
                detectReaderTapGestures { tapOffset ->
                    if (settleJob?.isActive == true) return@detectReaderTapGestures
                    // 上下栏展开时，点正文任意位置先收起菜单，不触发左右翻页。
                    if (barsVisible) {
                        onToggleBars()
                        return@detectReaderTapGestures
                    }
                    val width = size.width.toFloat()
                    when {
                        tapOffset.x < width * 0.28f ->
                            if (oneHandMode) playCoverTurn(CoverDragDir.Next, onTurnNext)
                            else playCoverTurn(CoverDragDir.Prev, onTurnPrevious)
                        tapOffset.x > width * 0.72f -> playCoverTurn(CoverDragDir.Next, onTurnNext)
                        else -> onToggleBars()
                    }
                }
            }
            .pointerInput(pager, selectionLock.active) {
                if (selectionLock.active) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        settleJob?.cancel()
                        settleJob = null
                        dragAmount = 0f
                        dragDir = null
                        peeked = null
                        // 滑动开始即收起上下栏；false 是幂等赋值，也不会重启手势检测器。
                        onCollapseBars()
                    },
                    onDragCancel = {
                        val dir = dragDir
                        if (dir != null && peeked != null) {
                            settleJob = coroutineScope.launch {
                                animate(dragAmount, 0f, animationSpec = tween(180)) { v, _ -> dragAmount = v }
                                dragAmount = 0f
                                dragDir = null
                                peeked = null
                                settleJob = null
                            }
                        } else {
                            dragAmount = 0f
                            dragDir = null
                            peeked = null
                        }
                    },
                    onHorizontalDrag = { change, drag ->
                        change.consume()
                        if (dragDir == null) {
                            // 第一次拖动确定方向：向左拖→下一页，向右拖→上一页。
                            val dir = if (drag < 0) CoverDragDir.Next else CoverDragDir.Prev
                            val page = if (dir == CoverDragDir.Next) pager.peekNext() else pager.peekPrevious()
                            if (page == null) return@detectHorizontalDragGestures
                            peeked = page
                            dragDir = dir
                        }
                        dragAmount += drag
                    },
                    onDragEnd = {
                        val dir = dragDir
                        if (dir == null || peeked == null) {
                            dragAmount = 0f
                            return@detectHorizontalDragGestures
                        }
                        // 与 SLIDE 平移模式一致：累计滑动超过 40dp 即判定翻页。
                        // density 在 Composable 上下文取好，这里闭包引用即可（onDragEnd 非 @Composable，不能再调 LocalDensity.current）。
                        val threshold = with(density) { 40.dp.toPx() }
                        val willTurn = when (dir) {
                            CoverDragDir.Next -> dragAmount < -threshold
                            CoverDragDir.Prev -> dragAmount > threshold
                        }
                        val target = if (willTurn) {
                            if (dir == CoverDragDir.Next) -containerWidth else containerWidth
                        } else {
                            0f
                        }
                        settleJob = coroutineScope.launch {
                            animate(dragAmount, target, animationSpec = tween(200)) { v, _ -> dragAmount = v }
                            if (willTurn) {
                                if (dir == CoverDragDir.Next) onTurnNext() else onTurnPrevious()
                            }
                            dragAmount = 0f
                            dragDir = null
                            peeked = null
                            settleJob = null
                        }
                    },
                )
            },
    ) {
        // 下层：被盖住的静止页（Next=下一页，Prev=当前页），仅在拖动/动画中渲染。
        if (lowerSnapshot != null) {
            ReaderPageLayout(
                snapshot = lowerSnapshot,
                content = content,
                theme = theme,
                bodyStyle = bodyStyle,
                headingStyle = headingStyle,
                paragraphSpacing = paragraphSpacing,
                headingSpacing = headingSpacing,
                horizontalPadding = horizontalPadding,
                firstLineIndent = firstLineIndent,
                justifyText = justifyText,
                showChapterTitle = showChapterTitle,
                showTimeBattery = showTimeBattery,
                // 下层预览页同样绘制页脚，翻页过程中也能看到目标页的页码 / 时间电量。
                showFooter = true,
                selectionEnabled = false,
            )
        }

        // 阴影改由根级全屏层 [CoverFlipShadowOverlay] 绘制（见 ReaderContent 根 Box）：
        // 本容器在 safeDrawing 区内，高度无法溢出到导航栏；提到根级后坐标原点即屏幕 (0,0)、
        // 高度取全屏，阴影才能从屏幕顶连续延伸到屏幕底。

        // 上层：跟随手指移动的一页（Next=当前页滑出，Prev=上一页滑入）。
        // 不透明底色纵向突破 safeDrawing，延伸到屏幕顶/底（状态栏/导航栏后）实现沉浸；
        // 文字仍在 safeDrawing 原位，避让状态栏与导航栏图标。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(topOffsetX.roundToInt(), 0) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, paperOffsetY.roundToInt()) }
                    .requiredHeight(with(density) { paperFullHeightPx.toDp() })
                    .background(theme.background),
            )
            ReaderPageLayout(
                snapshot = upperSnapshot,
                content = content,
                theme = theme,
                bodyStyle = bodyStyle,
                headingStyle = headingStyle,
                paragraphSpacing = paragraphSpacing,
                headingSpacing = headingSpacing,
                horizontalPadding = horizontalPadding,
                firstLineIndent = firstLineIndent,
                justifyText = justifyText,
                showChapterTitle = showChapterTitle,
                showTimeBattery = showTimeBattery,
                selectionLock = selectionLock,
                selectionEnabled = dragDir == null,
            )
        }
    }
}

/**
 * 覆盖翻页的边缘投影：一条垂直渐变带，模拟上层纸边缘投在下层页面上的阴影。
 * 调用方通过 modifier 把它定位到两层交界处（左缘贴交界）；深色在左（贴交界）、向右渐淡到下层。
 */
@Composable
private fun CoverPageEdgeShadow(
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    if (alpha <= 0f) return
    val shadowColor = Color.Black.copy(alpha = alpha)
    Box(
        modifier.drawWithCache {
            // 左深右淡：深色贴交界（上层右边缘），向右渐淡投到露出的下层上。
            val brush = Brush.horizontalGradient(listOf(shadowColor, Color.Transparent))
            onDrawBehind { drawRect(brush) }
        },
    )
}

/**
 * 根级全屏层绘制的覆盖翻页阴影。放在根 Box（全屏）里，坐标原点即屏幕 (0,0)，
 * 高度直接取 [CoverFlipState.paperFullHeightPx]（全屏高度），因此阴影从屏幕顶连续延伸到屏幕底，
 * 突破 safeDrawing 容器无法溢出到导航栏的限制。位置钉在上层右边缘（topOffsetX + containerWidth）。
 */
@Composable
private fun CoverFlipShadowOverlay(state: CoverFlipState) {
    if (!state.isFlipping) return
    val density = LocalDensity.current
    CoverPageEdgeShadow(
        alpha = 0.28f,
        modifier = Modifier
            .width(28.dp)
            .requiredHeight(with(density) { state.paperFullHeightPx.toDp() })
            .offset {
                IntOffset(
                    (state.topOffsetX + state.containerWidth).roundToInt(),
                    0,
                )
            },
    )
}

@Composable
internal fun ReaderPageLayout(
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
    // 是否绘制底部页脚（全书进度 / 时间电量）。覆盖翻页时下层是被盖住的预览页，关掉页脚避免与上层重叠出现两个时间。
    showFooter: Boolean = true,
    selectionLock: ReaderSelectionLock? = null,
    selectionEnabled: Boolean = true,
    onSearchSelected: (String) -> Unit = {},
) {
    val selectionGeneration = selectionLock?.generation ?: 0
    val selectionState = remember(
        selectionLock,
        snapshot?.chapterIndex,
        snapshot?.pageIndex,
    ) {
        ReaderSelectionState().also { it.lock = selectionLock }
    }
    LaunchedEffect(selectionGeneration) {
        selectionState.clear()
    }
    DisposableEffect(selectionState) {
        onDispose { selectionState.clear() }
    }
    val selectionModifier = if (selectionLock != null && selectionEnabled) {
        Modifier.readerSelectionGestures(selectionState)
    } else {
        Modifier
    }
    Box(modifier = Modifier.fillMaxSize().then(selectionModifier)) {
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
                PageBlockContent(
                    block = block,
                    isLast = index == pageBlocks.lastIndex,
                    bodyStyle = bodyStyle,
                    headingStyle = headingStyle,
                    paragraphSpacing = paragraphSpacing,
                    headingSpacing = headingSpacing,
                    firstLineIndent = firstLineIndent,
                    justifyText = justifyText,
                    content = content,
                    selectionState = if (selectionLock != null && selectionEnabled && block is PageBlock.Text) selectionState else null,
                    blockIndex = if (block is PageBlock.Text) index else -1,
                    selectionHighlight = theme.text.copy(alpha = 0.25f),
                )
            }
        }

        if (snapshot != null) {
            if (showChapterTitle || showTimeBattery) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp)
                        .height(PageTopPadding - 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showChapterTitle) {
                        Text(
                            text = snapshot.chapterTitle,
                            style = TextStyle(
                                color = theme.secondaryText.copy(alpha = 0.8f),
                                fontSize = 11.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(modifier = Modifier.width(24.dp))
                    ReaderSystemStatus(
                        enabled = showTimeBattery,
                        color = theme.secondaryText.copy(alpha = 0.75f),
                    )
                }
            }

            if (showFooter) {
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
                    if (snapshot.pageCount > 0) {
                        Text(
                            text = "${(snapshot.percent * 100).roundToInt()}%",
                            style = TextStyle(color = theme.secondaryText.copy(alpha = 0.75f), fontSize = 11.sp),
                            maxLines = 1,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }

        if (selectionLock != null && selectionEnabled) {
            ReaderSelectionOverlay(
                state = selectionState,
                theme = theme,
                onSearchSelected = onSearchSelected,
            )
        }
    }
}

/** 页眉右侧的时间与电量，每 30 秒刷新；电池内部填充随系统电量变化。 */
@Composable
private fun ReaderSystemStatus(
    enabled: Boolean,
    color: Color,
) {
    if (!enabled) return
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(Unit) {
        val battery = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        while (true) {
            time = formatter.format(Date())
            batteryPercent = runCatching {
                battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrNull() ?: -1
            delay(30_000L)
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = time,
            style = TextStyle(color = color, fontSize = 11.sp),
            maxLines = 1,
        )
        Spacer(modifier = Modifier.width(4.dp))
        if (batteryPercent >= 0) {
            BatteryIcon(
                percent = batteryPercent,
                color = color,
                modifier = Modifier.size(width = 15.dp, height = 9.dp),
            )
            Text(
                text = "$batteryPercent%",
                style = TextStyle(color = color, fontSize = 11.sp),
                maxLines = 1,
            )
        }
    }
}

/** 小号电池轮廓，内部按 [percent] 从左向右填充。 */
@Composable
private fun BatteryIcon(
    percent: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val bodyRight = size.width * 0.86f
        val bodySize = Size(bodyRight, size.height)
        val strokeWidth = size.height * 0.12f
        val radius = CornerRadius(size.height * 0.22f)
        drawRoundRect(
            color = color,
            topLeft = Offset.Zero,
            size = bodySize,
            cornerRadius = radius,
            style = Stroke(width = strokeWidth),
        )

        val fillFraction = percent.coerceIn(0, 100) / 100f
        val horizontalInset = size.height * 0.22f
        val verticalInset = size.height * 0.22f
        val fillWidth = (bodyRight - horizontalInset * 2) * fillFraction
        if (fillWidth > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset(horizontalInset, verticalInset),
                size = Size(fillWidth, size.height - verticalInset * 2),
                cornerRadius = CornerRadius(size.height * 0.1f),
            )
        }

        val capWidth = size.width - bodyRight
        val capHeight = size.height * 0.42f
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyRight, (size.height - capHeight) / 2f),
            size = Size(capWidth, capHeight),
            cornerRadius = CornerRadius(capWidth * 0.3f),
        )
    }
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

/** 阅读页底部导航 / 手势条：直接切换系统 UI 可见性，避免延迟淡入淡出。 */
private fun android.view.Window.setReaderNavigationBarsHidden(hidden: Boolean) {
    decorView.systemUiVisibility = if (hidden) {
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    } else {
        View.SYSTEM_UI_FLAG_VISIBLE
    }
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
                .statusBarsPadding()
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
    onAudiobook: () -> Unit,
    audiobookActive: Boolean,
    bottomInset: Dp,
) {
    val isChapterProgress = progressScope == ReaderProgressScope.CHAPTER
    val chapterProgress = if (pageCount > 1) pageIndex.toFloat() / (pageCount - 1) else 0f
    val snapProgress: (Float) -> Float = { value ->
        val coerced = value.coerceIn(0f, 1f)
        if (isChapterProgress) {
            if (pageCount <= 1) {
                0f
            } else {
                val targetPage = (coerced * (pageCount - 1)).roundToInt()
                targetPage.toFloat() / (pageCount - 1)
            }
        } else {
            // 全文模式每 1% 一个停点：0% 到 100% 共 101 个位置。
            (coerced * 100f).roundToInt() / 100f
        }
    }
    var sliderValue by remember(progressScope) {
        mutableFloatStateOf(snapProgress(if (isChapterProgress) chapterProgress else percent))
    }
    var isDragging by remember { mutableStateOf(false) }
    var bubbleHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    LaunchedEffect(progressScope, percent, chapterProgress, pageCount) {
        sliderValue = snapProgress(if (isChapterProgress) chapterProgress else percent)
    }
    val bubbleText = if (isChapterProgress) {
        val currentPage = if (pageCount > 0) {
            ((sliderValue * (pageCount - 1)).roundToInt() + 1).coerceIn(1, pageCount)
        } else {
            0
        }
        "$currentPage / $pageCount"
    } else {
        "${(sliderValue * 100).roundToInt()}%"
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
                .padding(bottom = bottomInset)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                IconButton(
                    onClick = onPreviousChapter,
                    enabled = hasPreviousChapter,
                    modifier = Modifier.offset(x = (-8).dp),
                ) {
                    Icon(
                        imageVector = NextIcons.ChevronLeft,
                        contentDescription = stringResource(R.string.reader_previous_chapter),
                        tint = theme.text.copy(alpha = if (hasPreviousChapter) 1f else 0.35f),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Slider(
                        value = sliderValue,
                        onValueChange = {
                            isDragging = true
                            sliderValue = snapProgress(it)
                        },
                        onValueChangeFinished = {
                            val targetValue = sliderValue
                            isDragging = false
                            if (isChapterProgress) {
                                onSeekChapter(targetValue)
                            } else {
                                onSeekBook(targetValue)
                            }
                        },
                        valueRange = 0f..1f,
                        // 不显示 steps 对应的刻度点；吸附由 snapProgress 手动完成。
                        steps = 0,
                        colors = SliderDefaults.colors(
                            thumbColor = theme.accent,
                            activeTrackColor = theme.accent,
                            inactiveTrackColor = theme.secondaryText.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                IconButton(
                    onClick = onNextChapter,
                    enabled = hasNextChapter,
                    modifier = Modifier.offset(x = 8.dp),
                ) {
                    Icon(
                        imageVector = NextIcons.ChevronRight,
                        contentDescription = stringResource(R.string.reader_next_chapter),
                        tint = theme.text.copy(alpha = if (hasNextChapter) 1f else 0.35f),
                    )
                }
                }
                if (isDragging) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset {
                                IntOffset(
                                    x = 0,
                                    y = -bubbleHeightPx - with(density) { 20.dp.roundToPx() },
                                )
                            }
                            .onSizeChanged { bubbleHeightPx = it.height }
                            .background(
                                color = Color.Black.copy(alpha = 0.7f),
                                shape = CircleShape,
                            )
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = bubbleText,
                            style = TextStyle(
                                color = Color.White,
                                fontSize = 14.sp,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val chapterButtonContentColor = IconButtonDefaults.iconButtonColors().contentColor
                val functionButtonColors = ButtonDefaults.textButtonColors(
                    contentColor = chapterButtonContentColor,
                )
                TextButton(
                    onClick = onToc,
                    modifier = Modifier.weight(1f),
                    colors = functionButtonColors,
                ) {
                    Icon(
                        imageVector = NextIcons.Toc,
                        contentDescription = null,
                        tint = theme.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.reader_toc), color = theme.text)
                }
                TextButton(
                    onClick = onSettings,
                    modifier = Modifier.weight(1f),
                    colors = functionButtonColors,
                ) {
                    Icon(
                        imageVector = NextIcons.Settings,
                        contentDescription = null,
                        tint = theme.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.reader_settings), color = theme.text)
                }
                TextButton(
                    onClick = onAudiobook,
                    modifier = Modifier.weight(1f),
                    colors = functionButtonColors,
                ) {
                    Icon(
                        imageVector = NextIcons.Headset,
                        contentDescription = null,
                        tint = if (audiobookActive) theme.accent else theme.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "听书",
                        color = if (audiobookActive) theme.accent else theme.text,
                    )
                }
            }
        }
    }
}

internal val PageTopPadding = 38.dp
internal val PageBottomPadding = 30.dp
internal val PageFooterHeight = 22.dp
// 正文与页头 / 页脚之间的呼吸间距（正文渲染区域上下各内缩这么多）。
internal val PageContentVerticalGap = 8.dp

// 听书翻页重定位去重窗口：同章节同偏移在此窗口内的重复请求只执行一次。
private const val RELOCATE_DEDUP_WINDOW_MS = 1_000L
