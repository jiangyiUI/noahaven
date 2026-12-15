package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.media.services.AudioArtwork
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalDarkTheme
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
    modifier: Modifier = Modifier,
) {
    val darkTheme = LocalDarkTheme.current
    val primaryContainer = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer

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
            darkTheme = darkTheme,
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
                .graphicsLayer { rotationZ = rotation.value },
        ) {
            Image(
                painter = painterResource(
                    if (darkTheme) PlayerR.drawable.ic_record_black else PlayerR.drawable.ic_record_white,
                ),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )

            RecordGlowLayer(
                color = primaryContainer.copy(alpha = 0.40f),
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

@Composable
private fun RecordShadow(
    size: Dp,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val shadowColor = if (darkTheme) Color.White else Color.Black
    Image(
        painter = painterResource(
            if (darkTheme) PlayerR.drawable.ic_record_black else PlayerR.drawable.ic_record_white,
        ),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = ColorFilter.tint(shadowColor),
        alpha = 0.03f,
        modifier = modifier
            .size(size)
            .blur(18.dp, BlurredEdgeTreatment.Unbounded),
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
