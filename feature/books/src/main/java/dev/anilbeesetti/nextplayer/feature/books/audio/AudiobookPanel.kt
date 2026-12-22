package dev.anilbeesetti.nextplayer.feature.books.audio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import java.util.Locale
import kotlin.math.roundToInt

private val BottomSafeInsetMin = 24.dp

@Composable
fun AudiobookPanel(
    state: AudiobookState,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onClose: () -> Unit,
    onVoiceSelected: (Int) -> Unit,
    onSpeedSelected: (Float) -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onAccentColor: Color = Color.White,
) {
    // 底部必须避开手势胶囊 / 三键导航：bottomInset 是进入阅读页时冻结的导航栏高度；
    // 再用 24dp 保底，防止个别机型首帧 inset 尚未分发（冻结为 0）时按钮贴边、与系统返回手势抢触。
    val effectiveBottomInset = if (bottomInset > BottomSafeInsetMin) bottomInset else BottomSafeInsetMin

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.10f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 12.dp + effectiveBottomInset,
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "听书",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .weight(1f),
                )
                CircleIconButton(
                    icon = NextIcons.Minimize,
                    contentDescription = "收起听书面板",
                    onClick = onClose,
                    tint = contentColor,
                )
            }

            val status = state.modelStatus
            when (status) {
                is ModelStatus.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "正在下载离线语音模型 ${status.percent}%",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(
                            progress = { status.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "模型约 113MB，仅首次使用需要下载。",
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.68f),
                        )
                    }
                }

                is ModelStatus.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = status.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        PanelActionButton(
                            text = "重试下载",
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            onClick = onTogglePlay,
                        )
                    }
                }

                ModelStatus.NotReady -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "首次使用需下载约 113MB 的本地中文语音模型，之后可离线朗读。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        PanelActionButton(
                            text = "下载并开始听书",
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            onClick = onTogglePlay,
                        )
                    }
                }

                ModelStatus.Ready -> {
                    Text(
                        text = state.chunkText.ifBlank {
                            if (state.isPreparing) "正在准备语音…" else "点击播放，从当前阅读位置开始朗读"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (state.chunkText.isBlank()) {
                            contentColor.copy(alpha = 0.68f)
                        } else {
                            contentColor
                        },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircleIconButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "上一句",
                            onClick = onPrevious,
                            tint = contentColor,
                        )
                        CircleIconButton(
                            icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "暂停" else "播放",
                            onClick = onTogglePlay,
                            tint = accentColor,
                            containerColor = accentColor.copy(alpha = 0.14f),
                            large = true,
                        )
                        CircleIconButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "下一句",
                            onClick = onNext,
                            tint = contentColor,
                        )
                        CircleIconButton(
                            icon = Icons.Rounded.Stop,
                            contentDescription = "停止",
                            onClick = onStop,
                            tint = contentColor,
                        )
                    }

                    OptionRow(
                        options = AudiobookVoices.options.map { it.label },
                        selectedIndex = AudiobookVoices.options.indexOfFirst { it.sid == state.sid },
                        onSelected = { index ->
                            AudiobookVoices.options.getOrNull(index)?.let { onVoiceSelected(it.sid) }
                        },
                        contentColor = contentColor,
                        accentColor = accentColor,
                    )

                    SpeedSlider(
                        speed = state.speed,
                        onSpeedSelected = onSpeedSelected,
                        contentColor = contentColor,
                        accentColor = accentColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedSlider(
    speed: Float,
    onSpeedSelected: (Float) -> Unit,
    contentColor: Color,
    accentColor: Color,
) {
    // 拖动过程只更新本地滑杆，松手才提交：提交语速会重启当前句的合成与播放，
    // 若逐帧提交，朗读会一直卡在句首反复重来。
    var sliderValue by remember { mutableFloatStateOf(speed) }
    LaunchedEffect(speed) { sliderValue = speed }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "语速",
                style = MaterialTheme.typography.labelMedium,
                color = contentColor.copy(alpha = 0.78f),
            )
            Text(
                text = String.format(Locale.US, "%.2f×", sliderValue),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                textAlign = TextAlign.End,
            )
        }
        Slider(
            value = sliderValue,
            onValueChange = { sliderValue = (it * 100f).roundToInt() / 100f },
            onValueChangeFinished = { onSpeedSelected(sliderValue) },
            valueRange = SPEED_MIN..SPEED_MAX,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = contentColor.copy(alpha = 0.16f),
            ),
        )
    }
}

@Composable
private fun OptionRow(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    contentColor: Color,
    accentColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) accentColor.copy(alpha = 0.16f)
                        else contentColor.copy(alpha = 0.06f),
                    )
                    .clickable { onSelected(index) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) accentColor else contentColor.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PanelActionButton(
    text: String,
    accentColor: Color,
    onAccentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accentColor)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = onAccentColor,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    large: Boolean = false,
) {
    val size = if (large) 52.dp else 42.dp
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(if (large) 28.dp else 23.dp),
        )
    }
}

// 语速可连续调节：下限 0.4×（≈2.7 字/秒），上限 1.5× 留给快读。
private const val SPEED_MIN = 0.4f
private const val SPEED_MAX = 1.5f
