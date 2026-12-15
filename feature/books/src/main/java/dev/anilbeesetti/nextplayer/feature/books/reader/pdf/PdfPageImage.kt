package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PdfPageImage(
    pageIndex: Int,
    targetWidthPx: Int,
    renderPage: suspend (Int, Int) -> Bitmap?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pageIndex, targetWidthPx) {
        // 不手动 recycle 已交给 Compose 绘制的 Bitmap：异步渲染与 HWUI 可能仍在使用它。
        // 旧图由 Bitmap/ImageBitmap 的 GC 回收；这里只断开状态引用。
        bitmap = null
        if (targetWidthPx <= 0) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) { renderPage(pageIndex, targetWidthPx) }
        if (coroutineContext[kotlinx.coroutines.Job]?.isCancelled == true) {
            result?.takeUnless { it.isRecycled }?.recycle()
        } else {
            bitmap = result
        }
    }
    val current = bitmap
    val imageBitmap = remember(current) { current?.asImageBitmap() }
    if (imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Fit,
        )
    } else {
        androidx.compose.foundation.layout.Box(
            modifier = modifier.background(Color.White),
        )
    }
}

/**
 * 单页缩放容器。scale=1 时不消费水平拖动，让外层 Pager 翻页；
 * 放大后水平拖动用于平移，到边界后才允许外层接管。
 */
@Composable
internal fun ZoomablePdfPage(
    pageIndex: Int,
    targetWidthPx: Int,
    renderPage: suspend (Int, Int) -> Bitmap?,
    onTapLeft: () -> Unit,
    onTapCenter: () -> Unit,
    onTapRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var offsetX by remember(pageIndex) { mutableFloatStateOf(0f) }
    var offsetY by remember(pageIndex) { mutableFloatStateOf(0f) }
    val latestScale by rememberUpdatedState(scale)
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .onSizeChanged { size = it }
            .pointerInput(pageIndex, size) {
                detectTapGestures(
                    onDoubleTap = {
                        if (latestScale > 1.01f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.4f
                        }
                    },
                    onTap = { position ->
                        when {
                            position.x < size.width * 0.28f -> onTapLeft()
                            position.x > size.width * 0.72f -> onTapRight()
                            else -> onTapCenter()
                        }
                    },
                )
            }
            .pointerInput(pageIndex, size) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var gestureScale = scale
                    var gestureOffsetX = offsetX
                    var gestureOffsetY = offsetY
                    do {
                        val event = awaitPointerEvent()
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (event.changes.size < 2 && gestureScale <= 1.01f) continue
                        if (zoom != 1f || pan != androidx.compose.ui.geometry.Offset.Zero) {
                            event.changes.forEach { it.consume() }
                        }
                        val newScale = (gestureScale * zoom).coerceIn(1f, 5f)
                        if (newScale <= 1.01f) {
                            gestureScale = 1f
                            gestureOffsetX = 0f
                            gestureOffsetY = 0f
                        } else {
                            gestureScale = newScale
                            gestureOffsetX += pan.x
                            gestureOffsetY += pan.y
                            val maxX = size.width * (newScale - 1f) / 2f
                            val maxY = size.height * (newScale - 1f) / 2f
                            gestureOffsetX = gestureOffsetX.coerceIn(-maxX, maxX)
                            gestureOffsetY = gestureOffsetY.coerceIn(-maxY, maxY)
                        }
                        scale = gestureScale
                        offsetX = gestureOffsetX
                        offsetY = gestureOffsetY
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        PdfPageImage(
            pageIndex = pageIndex,
            targetWidthPx = targetWidthPx,
            renderPage = renderPage,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                },
        )
    }
}
