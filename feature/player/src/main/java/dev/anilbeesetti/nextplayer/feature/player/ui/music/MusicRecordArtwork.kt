package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.media.services.AudioArtwork
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalDarkTheme
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalHighContrastDarkTheme
import dev.anilbeesetti.nextplayer.feature.player.R as PlayerR
import kotlinx.coroutines.isActive

// 以设计稿唱片直径 717px 为基准，其余坐标全部按比例换算。
private const val DESIGN_RECORD_SIZE = 717f
private const val DESIGN_COVER_DIAMETER = 388.5f
private const val DESIGN_TONEARM_WIDTH = 152.964f
private const val DESIGN_TONEARM_HEIGHT = 487.072f
private const val DESIGN_TONEARM_PIVOT_X = 113.964f
private const val DESIGN_TONEARM_PIVOT_Y = 39f
private const val RECORD_ROTATION_MS = 20_000
private const val TONEARM_ANIMATION_MS = 650
private const val TONEARM_REST_ANGLE = -16f
private const val TONEARM_SWING_AMPLITUDE = 0.9f
private const val TONEARM_SWING_HALF_CYCLE_MS = 1_600

private data class RecordGlow(
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
)

// 相对唱片中心的偏移，来自第一份设计稿中的 4 个圆。
private val recordGlows = listOf(
    RecordGlow(24.0f, -198.0f, 127.5f),
    RecordGlow(194.0f, 23.0f, 127.5f),
    RecordGlow(47.5f, 150.5f, 111.0f),
    RecordGlow(-160.0f, 15.0f, 151.5f),
)

@Composable
internal fun MusicRecordArtwork(
    artworkPath: String,
    title: String,
    isPlaying: Boolean,
    glowOpacityLight: Float = 0.70f,
    glowOpacityDark: Float = 0.50f,
    glowOpacityHighContrastDark: Float = 0.60f,
    shadowOpacityLight: Float = 0.40f,
    shadowOpacityDark: Float = 0.50f,
    shadowOpacityHighContrastDark: Float = 0.70f,
    shadowBlurDpLight: Float = 40f,
    shadowBlurDpDark: Float = 40f,
    shadowBlurDpHighContrastDark: Float = 40f,
    onRecordTripleTap: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val currentOnRecordTripleTap by rememberUpdatedState(onRecordTripleTap)
    val darkTheme = LocalDarkTheme.current
    val highContrastDarkTheme = LocalHighContrastDarkTheme.current
    val effectiveGlowOpacity = when {
        highContrastDarkTheme -> glowOpacityHighContrastDark
        darkTheme -> glowOpacityDark
        else -> glowOpacityLight
    }
    val effectiveShadowOpacity = when {
        highContrastDarkTheme -> shadowOpacityHighContrastDark
        darkTheme -> shadowOpacityDark
        else -> shadowOpacityLight
    }
    val effectiveShadowBlurDp = when {
        highContrastDarkTheme -> shadowBlurDpHighContrastDark
        darkTheme -> shadowBlurDpDark
        else -> shadowBlurDpLight
    }
    val surface = androidx.compose.material3.MaterialTheme.colorScheme.surface
    val primaryContainer = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer
    val recordColorFilter = remember(surface, darkTheme) {
        recordColorFilter(surface, darkTheme)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val recordSize = minOf(maxWidth * 0.99f, maxHeight * 0.98f)
        if (recordSize <= 0.dp) return@BoxWithConstraints

        val recordLeft = maxWidth * 0.365f - recordSize / 2f
        val recordTop = (maxHeight - recordSize) / 2f - 30.dp
        val tonearmWidth = recordSize * (DESIGN_TONEARM_WIDTH / DESIGN_RECORD_SIZE)
        val tonearmHeight = recordSize * (DESIGN_TONEARM_HEIGHT / DESIGN_RECORD_SIZE)
        val tonearmLeft = recordLeft + recordSize * 0.8285f
        val tonearmTop = recordTop + recordSize * 0.0293f

        RecordShadow(
            size = recordSize,
            color = primaryContainer,
            alpha = effectiveShadowOpacity,
            blur = effectiveShadowBlurDp.dp,
            modifier = Modifier.offset(x = recordLeft, y = recordTop),
        )

        val rotation = remember { Animatable(0f) }
        LaunchedEffect(isPlaying) {
            if (!isPlaying) return@LaunchedEffect
            while (isActive) {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(RECORD_ROTATION_MS, easing = LinearEasing),
                )
            }
        }

        Box(
            modifier = Modifier
                .offset(x = recordLeft, y = recordTop)
                .size(recordSize)
                .background(surface, CircleShape)
                .pointerInput(Unit) {
                    var tapCount = 0
                    var lastTapAt = 0L
                    detectTapGestures(
                        onTap = {
                            val now = System.currentTimeMillis()
                            tapCount = if (now - lastTapAt <= 500L) tapCount + 1 else 1
                            lastTapAt = now
                            if (tapCount >= 3) {
                                tapCount = 0
                                currentOnRecordTripleTap()
                            }
                        },
                    )
                }
                .graphicsLayer { rotationZ = rotation.value },
        ) {
            Image(
                painter = painterResource(
                    if (darkTheme) PlayerR.drawable.ic_record_black else PlayerR.drawable.ic_record_white,
                ),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = recordColorFilter,
                modifier = Modifier.fillMaxSize(),
            )

            RecordGlowLayer(
                color = primaryContainer.copy(alpha = effectiveGlowOpacity),
                recordSize = recordSize,
                modifier = Modifier.fillMaxSize(),
            )

            MusicRecordCover(
                artworkPath = artworkPath,
                title = title,
                backgroundColor = primaryContainer,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(recordSize * (DESIGN_COVER_DIAMETER / DESIGN_RECORD_SIZE)),
            )
        }

        Tonearm(
            darkTheme = darkTheme,
            bodyColor = primaryContainer,
            detailColor = onPrimaryContainer,
            isPlaying = isPlaying,
            modifier = Modifier
                .offset(x = tonearmLeft, y = tonearmTop)
                .size(width = tonearmWidth, height = tonearmHeight),
        )
    }
}

// 把唱片底图的黑/白底映射为当前主题的 surface（与设置页卡片同色），同时保留原有纹理层次。
private fun recordColorFilter(color: Color, darkTheme: Boolean): ColorFilter {
    val values = if (darkTheme) {
        floatArrayOf(
            1f - color.red, 0f, 0f, 0f, color.red * 255f,
            0f, 1f - color.green, 0f, 0f, color.green * 255f,
            0f, 0f, 1f - color.blue, 0f, color.blue * 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    } else {
        floatArrayOf(
            color.red, 0f, 0f, 0f, 0f,
            0f, color.green, 0f, 0f, 0f,
            0f, 0f, color.blue, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }
    return ColorFilter.colorMatrix(ColorMatrix(values))
}

@Composable
private fun RecordShadow(
    size: Dp,
    color: Color,
    alpha: Float,
    blur: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .blur(blur, BlurredEdgeTreatment.Unbounded)
            .background(color.copy(alpha = alpha), CircleShape),
    )
}

@Composable
private fun RecordGlowLayer(
    color: Color,
    recordSize: Dp,
    modifier: Modifier = Modifier,
) {
    val scale = recordSize.value / DESIGN_RECORD_SIZE
    val blurRadius = 100.dp * scale
    Box(modifier = modifier.clip(CircleShape)) {
        recordGlows.forEach { glow ->
            val diameter = glow.radius * 2 * scale
            val centerX = recordSize / 2f + glow.centerX.dp * scale
            val centerY = recordSize / 2f + glow.centerY.dp * scale
            Box(
                modifier = Modifier
                    .offset(x = centerX - diameter.dp / 2, y = centerY - diameter.dp / 2)
                    .size(diameter.dp)
                    .blur(blurRadius, BlurredEdgeTreatment.Unbounded)
                    .background(color, CircleShape),
            )
        }
    }
}

@Composable
private fun MusicRecordCover(
    artworkPath: String,
    title: String,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, artworkPath) {
        value = AudioArtwork.load(context, artworkPath, maxSizePx = 1024)
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        val artwork = bitmap
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun Tonearm(
    darkTheme: Boolean,
    bodyColor: Color,
    detailColor: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val restAngle by animateFloatAsState(
        targetValue = if (isPlaying) 0f else TONEARM_REST_ANGLE,
        animationSpec = tween(TONEARM_ANIMATION_MS),
        label = "music-tonearm-rest-angle",
    )
    val swing = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            var direction = 1f
            while (true) {
                swing.animateTo(
                    targetValue = direction * TONEARM_SWING_AMPLITUDE,
                    animationSpec = tween(
                        durationMillis = TONEARM_SWING_HALF_CYCLE_MS,
                        easing = FastOutSlowInEasing,
                    ),
                )
                direction *= -1f
            }
        } else {
            swing.animateTo(
                targetValue = 0f,
                animationSpec = tween(TONEARM_ANIMATION_MS),
            )
        }
    }
    val angle = restAngle + swing.value
    val pivot = TransformOrigin(
        pivotFractionX = DESIGN_TONEARM_PIVOT_X / DESIGN_TONEARM_WIDTH,
        pivotFractionY = DESIGN_TONEARM_PIVOT_Y / DESIGN_TONEARM_HEIGHT,
    )
    val rotationModifier = Modifier.graphicsLayer {
        rotationZ = angle
        transformOrigin = pivot
    }
    val shadowColor = if (darkTheme) Color.White else Color.Black

    Box(modifier = modifier) {
        Image(
            painter = painterResource(PlayerR.drawable.ic_tonearm_body),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            colorFilter = ColorFilter.tint(shadowColor),
            alpha = 0.10f,
            modifier = Modifier
                .matchParentSize()
                .then(rotationModifier)
                .blur(12.dp, BlurredEdgeTreatment.Unbounded),
        )
        Image(
            painter = painterResource(PlayerR.drawable.ic_tonearm_body),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            colorFilter = ColorFilter.tint(bodyColor),
            modifier = Modifier
                .matchParentSize()
                .then(rotationModifier),
        )
        Image(
            painter = painterResource(PlayerR.drawable.ic_tonearm_details),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            colorFilter = ColorFilter.tint(detailColor),
            modifier = Modifier
                .matchParentSize()
                .then(rotationModifier),
        )
    }
}
