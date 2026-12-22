package dev.anilbeesetti.nextplayer.feature.books.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.ui.R
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 根阅读页只关心是否存在选区；具体几何和选区由当前页自己的 state 保存。 */
internal class ReaderSelectionLock {
    var active by mutableStateOf(false)
        private set
    var generation by mutableIntStateOf(0)
        private set
    private var owner: ReaderSelectionState? = null

    fun acquire(session: ReaderSelectionState) {
        owner = session
        active = true
    }

    fun release(session: ReaderSelectionState) {
        if (owner === session) owner = null
        if (owner == null) active = false
    }

    fun resetSessions() {
        // 进书初始化也会调用这里。没有选区时不需要让所有页面因代数变化而重组。
        if (!active && owner == null) return
        owner = null
        active = false
        generation++
    }
}

/** 当前阅读页或当前滚动列表私有的文本几何与选区。 */
internal class ReaderSelectionState {
    private val layouts = HashMap<Int, TextLayoutResult>()
    private val coordinates = HashMap<Int, LayoutCoordinates>()
    private val sourceTexts = HashMap<Int, String>()
    private var geometryRevision by mutableIntStateOf(0)

    var rootWidthPx by mutableFloatStateOf(0f)
        private set
    var selection by mutableStateOf<ReaderSelectionRange?>(null)
        private set
    var menuBounds by mutableStateOf<Rect?>(null)
        private set
    var lock: ReaderSelectionLock? = null
    var rootCoordinates: LayoutCoordinates? = null
        private set

    val hasSelection: Boolean get() = selection != null

    fun clear() {
        selection = null
        menuBounds = null
        lock?.release(this)
    }

    fun setLayout(index: Int, layout: TextLayoutResult) {
        layouts[index] = layout
        sourceTexts[index] = layout.layoutInput.text.text
        // 未选择时没有任何手柄需要刷新，不能让每个文本块的首帧排版都触发 Compose 重组。
        if (selection != null) geometryRevision++
    }

    fun setCoordinates(index: Int, coordinates: LayoutCoordinates) {
        this.coordinates[index] = coordinates
        if (selection != null) geometryRevision++
    }

    fun layoutForBlock(index: Int): TextLayoutResult? = layouts[index]

    fun remove(index: Int) {
        layouts.remove(index)
        coordinates.remove(index)
    }

    fun setRootCoordinates(coordinates: LayoutCoordinates) {
        rootCoordinates = coordinates
        rootWidthPx = coordinates.size.width.toFloat()
    }

    fun setMenuCoordinates(coordinates: LayoutCoordinates) {
        val root = rootCoordinates ?: return
        val topLeft = root.localPositionOf(coordinates, Offset.Zero)
        menuBounds = Rect(
            left = topLeft.x,
            top = topLeft.y,
            right = topLeft.x + coordinates.size.width,
            bottom = topLeft.y + coordinates.size.height,
        )
    }

    fun start(range: ReaderSelectionRange) {
        selection = range.normalized()
        lock?.acquire(this)
    }

    fun extend(anchor: ReaderSelectionRange, target: ReaderTextPoint) {
        val point = clampPoint(target)
        selection = when {
            point < anchor.start -> ReaderSelectionRange(point, anchor.end)
            point >= anchor.end -> ReaderSelectionRange(anchor.start, endBoundary(point))
            else -> anchor
        }.normalized()
    }

    fun moveStart(target: ReaderTextPoint) {
        val current = selection ?: return
        val point = clampPoint(target)
        selection = if (point >= current.end) {
            val previous = previousPoint(current.end) ?: return
            ReaderSelectionRange(previous, current.end)
        } else {
            ReaderSelectionRange(point, current.end)
        }
    }

    fun moveEnd(target: ReaderTextPoint) {
        val current = selection ?: return
        val point = clampPoint(target)
        selection = if (point <= current.start) {
            val next = nextPoint(current.start) ?: return
            ReaderSelectionRange(current.start, next)
        } else {
            ReaderSelectionRange(current.start, endBoundary(point))
        }
    }

    private fun endBoundary(point: ReaderTextPoint): ReaderTextPoint {
        val text = layouts[point.block]?.layoutInput?.text?.text ?: return point
        if (point.offset >= text.length) return point
        return point.copy(offset = codePointEnd(text, point.offset))
    }

    fun rangeForBlock(index: Int, textLength: Int): IntRange? {
        val selected = selection ?: return null
        if (index < selected.start.block || index > selected.end.block) return null
        val start = if (index == selected.start.block) selected.start.offset else 0
        val end = if (index == selected.end.block) selected.end.offset else textLength
        if (end <= start) return null
        return start until end
    }

    fun selectedText(): String {
        val selected = selection ?: return ""
        return (selected.start.block..selected.end.block).mapNotNull { index ->
            val text = sourceTexts[index] ?: return@mapNotNull null
            val start = if (index == selected.start.block) selected.start.offset else 0
            val end = if (index == selected.end.block) selected.end.offset else text.length
            if (end > start) text.substring(start, end) else null
        }.joinToString("")
    }

    fun handle(edge: ReaderSelectionEdge, density: Density): ReaderHandlePosition? {
        geometryRevision
        val selected = selection ?: return null
        val point = if (edge == ReaderSelectionEdge.START) {
            selected.start
        } else {
            previousPoint(selected.end) ?: selected.start
        }
        val layout = layouts[point.block] ?: return null
        val coordinates = coordinates[point.block] ?: return null
        val root = rootCoordinates ?: return null
        if (point.offset !in layout.layoutInput.text.text.indices) return null
        val line = layout.getLineForOffset(point.offset)
        val box = runCatching { layout.getBoundingBox(point.offset) }.getOrNull() ?: return null
        val fontSize = with(density) { layout.layoutInput.style.fontSize.toPx() }
        val baseline = layout.getLineBaseline(line)
        val x = if (edge == ReaderSelectionEdge.START) box.left else box.right
        val bottom = baseline + fontSize * GLYPH_DESCENT_EM
        val top = baseline - fontSize * GLYPH_ASCENT_EM
        return ReaderHandlePosition(
            edge = edge,
            anchor = root.localPositionOf(coordinates, Offset(x, bottom)),
            top = root.localPositionOf(coordinates, Offset(x, top)).y,
        )
    }

    fun hitHandle(rootPosition: Offset, radius: Float, density: Density): ReaderSelectionEdge? {
        if (!hasSelection) return null
        return ReaderSelectionEdge.entries.mapNotNull { edge ->
            val position = handle(edge, density) ?: return@mapNotNull null
            edge to (rootPosition - position.anchor).getDistance()
        }.minByOrNull { it.second }
            ?.takeIf { it.second <= radius }
            ?.first
    }

    fun selectionAt(rootPosition: Offset, slop: Float): ReaderSelectionRange? {
        val hit = hitTest(rootPosition, allowOutside = false, slop = slop) ?: return null
        val text = layouts[hit.block]?.layoutInput?.text?.text ?: return null
        val offset = hit.offset.coerceIn(0, text.lastIndex)
        if (text[offset] == '\n' || text[offset] == '\r') return null
        val firstEnd = codePointEnd(text, offset)
        val end = codePointEnd(text, firstEnd)
        if (end <= offset) return null
        return ReaderSelectionRange(
            start = hit.copy(offset = offset),
            end = ReaderTextPoint(hit.block, end),
        )
    }

    fun pointAt(rootPosition: Offset): ReaderTextPoint? =
        hitTest(rootPosition, allowOutside = true, slop = Float.POSITIVE_INFINITY)

    private fun hitTest(
        rootPosition: Offset,
        allowOutside: Boolean,
        slop: Float,
    ): ReaderTextPoint? {
        geometryRevision
        val root = rootCoordinates ?: return null
        var bestIndex: Int? = null
        var bestLocal = Offset.Zero
        var bestBlockDistance = Float.POSITIVE_INFINITY
        for ((index, coordinates) in coordinates) {
            val layout = layouts[index] ?: continue
            val local = coordinates.localPositionOf(root, rootPosition)
            val width = layout.size.width.toFloat()
            val height = layout.size.height.toFloat()
            val outsideX = maxOf(-local.x, local.x - width, 0f)
            val outsideY = maxOf(-local.y, local.y - height, 0f)
            if (!allowOutside && (outsideX > slop || outsideY > slop)) continue
            val distance = outsideX * outsideX + outsideY * outsideY
            if (distance < bestBlockDistance) {
                bestBlockDistance = distance
                bestIndex = index
                bestLocal = local
            }
        }
        val index = bestIndex ?: return null
        if (!allowOutside && bestBlockDistance > slop * slop) return null
        val layout = layouts[index] ?: return null
        val text = layout.layoutInput.text.text
        if (text.isEmpty() || layout.lineCount == 0) return null
        val y = bestLocal.y.coerceIn(0f, max(0f, layout.size.height - 0.5f))
        val line = layout.getLineForVerticalPosition(y).coerceIn(0, layout.lineCount - 1)
        val lineStart = layout.getLineStart(line).coerceIn(0, text.length)
        val lineEnd = layout.getLineEnd(line, visibleEnd = true).coerceIn(lineStart, text.length)
        if (lineEnd <= lineStart) return null

        // 直接比较这一行每个字符的真实左右边界。两端对齐时这些边界才是文字的实际位置；
        // 光标 offset 可能落在字符之间，直接当字符下标会在字的右半边多跳一个字。
        var bestOffset = -1
        var bestDistance = Float.POSITIVE_INFINITY
        var offset = lineStart
        while (offset < lineEnd) {
            if (offset < text.length && !Character.isLowSurrogate(text[offset])) {
                val box = runCatching { layout.getBoundingBox(offset) }.getOrNull()
                if (box != null && box.right > box.left) {
                    val distance = when {
                        bestLocal.x < box.left -> box.left - bestLocal.x
                        bestLocal.x > box.right -> bestLocal.x - box.right
                        else -> 0f
                    }
                    if (distance < bestDistance) {
                        bestDistance = distance
                        bestOffset = offset
                    }
                }
            }
            offset = codePointEnd(text, offset).coerceAtMost(lineEnd)
        }
        if (bestOffset < 0) return null
        return ReaderTextPoint(index, bestOffset)
    }

    private fun clampPoint(point: ReaderTextPoint): ReaderTextPoint {
        val length = layouts[point.block]?.layoutInput?.text?.text?.length ?: return point
        return point.copy(offset = point.offset.coerceIn(0, length))
    }

    private fun previousPoint(point: ReaderTextPoint): ReaderTextPoint? {
        val text = layouts[point.block]?.layoutInput?.text?.text
        if (text != null && point.offset > 0) {
            val previous = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
                .preceding(point.offset)
            return point.copy(offset = previous.coerceAtLeast(0))
        }
        val earlier = layouts.keys.filter { it < point.block }.maxOrNull() ?: return null
        val length = layouts[earlier]?.layoutInput?.text?.text?.length ?: return null
        return ReaderTextPoint(earlier, length)
    }

    private fun nextPoint(point: ReaderTextPoint): ReaderTextPoint? {
        val text = layouts[point.block]?.layoutInput?.text?.text
        if (text != null && point.offset < text.length) {
            return point.copy(offset = codePointEnd(text, point.offset))
        }
        val later = layouts.keys.filter { it > point.block }.minOrNull() ?: return null
        return ReaderTextPoint(later, 0)
    }

    private fun ReaderSelectionRange.normalized(): ReaderSelectionRange =
        if (start <= end) this else ReaderSelectionRange(end, start)

    private companion object {
        const val GLYPH_ASCENT_EM = 0.88f
        const val GLYPH_DESCENT_EM = 0.14f
    }
}

internal data class ReaderTextPoint(
    val block: Int,
    val offset: Int,
) : Comparable<ReaderTextPoint> {
    override fun compareTo(other: ReaderTextPoint): Int =
        if (block != other.block) block.compareTo(other.block) else offset.compareTo(other.offset)
}

internal data class ReaderSelectionRange(
    val start: ReaderTextPoint,
    val end: ReaderTextPoint,
)

internal enum class ReaderSelectionEdge { START, END }

internal data class ReaderHandlePosition(
    val edge: ReaderSelectionEdge,
    val anchor: Offset,
    val top: Float,
)

/**
 * 逐句朗读高亮的区间绘制：与长按文本选择完全相同的逐字符紧贴字形画法，
 * 只给真实字符画背景，跳过换行 / 回车，也不使用 SpanStyle(background)，
 * 因此不会把行距、段间距以及行尾空白一起点亮。
 */
internal fun DrawScope.drawReaderTextRange(
    layout: TextLayoutResult,
    startOffset: Int,
    endOffset: Int,
    color: Color,
    style: TextStyle,
) {
    if (endOffset <= startOffset || color == Color.Unspecified) return
    val source = layout.layoutInput.text.text
    val fontSize = style.fontSize.toPx()
    for (offset in startOffset until endOffset) {
        if (offset !in source.indices) continue
        if (source[offset] == '\n' || source[offset] == '\r') continue
        val box = runCatching { layout.getBoundingBox(offset) }.getOrNull() ?: continue
        if (box.right <= box.left) continue
        val baseline = layout.getLineBaseline(layout.getLineForOffset(offset))
        drawRect(
            color = color,
            topLeft = Offset(box.left, baseline - fontSize * AUDIO_HIGHLIGHT_ASCENT_EM),
            size = Size(
                width = box.right - box.left,
                height = fontSize * AUDIO_HIGHLIGHT_HEIGHT_EM,
            ),
        )
    }
}

private const val AUDIO_HIGHLIGHT_ASCENT_EM = 0.88f
private const val AUDIO_HIGHLIGHT_HEIGHT_EM = 1.02f

@Composable
internal fun ReaderSelectableText(
    text: AnnotatedString,
    style: TextStyle,
    selectionState: ReaderSelectionState,
    blockIndex: Int,
    highlightColor: Color,
    audioHighlightStart: Int = -1,
    audioHighlightEnd: Int = -1,
    audioHighlightColor: Color = Color.Unspecified,
) {
    DisposableEffect(selectionState, blockIndex) {
        onDispose { selectionState.remove(blockIndex) }
    }
    BasicText(
        text = text,
        style = style,
        onTextLayout = { layout ->
            selectionState.setLayout(blockIndex, layout)
        },
        modifier = Modifier
            .onGloballyPositioned { coordinates ->
                selectionState.setCoordinates(blockIndex, coordinates)
            }
            .drawBehind {
                val layout = selectionState.layoutForBlock(blockIndex)
                // 听书逐句高亮画在选择高亮下层；即使当前没有文本选择也要绘制。
                if (layout != null) {
                    drawReaderTextRange(
                        layout = layout,
                        startOffset = audioHighlightStart,
                        endOffset = audioHighlightEnd,
                        color = audioHighlightColor,
                        style = style,
                    )
                }
                if (!selectionState.hasSelection) return@drawBehind
                val result = layout ?: return@drawBehind
                val source = result.layoutInput.text.text
                val range = selectionState.rangeForBlock(blockIndex, source.length) ?: return@drawBehind
                val fontSize = style.fontSize.toPx()
                for (offset in range) {
                    if (offset !in source.indices || source[offset] == '\n' || source[offset] == '\r') {
                        continue
                    }
                    val box = runCatching { result.getBoundingBox(offset) }.getOrNull() ?: continue
                    if (box.right <= box.left) continue
                    val baseline = result.getLineBaseline(result.getLineForOffset(offset))
                    drawRect(
                        color = highlightColor,
                        topLeft = Offset(box.left, baseline - fontSize * 0.88f),
                        size = Size(
                            width = box.right - box.left,
                            height = fontSize * 1.02f,
                        ),
                    )
                }
            },
    )
}

/**
 * 非文本选择模式下的正文：同样用逐字符绘制承载听书高亮，
 * 保证两种模式下高亮都不会蔓延到段间距。
 */
@Composable
internal fun ReaderAudioHighlightText(
    text: AnnotatedString,
    style: TextStyle,
    audioHighlightStart: Int,
    audioHighlightEnd: Int,
    audioHighlightColor: Color,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        text = text,
        style = style,
        onTextLayout = { layout = it },
        modifier = Modifier.drawBehind {
            val result = layout ?: return@drawBehind
            drawReaderTextRange(
                layout = result,
                startOffset = audioHighlightStart,
                endOffset = audioHighlightEnd,
                color = audioHighlightColor,
                style = style,
            )
        },
    )
}

@Composable
internal fun ReaderSelectionOverlay(
    state: ReaderSelectionState,
    theme: ReaderTheme,
    onSearchSelected: (String) -> Unit,
) {
    val density = LocalDensity.current
    if (!state.hasSelection) return
    val handleRadius = with(density) { 7.dp.toPx() }
    val handles = ReaderSelectionEdge.entries.mapNotNull { state.handle(it, density) }
    val context = LocalContext.current
    var menuSize by remember { mutableStateOf(IntSize.Zero) }
    val firstTop = handles.minOfOrNull { it.top } ?: 0f
    val menuHeight = menuSize.height.toFloat().takeIf { it > 0f } ?: with(density) { 48.dp.toPx() }
    val menuWidth = menuSize.width.toFloat().takeIf { it > 0f } ?: with(density) { 168.dp.toPx() }
    val margin = with(density) { 6.dp.toPx() }
    val gap = with(density) { 7.dp.toPx() }
    val anchorX = handles.firstOrNull { it.edge == ReaderSelectionEdge.START }?.anchor?.x ?: margin
    val x = (anchorX - menuWidth / 2f).coerceIn(
        margin,
        maxOf(margin, state.rootWidthPx - menuWidth - margin),
    )
    val y = (firstTop - menuHeight - gap).coerceAtLeast(with(density) { 4.dp.toPx() })

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned(state::setRootCoordinates),
    ) {
        SelectionHandles(handles, theme.accent, handleRadius)
        Row(
            modifier = Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onGloballyPositioned(state::setMenuCoordinates)
                .onGloballyPositioned { menuSize = it.size }
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(12.dp),
                    clip = false,
                )
                .background(theme.surface, RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderSelectionMenuText(
                text = stringResource(R.string.copy),
                color = theme.accent,
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Noa Haven", state.selectedText()))
                    state.clear()
                },
            )
            ReaderSelectionMenuText(
                text = stringResource(R.string.reader_search),
                color = theme.accent,
                onClick = {
                    val query = state.selectedText().trim()
                    state.clear()
                    if (query.isNotEmpty()) onSearchSelected(query)
                },
            )
        }
    }
}

@Composable
private fun BoxScope.SelectionHandles(
    handles: List<ReaderHandlePosition>,
    color: Color,
    radius: Float,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        handles.forEach { handle ->
            drawLine(
                color = color,
                start = handle.anchor,
                end = handle.anchor.copy(y = handle.anchor.y + radius),
                strokeWidth = 2.dp.toPx(),
            )
            drawCircle(
                color = color,
                radius = radius,
                center = handle.anchor.copy(y = handle.anchor.y + radius),
            )
        }
    }
}

@Composable
private fun ReaderSelectionMenuText(
    text: String,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(text = text, color = color, style = TextStyle(fontSize = 15.sp))
    }
}

@Composable
internal fun Modifier.readerSelectionGestures(
    state: ReaderSelectionState,
): Modifier {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val touchRadius = with(density) { 24.dp.toPx() }
    val longPressSlop = with(density) { 12.dp.toPx() }
    return this
        .onGloballyPositioned(state::setRootCoordinates)
        .pointerInput(state, density) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (state.menuBounds?.contains(down.position) == true) {
                    return@awaitEachGesture
                }
                if (state.hasSelection) {
                    val edge = state.hitHandle(down.position, touchRadius, density)
                    val contentTop = with(density) {
                        (PageTopPadding + PageContentVerticalGap).toPx()
                    }
                    val contentBottom = size.height - with(density) {
                        (PageBottomPadding + PageFooterHeight + PageContentVerticalGap).toPx()
                    }
                    if (edge == null && down.position.y !in contentTop..contentBottom) {
                        return@awaitEachGesture
                    }
                    down.consume()
                    if (edge == null) {
                        state.clear()
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                        }
                        return@awaitEachGesture
                    }
                    val origin = state.handle(edge, density)?.anchor ?: return@awaitEachGesture
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        if (change.position != change.previousPosition) {
                            val target = origin + change.position - down.position
                            val point = state.pointAt(target) ?: continue
                            if (edge == ReaderSelectionEdge.START) state.moveStart(point) else state.moveEnd(point)
                        }
                    }
                    return@awaitEachGesture
                }

                val longPress = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                val selection = state.selectionAt(longPress.position, longPressSlop) ?: return@awaitEachGesture
                longPress.consume()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                state.start(selection)
                val anchor = selection
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    if (change.position != change.previousPosition) {
                        state.pointAt(change.position)?.let { state.extend(anchor, it) }
                    }
                }
            }
        }
}

private fun codePointEnd(text: String, offset: Int): Int {
    if (offset >= text.length) return text.length
    return min(text.length, offset + Character.charCount(text.codePointAt(offset)))
}
