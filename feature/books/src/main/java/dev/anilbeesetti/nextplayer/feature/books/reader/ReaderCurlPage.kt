package dev.anilbeesetti.nextplayer.feature.books.reader

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 仿真翻页方向。PREV 是 NEXT 的倒放：运动纸页为上一页，进度从 1 回到 0。 */
private enum class CurlDirection { NEXT, PREV }

/**
 * 跟手的仿真翻页。
 *
 * 布局骨架与 COVER 完全一致：整个组件位于 safeDrawing 容器内，静止页 / 下层页 / 运动纸页的
 * 文字全部是普通流中的 [ReaderPageLayout]（fillMaxSize，约束相同），因此翻页挂载瞬间文字
 * 不会发生任何位移。只有纸张的绘制路径与不透明底色向状态栏、导航栏区域延伸，实现沉浸。
 *
 * 卷曲几何直接在容器坐标系中计算：容器原点是 safe 区左上角，屏幕物理顶 / 底分别对应
 * y = -statusBarInset 与 y = paperBottom，折角锚这两个位置，所以折痕和阴影可以贯穿系统栏。
 *
 * 往回翻时交换两层内容，并把同一几何的进度倒放：下层始终是当前页，运动纸页是上一页，
 * 从「已翻到左侧」的状态逐渐展开并盖住当前页。
 */
@Composable
internal fun CurlPageReader(
    current: ReaderSnapshot,
    pager: ReaderPager,
    // 根 Box 实测的真实全屏高度（px），用于让纸张底色铺满整个屏幕（含状态栏、导航栏后）。
    screenHeightPx: Float,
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
    val scope = rememberCoroutineScope()

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // 容器在窗口中的真实 y；首帧尚未测量时用 safeDrawing 顶部 inset 兜底。
    var containerTopPx by remember { mutableStateOf<Float?>(null) }
    var direction by remember { mutableStateOf<CurlDirection?>(null) }
    var peeked by remember { mutableStateOf<PeekedPage?>(null) }
    // 0 = 纸页完整盖住屏幕；1 = 纸页完全翻到左侧、下层页完整露出。
    var progress by remember { mutableFloatStateOf(0f) }
    var cornerY by remember { mutableFloatStateOf(0f) }
    var freeY by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    // settle 动画开始时如果决定翻页，先把翻页回调存这里。动画被 cancel 时，
    // 新的手势 onDragStart 会先调用它让 pager 真正翻页，否则下一次 peekFor 还是同一页。
    var pendingTurn by remember { mutableStateOf<(() -> Unit)?>(null) }

    val density = LocalDensity.current
    // 容器（safeDrawing 区）尺寸：手势区域、点击中点判断、纸张排版都用它。
    val width = viewSize.width.toFloat()
    val height = viewSize.height.toFloat()
    val shadowBandPx = with(density) { 34.dp.toPx() }

    // 顶部逃逸量优先取容器实测 windowY（祖先可能已部分消费 inset，实测最可靠），
    // 未测量时回退 safeDrawing 顶部 inset。纸张总高取根级实测物理屏高。
    val fallbackTopPx = WindowInsets.safeDrawing.getTop(density).toFloat()
    val topEscapePx = containerTopPx ?: fallbackTopPx
    val fullHeightPx = screenHeightPx.takeIf { it > 0f }
        ?: (height + topEscapePx + WindowInsets.safeDrawing.getBottom(density))
    val paperTop = -topEscapePx
    val paperBottom = paperTop + fullHeightPx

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

    // 静止页 / 下层页：safe 区普通流，与 COVER 的文字层完全同构，天然避让系统栏。
    val safePage: @Composable (ReaderSnapshot, Boolean, Boolean) -> Unit = { snapshot, footer, selectionEnabled ->
        ReaderPageLayout(
            snapshot = snapshot,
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
            showFooter = footer,
            selectionLock = selectionLock,
            selectionEnabled = selectionEnabled,
            onSearchSelected = onSearchSelected,
        )
    }

    // 动画起点 / 几何尚未建立时的完整纸页：直接复用 COVER 上层结构——
    // 底色盒向屏幕顶 / 底逃逸，文字仍是原位的普通流 ReaderPageLayout。
    val flatPaper: @Composable (ReaderSnapshot) -> Unit = { snapshot ->
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, paperTop.roundToInt()) }
                    .requiredHeight(with(density) { fullHeightPx.toDp() })
                    .background(theme.background),
            )
            ReaderPageLayout(
                snapshot = snapshot,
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
                selectionEnabled = false,
                onSearchSelected = onSearchSelected,
            )
        }
    }

    // 页角轨迹与折痕几何使用容器坐标，但矩形上下边延伸到屏幕物理顶 / 底。
    val freeX = width * (1f - 3f * progress)
    val geometry = remember(width, paperTop, paperBottom, cornerY, freeX, freeY, shadowBandPx) {
        if (width > 0f && paperBottom > paperTop) {
            buildCurlGeometry(
                width = width,
                top = paperTop,
                bottom = paperBottom,
                corner = Offset(width, cornerY),
                free = Offset(freeX, freeY),
                shadowBand = shadowBandPx,
            )
        } else {
            null
        }
    }

    fun clearDrag() {
        direction = null
        peeked = null
        progress = 0f
        cornerY = 0f
        freeY = 0f
    }

    fun peekFor(dir: CurlDirection): PeekedPage? =
        if (dir == CurlDirection.NEXT) pager.peekNext() else pager.peekPrevious()

    fun settle(targetProgress: Float, willTurn: Boolean, dir: CurlDirection) {
        if (peeked == null) {
            clearDrag()
            return
        }
        val start = progress
        val turn = if (willTurn) {
            if (dir == CurlDirection.NEXT) onTurnNext else onTurnPrevious
        } else {
            null
        }
        settleJob?.cancel()
        // 同步登记，不能等 launch 的协程体执行，否则极快的第二次点击可能来不及结算。
        pendingTurn = turn
        settleJob = scope.launch {
            val job = coroutineContext[Job]
            try {
                animate(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = if (willTurn) 560 else 420),
                ) { fraction, _ ->
                    progress = start + (targetProgress - start) * fraction
                }
                // 只有动画正常跑完才清理拖拽状态；被 cancel 时跳过，
                // 避免 finally 在下一个挂起点执行 clearDrag 覆盖新的手势状态。
                clearDrag()
                turn?.invoke()
            } finally {
                // 旧动画的延迟清理不能清掉新动画的 Job 和待翻页回调。
                if (settleJob === job) {
                    settleJob = null
                    pendingTurn = null
                }
            }
        }
    }

    fun playClickTurn(dir: CurlDirection, tapY: Float) {
        if (width <= 0f) return
        // 与再次滑动一致：动画中再次点击时先结算上一次翻页，
        // 再基于 pager 的新位置取相邻页，因此快速连点可以连续翻页。
        pendingTurn?.invoke()
        pendingTurn = null
        settleJob?.cancel()
        settleJob = null
        clearDrag()
        val page = peekFor(dir)
        if (page == null) {
            if (dir == CurlDirection.NEXT) onTurnNext()
            return
        }
        peeked = page
        direction = dir
        // 折角锚屏幕物理上 / 下沿（容器坐标）。
        cornerY = if (tapY < height * 0.5f) paperTop else paperBottom
        freeY = cornerY
        // 往回翻从「上一页已完全翻到左侧」的状态倒放到完整盖住屏幕。
        progress = if (dir == CurlDirection.NEXT) 0f else 1f
        settle(targetProgress = if (dir == CurlDirection.NEXT) 1f else 0f, willTurn = true, dir = dir)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it }
            .onGloballyPositioned { coords ->
                val y = coords.positionInWindow().y
                if (containerTopPx != y) containerTopPx = y
            }
            .pointerInput(pager, oneHandMode, barsVisible, width, height, paperTop, paperBottom, selectionLock.active) {
                if (selectionLock.active) return@pointerInput
                detectReaderTapGestures { tap ->
                    if (barsVisible) {
                        onToggleBars()
                        return@detectReaderTapGestures
                    }
                    when {
                        tap.x < size.width * 0.28f -> {
                            if (oneHandMode) {
                                playClickTurn(CurlDirection.NEXT, tap.y)
                            } else {
                                playClickTurn(CurlDirection.PREV, tap.y)
                            }
                        }

                        tap.x > size.width * 0.72f -> playClickTurn(CurlDirection.NEXT, tap.y)
                        else -> onToggleBars()
                    }
                }
            }
            .pointerInput(pager, width, height, paperTop, paperBottom, selectionLock.active) {
                if (selectionLock.active) return@pointerInput
                var total = Offset.Zero
                var start = Offset.Zero
                var velocityX = 0f
                var lastChangeTime = 0L
                var lastPosition = Offset.Zero

                detectDragGestures(
                    onDragStart = { startOffset ->
                        // 上一次 settle 动画若已决定翻页但尚未执行，先立即执行，
                        // 这样新的 peekFor 才能基于 pager 新状态拿到正确的相邻页。
                        pendingTurn?.invoke()
                        pendingTurn = null
                        settleJob?.cancel()
                        settleJob = null
                        clearDrag()
                        total = Offset.Zero
                        start = startOffset
                        velocityX = 0f
                        lastChangeTime = 0L
                        lastPosition = startOffset
                        // 滑动开始即收起上下栏；不把 barsVisible 放进 pointerInput key，
                        // 避免收栏重组导致正在进行的手势检测器重启。
                        onCollapseBars()
                    },
                    onDragCancel = {
                        pendingTurn?.invoke()
                        pendingTurn = null
                        val dir = direction
                        if (dir != null && peeked != null) {
                            val restore = if (dir == CurlDirection.NEXT) 0f else 1f
                            settle(targetProgress = restore, willTurn = false, dir = dir)
                        } else {
                            clearDrag()
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        total += dragAmount

                        val now = change.uptimeMillis
                        if (lastChangeTime > 0L && now > lastChangeTime) {
                            val dt = (now - lastChangeTime).coerceAtLeast(1L)
                            val instantaneous = (change.position.x - lastPosition.x) / dt * 1000f
                            velocityX = velocityX * 0.55f + instantaneous * 0.45f
                        }
                        lastChangeTime = now
                        lastPosition = change.position

                        var dir = direction
                        if (dir == null && abs(total.x) >= 0.5f) {
                            val candidate = if (total.x < 0f) CurlDirection.NEXT else CurlDirection.PREV
                            val page = peekFor(candidate)
                            if (page != null) {
                                dir = candidate
                                direction = candidate
                                peeked = page
                                cornerY = if (start.y < height * 0.5f) paperTop else paperBottom
                                freeY = cornerY
                                progress = if (candidate == CurlDirection.NEXT) 0f else 1f
                            }
                        }
                        if (dir != null && peeked != null) {
                            if (dir == CurlDirection.PREV) {
                                // 上一页是倒放：进度直接跟随手指绝对横坐标。从屏幕中间起滑时
                                // 首帧就是半翻状态，继续向右直到 x=width，纸页恰好完整盖上。
                                progress = (1f - change.position.x / width).coerceIn(0f, 1f)
                            } else {
                                // 下一页从完整盖住屏幕开始，按本次左滑增量逐渐掀起。
                                progress = (-total.x / width).coerceIn(0f, 1f)
                            }
                            freeY = (cornerY + total.y).coerceIn(paperTop, paperBottom)
                        }
                    },
                    onDragEnd = {
                        val dir = direction
                        if (dir == null || peeked == null || width <= 0f) {
                            clearDrag()
                            return@detectDragGestures
                        }
                        val fast = if (dir == CurlDirection.NEXT) {
                            velocityX < -700f
                        } else {
                            velocityX > 700f
                        }
                        // 松手是否翻页仍看本次实际拖动距离（而非绝对进度）：从屏幕中间起滑时
                        // 首帧进度本来就有 0.5，直接用 progress 会导致轻触误翻页。
                        val dragFraction = abs(total.x) / width
                        // 已直接拖到屏幕边缘（纸页完全展开 / 完全掀起）也判定完成。
                        val reachedEdge = if (dir == CurlDirection.PREV) {
                            progress <= 0.02f
                        } else {
                            progress >= 0.98f
                        }
                        val willTurn = reachedEdge ||
                            dragFraction > 0.32f ||
                            (fast && dragFraction > 0.05f)
                        val target = when {
                            willTurn && dir == CurlDirection.NEXT -> 1f
                            willTurn -> 0f
                            dir == CurlDirection.NEXT -> 0f
                            else -> 1f
                        }
                        settle(targetProgress = target, willTurn = willTurn, dir = dir)
                    },
                )
            },
    ) {
        val active = direction != null && peekSnapshot != null
        val isPrev = direction == CurlDirection.PREV

        // NEXT：下一页在下层，当前页被掀起。
        // PREV：当前页在下层，上一页作为运动纸页倒放回来。
        val backSnapshot = if (isPrev) current else peekSnapshot
        val frontSnapshot = if (isPrev) peekSnapshot else current

        // 1) 静止页：safe 区普通流，与 COVER / SLIDE 的文字层完全同构。
        if (!active) {
            safePage(current, true, true)
        }

        // 2) 翻页中露出的下层页：同样留在 safe 区普通流。CURL 的两层分别位于折痕两侧，
        //    页脚不会像 COVER 那样重叠，因此下层也正常绘制页脚（下一页页码 / 时间电量）。
        if (active && backSnapshot != null) {
            safePage(backSnapshot, true, false)
        }

        // 3) 运动纸页：文字仍是 fillMaxSize 普通流，只按卷曲路径裁剪 / 镜像；
        //    路径矩形包含系统栏区域，因此纸张与阴影可以画到状态栏、导航栏后面。
        if (active && frontSnapshot != null && progress < 0.999f) {
            if (progress <= 0.001f || geometry == null) {
                flatPaper(frontSnapshot)
            } else {
                if (geometry.foldedPath != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        clipPath(geometry.foldedPath) {
                            drawPath(
                                path = geometry.foldedPath,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.20f),
                                        Color.Transparent,
                                    ),
                                    start = geometry.creasePoint,
                                    end = geometry.creasePoint -
                                        geometry.unitNormal * geometry.shadowBand,
                                ),
                            )
                        }
                    }
                }

                CurlPageLayer(
                    path = geometry.stationaryPath,
                    background = theme.background,
                    content = { safePage(frontSnapshot, true, false) },
                )

                CurlPageLayer(
                    path = geometry.reflectedPath,
                    background = theme.background,
                    reflection = geometry.reflection,
                    creasePoint = geometry.creasePoint,
                    unitNormal = geometry.unitNormal,
                    shadowBand = geometry.shadowBand,
                    showBackShade = true,
                    content = { safePage(frontSnapshot, true, false) },
                )
            }
        }
    }
}

/** 一个独立的纸面区域：只在 [path] 内绘制一次自己的内容。 */
@Composable
private fun CurlPageLayer(
    path: Path?,
    background: Color,
    creasePoint: Offset = Offset.Zero,
    unitNormal: Offset = Offset.Zero,
    shadowBand: Float = 0f,
    reflection: Matrix? = null,
    showBackShade: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (path == null) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                clipPath(path) {
                    // 用 path 而非 drawRect：path 的矩形已延伸到系统栏后面，
                    // drawRect 只会铺容器自身 bounds，状态栏区域会漏底色。
                    drawPath(path, color = background)
                    if (reflection == null) {
                        this@drawWithContent.drawContent()
                    } else {
                        withTransform({ transform(reflection) }) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    if (showBackShade) {
                        // 纸背不是透明的：盖住大部分镜像文字，只留下很淡的透印。
                        drawPath(path, color = background.copy(alpha = 0.82f))
                        drawPath(
                            path = path,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.13f),
                                    Color.Transparent,
                                ),
                                start = creasePoint,
                                end = creasePoint + unitNormal * shadowBand,
                            ),
                        )
                    }
                }
            },
    ) {
        content()
    }
}

private class CurlGeometry(
    val stationaryPath: Path?,
    val foldedPath: Path?,
    val reflectedPath: Path?,
    val reflection: Matrix?,
    val creasePoint: Offset,
    val unitNormal: Offset,
    val shadowBand: Float,
)

/**
 * 计算折痕两侧的凸多边形、镜像路径和镜像矩阵。
 * [top] / [bottom] 是纸张矩形在容器坐标系中的上 / 下边界（通常延伸到系统栏后面）。
 */
private fun buildCurlGeometry(
    width: Float,
    top: Float,
    bottom: Float,
    corner: Offset,
    free: Offset,
    shadowBand: Float,
): CurlGeometry? {
    val nx = free.x - corner.x
    val ny = free.y - corner.y
    val lengthSquared = nx * nx + ny * ny
    if (lengthSquared < 0.5f) return null

    val c = (
        free.x * free.x + free.y * free.y -
            corner.x * corner.x - corner.y * corner.y
        ) / 2f
    val rectangle = listOf(
        Offset(0f, top),
        Offset(width, top),
        Offset(width, bottom),
        Offset(0f, bottom),
    )

    val stationaryPolygon = clipHalfPlane(rectangle, nx, ny, c, keepLess = false)
    val foldedPolygon = clipHalfPlane(rectangle, nx, ny, c, keepLess = true)
    val reflectedPolygon = foldedPolygon.map { point ->
        reflectAcrossCrease(point, nx, ny, c, lengthSquared)
    }

    val normalLength = hypot(nx, ny).coerceAtLeast(1f)
    val unit = Offset(nx / normalLength, ny / normalLength)
    val center = Offset(width / 2f, (top + bottom) / 2f)
    val centerDistance = nx * center.x + ny * center.y - c
    val creasePoint = center - Offset(
        nx * centerDistance / lengthSquared,
        ny * centerDistance / lengthSquared,
    )

    return CurlGeometry(
        stationaryPath = stationaryPolygon.toPath(),
        foldedPath = foldedPolygon.toPath(),
        reflectedPath = reflectedPolygon.toPath(),
        reflection = reflectionMatrix(nx, ny, c, lengthSquared),
        creasePoint = creasePoint,
        unitNormal = unit,
        shadowBand = shadowBand,
    )
}

/** Sutherland–Hodgman：用半平面 n·X <= c（keepLess=true）或 >= c 裁剪凸多边形。 */
private fun clipHalfPlane(
    polygon: List<Offset>,
    nx: Float,
    ny: Float,
    c: Float,
    keepLess: Boolean,
): List<Offset> {
    if (polygon.isEmpty()) return emptyList()
    val output = ArrayList<Offset>(polygon.size + 2)
    for (index in polygon.indices) {
        val a = polygon[index]
        val b = polygon[(index + 1) % polygon.size]
        val va = nx * a.x + ny * a.y - c
        val vb = nx * b.x + ny * b.y - c
        val aInside = if (keepLess) va <= 0f else va >= 0f
        val bInside = if (keepLess) vb <= 0f else vb >= 0f

        if (aInside) output += a
        if (aInside != bInside) {
            val t = va / (va - vb)
            output += Offset(
                x = a.x + (b.x - a.x) * t,
                y = a.y + (b.y - a.y) * t,
            )
        }
    }
    return output
}

private fun List<Offset>.toPath(): Path? {
    if (size < 3) return null
    return Path().apply {
        moveTo(first().x, first().y)
        for (index in 1 until size) lineTo(this@toPath[index].x, this@toPath[index].y)
        close()
    }
}

private fun reflectAcrossCrease(
    point: Offset,
    nx: Float,
    ny: Float,
    c: Float,
    lengthSquared: Float,
): Offset {
    val distance = (nx * point.x + ny * point.y - c) / lengthSquared
    return Offset(point.x - 2f * distance * nx, point.y - 2f * distance * ny)
}

private fun reflectionMatrix(nx: Float, ny: Float, c: Float, lengthSquared: Float): Matrix {
    val a = 1f - 2f * nx * nx / lengthSquared
    val b = -2f * nx * ny / lengthSquared
    val d = 1f - 2f * ny * ny / lengthSquared
    val tx = 2f * c * nx / lengthSquared
    val ty = 2f * c * ny / lengthSquared
    return Matrix().apply {
        values[Matrix.ScaleX] = a
        values[Matrix.SkewX] = b
        values[Matrix.TranslateX] = tx
        values[Matrix.SkewY] = b
        values[Matrix.ScaleY] = d
        values[Matrix.TranslateY] = ty
    }
}
