@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.anilbeesetti.nextplayer.feature.books.audio

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import java.io.File

/** 与音乐迷你条同高，方便各页面按同一尺寸预留底部空间。 */
val AudiobookMiniPlayerHeight = 64.dp

/**
 * 退出阅读器后的全局听书迷你条：布局照抄 [dev.anilbeesetti.nextplayer.feature.player.ui.MusicMiniPlayer]
 * （64dp 全圆角胶囊 + 40dp 封面 + 标题 / 状态 + 操作按钮），按钮按听书场景取
 * 播放 / 暂停、停止、展开（回到阅读器并打开面板）。
 */
@Composable
fun AudiobookMiniPlayer(
    state: AudiobookState,
    title: String,
    coverFile: File?,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(AudiobookMiniPlayerHeight)
            .graphicsLayer(
                shadowElevation = with(LocalDensity.current) { 6.dp.toPx() },
                shape = CircleShape,
            ),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        // 与音乐迷你条完全一致：内层再套一个按胶囊形状裁剪的 Box，
        // 保证点击水波纹 / 内容都被裁在圆角内，阴影由外层 graphicsLayer 给出。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onExpand)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverFile != null && coverFile.exists()) {
                        AsyncImage(
                            model = coverFile,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Icon(
                            imageVector = NextIcons.Headset,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = title.ifBlank { "听书" },
                        modifier = Modifier
                            .fillMaxWidth()
                            .basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 1200),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                    val subtitle = when {
                        state.chunkText.isNotBlank() -> state.chunkText
                        state.isPlaying -> "正在朗读"
                        state.isPaused -> "已暂停"
                        // 与通知栏同理：下载准备阶段优先展示具体阶段文案，而不是笼统的「正在准备语音…」。
                        state.modelStatus is ModelStatus.Downloading ->
                            state.modelStatus.stage.shortStatus(state.modelStatus.percent)
                        state.isPreparing -> "正在准备语音…"
                        else -> "听书"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }

                if (state.isPreparing) {
                    Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                } else {
                    MiniIconButton(
                        icon = if (state.isPlaying) NextIcons.Pause else NextIcons.Play,
                        contentDescription = if (state.isPlaying) "暂停" else "播放",
                        onClick = onTogglePlay,
                    )
                }
                MiniIconButton(
                    icon = Icons.Rounded.Stop,
                    contentDescription = "停止听书",
                    onClick = onStop,
                )
                MiniIconButton(
                    icon = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "展开听书面板",
                    onClick = onExpand,
                )
            }
        }
    }
}

@Composable
private fun MiniIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}
