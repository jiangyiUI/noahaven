package dev.anilbeesetti.nextplayer.feature.player.ui.controls

import androidx.annotation.OptIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.Chapter
import dev.anilbeesetti.nextplayer.feature.player.LocalUseMaterialYouControls
import dev.anilbeesetti.nextplayer.feature.player.state.currentChapterIndex

@OptIn(
    ExperimentalMaterial3Api::class,
    UnstableApi::class,
)
@Composable
internal fun PlayerSeekbar(
    modifier: Modifier = Modifier,
    position: Float,
    duration: Float,
    chapters: List<Chapter>,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    isPlaying: Boolean = true,
) {
    val hapticFeedback = LocalHapticFeedback.current
    val currentOnSeekFinished by rememberUpdatedState(newValue = onSeekFinished)
    var isScrubbing by remember { mutableStateOf(value = false) }
    var lastSeekChapterIndex by remember(chapters) { mutableStateOf<Int?>(value = null) }
    val onValueChange: (Float) -> Unit = { value ->
        isScrubbing = true
        val chapterIndex = chapters.currentChapterIndex(value.toLong())
        val previousChapterIndex =
            lastSeekChapterIndex ?: chapters.currentChapterIndex(position.toLong())
        if (chapterIndex != previousChapterIndex) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        lastSeekChapterIndex = chapterIndex
        onSeek(value)
    }
    val onValueChangeFinished = {
        lastSeekChapterIndex = null
        if (isScrubbing) {
            isScrubbing = false
            currentOnSeekFinished()
        }
    }
    val useMaterialYouControls = LocalUseMaterialYouControls.current
    DisposableEffect(key1 = useMaterialYouControls) {
        // Controls can disappear or change style before a pointer/key release reaches the slider.
        onDispose { onValueChangeFinished() }
    }
    var isFocused by remember { mutableStateOf(value = false) }
    val focusModifier = modifier
        .fillMaxWidth()
        .onFocusChanged {
            if (isFocused && !it.isFocused) onValueChangeFinished()
            isFocused = it.isFocused
        }
    CompositionLocalProvider(value = LocalLayoutDirection provides LayoutDirection.Ltr) {
        if (useMaterialYouControls) {
            MaterialYouSlider(
                modifier = focusModifier,
                isFocused = isFocused,
                chapters = chapters,
                value = position,
                valueRange = 0f..(duration.takeIf { it > 0 } ?: 0f),
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                isPlaying = isPlaying,
            )
        } else {
            SimpleSlider(
                modifier = focusModifier,
                isFocused = isFocused,
                chapters = chapters,
                value = position,
                valueRange = 0f..(duration.takeIf { it > 0 } ?: 0f),
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                isPlaying = isPlaying,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaterialYouSlider(
    modifier: Modifier = Modifier,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    isFocused: Boolean = false,
    chapters: List<Chapter> = emptyList(),
    isPlaying: Boolean = true,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val interactionSource = remember { MutableInteractionSource() }
    val trackHeight = 10.dp
    val thumbWidth = 4.dp
    val focusedThumbWidth by animateDpAsState(
        targetValue = if (isFocused) 10.dp else thumbWidth,
        label = "thumbWidth",
    )
    val focusedThumbHeight by animateDpAsState(
        targetValue = if (isFocused) 24.dp else 20.dp,
        label = "thumbHeight",
    )

    Slider(
        value = value,
        valueRange = valueRange,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interactionSource,
        modifier = modifier.size(24.dp),
        track = { sliderState ->
            val disabledAlpha = 0.4f
            val wavePhase by rememberInfiniteTransition(label = "video-seek-wave")
                .animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        tween(durationMillis = 1600, easing = LinearEasing),
                    ),
                    label = "video-seek-wave-phase",
                )

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height = trackHeight)
                    .chapterGaps(
                        chapters = chapters,
                        valueRange.endInclusive,
                    ),
            ) {
                val min = sliderState.valueRange.start
                val max = sliderState.valueRange.endInclusive
                val range = (max - min).takeIf { it > 0f } ?: 1f
                val playedFraction = ((sliderState.value - min) / range).coerceIn(
                    minimumValue = 0f,
                    maximumValue = 1f,
                )
                drawWavyTrack(
                    playedFraction = playedFraction,
                    activeColor = primaryColor,
                    inactiveColor = primaryColor.copy(alpha = disabledAlpha),
                    phase = wavePhase,
                    animated = isPlaying,
                )
            }
        },
        thumb = {
            Box(
                modifier = Modifier
                    .width(width = focusedThumbWidth)
                    .height(height = focusedThumbHeight)
                    .background(
                        color = primaryColor,
                        shape = CircleShape,
                    )
                    .then(
                        other = if (isFocused) {
                            Modifier.border(
                                2.dp,
                                Color.White,
                                shape = CircleShape,
                            )
                        } else {
                            Modifier
                        },
                    ),
            )
        },
    )
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleSlider(
    modifier: Modifier = Modifier,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    isFocused: Boolean = false,
    chapters: List<Chapter> = emptyList(),
    isPlaying: Boolean = true,
) {
    val thumbSize by animateDpAsState(
        targetValue = if (isFocused) 22.dp else 16.dp,
        label = "thumbSize",
    )
    val activeColor = MaterialTheme.colorScheme.primary
    val wavePhase by rememberInfiniteTransition(label = "video-seek-wave-simple")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(durationMillis = 1600, easing = LinearEasing),
            ),
            label = "video-seek-wave-simple-phase",
        )
    Slider(
        value = value,
        valueRange = valueRange,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier.height(24.dp),
        thumb = {
            Box(
                modifier = Modifier
                    .size(size = thumbSize)
                    .shadow(
                        4.dp,
                        shape = CircleShape,
                    )
                    .background(Color.White)
                    .then(
                        other = if (isFocused) {
                            Modifier.border(
                                2.dp,
                                MaterialTheme.colorScheme.primary,
                                shape = CircleShape,
                            )
                        } else {
                            Modifier
                        },
                    ),
            )
        },
        track = { sliderState ->
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .chapterGaps(
                        chapters = chapters,
                        valueRange.endInclusive,
                    ),
            ) {
                val min = sliderState.valueRange.start
                val max = sliderState.valueRange.endInclusive
                val range = (max - min).takeIf { it > 0f } ?: 1f
                val playedFraction = ((sliderState.value - min) / range).coerceIn(0f, 1f)
                drawWavyTrack(
                    playedFraction = playedFraction,
                    activeColor = activeColor,
                    inactiveColor = Color.White.copy(alpha = 0.5f),
                    phase = wavePhase,
                    animated = isPlaying,
                )
            }
        },
    )
}

private fun DrawScope.drawWavyTrack(
    playedFraction: Float,
    activeColor: Color,
    inactiveColor: Color,
    phase: Float,
    animated: Boolean,
) {
    val centerY = size.height / 2f
    val strokeWidth = 4.dp.toPx()
    val amplitude = 3.dp.toPx()
    val wavelength = 40.dp.toPx()
    val gap = 6.dp.toPx()
    val progressX = size.width * playedFraction.coerceIn(0f, 1f)
    val trackStartX = (progressX + gap).coerceAtMost(size.width)
    drawLine(
        color = inactiveColor,
        start = Offset(trackStartX, centerY),
        end = Offset(size.width, centerY),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    if (progressX <= 1f) return
    if (!animated) {
        drawLine(
            color = activeColor,
            start = Offset(0f, centerY),
            end = Offset(progressX, centerY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        return
    }
    val path = Path()
    var x = 0f
    while (x <= progressX) {
        val y = centerY + amplitude * sin(
            (2f * PI * (x + phase * wavelength) / wavelength).toFloat(),
        )
        if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
        x += 2f
    }
    drawPath(
        path = path,
        color = activeColor,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
    )
}

@OptIn(UnstableApi::class)
private fun Modifier.chapterGaps(chapters: List<Chapter>, duration: Float): Modifier =
    drawWithCache {
        val gaps = Path()
        if (duration > 0f) {
            val halfGap = 1.5.dp.toPx()
            chapters.forEach { chapter ->
                if (chapter.startTimeMs > 0 && chapter.startTimeMs < duration) {
                    val x = size.width * (chapter.startTimeMs / duration)
                    gaps.addRect(
                        rect = Rect(
                            left = x - halfGap,
                            top = 0f,
                            right = x + halfGap,
                            size.height,
                        ),
                    )
                }
            }
        }
        onDrawWithContent {
            clipPath(
                path = gaps,
                ClipOp.Difference,
            ) { this@onDrawWithContent.drawContent() }
        }
    }
