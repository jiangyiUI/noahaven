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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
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
    onBitmapSizeChanged: (IntSize) -> Unit = {},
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
    LaunchedEffect(current?.width, current?.height) {
        onBitmapSizeChanged(
            if (current != null) IntSize(current.width, current.height) else IntSize.Zero,
        )
    }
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
    onImageRectChanged: (pageIndex: Int, Rect?) -> Unit = { _, _ -> },
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var offsetX by remember(pageIndex) { mutableFloatStateOf(0f) }
    var offsetY by remember(pageIndex) { mutableFloatStateOf(0f) }
    var imageSize by remember { mutableStateOf(IntSize.Zero) }
    var containerPosition by remember { mutableStateOf(Offset.Zero) }
    val latestScale by rememberUpdatedState(scale)
    val latestOnImageRectChanged by rememberUpdatedState(onImageRectChanged)

    SideEffect {
        val width = size.width.toFloat()
        val height = size.height.toFloat()
        if (width > 0f && height > 0f && imageSize.width > 0 && imageSize.height > 0) {
            // ContentScale.Fit 的实际图片区域；graphicsLayer 默认以容器中心缩放。
            val fitScale = minOf(width / imageSize.width, height / imageSize.height)
            val imageWidth = imageSize.width * fitScale
            val imageHeight = imageSize.height * fitScale
            val centerX = containerPosition.x + width / 2f + offsetX
            val centerY = containerPosition.y + height / 2f + offsetY
            val halfWidth = imageWidth * scale / 2f
            val halfHeight = imageHeight * scale / 2f
            latestOnImageRectChanged(
                pageIndex,
                Rect(
                    left = centerX - halfWidth,
                    top = centerY - halfHeight,
                    right = centerX + halfWidth,
                    bottom = centerY + halfHeight,
                ),
            )
        } else {
            latestOnImageRectChanged(pageIndex, null)
        }
    }
    DisposableEffect(pageIndex) {
        onDispose { latestOnImageRectChanged(pageIndex, null) }
    }

    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .onSizeChanged { size = it }
            .onGloballyPositioned { coordinates ->
                containerPosition = coordinates.positionInRoot()
            }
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
            onBitmapSizeChanged = { imageSize = it },
        )
    }
}
