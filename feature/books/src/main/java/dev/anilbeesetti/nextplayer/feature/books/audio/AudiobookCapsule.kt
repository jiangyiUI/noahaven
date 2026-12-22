package dev.anilbeesetti.nextplayer.feature.books.audio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons

/**
 * 阅读页底部页脚中央的听书胶囊：播放 / 暂停、停止、展开。
 * 高度略大于页脚行，挂载时按 PageBottomPadding + (PageFooterHeight - 胶囊高) / 2 取底边距，
 * 使胶囊中心与页码 / 百分比页脚行中心对齐。
 */
val AudiobookCapsuleHeight = 40.dp

@Composable
fun AudiobookCapsule(
    isPlaying: Boolean,
    isPreparing: Boolean,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onAccentColor: Color = Color.White,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = accentColor,
        contentColor = onAccentColor,
        shadowElevation = 8.dp,
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .height(AudiobookCapsuleHeight)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPreparing) {
                Box(
                    modifier = Modifier.size(CapsuleButtonSize),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = onAccentColor,
                        strokeWidth = 2.dp,
                    )
                }
            } else {
                CapsuleIcon(
                    icon = if (isPlaying) NextIcons.Pause else NextIcons.Play,
                    contentDescription = if (isPlaying) "暂停朗读" else "继续朗读",
                    onClick = onTogglePlay,
                    tint = onAccentColor,
                )
            }
            CapsuleIcon(
                icon = Icons.Rounded.Stop,
                contentDescription = "停止听书",
                onClick = onStop,
                tint = onAccentColor,
            )
            CapsuleIcon(
                icon = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "展开听书面板",
                onClick = onExpand,
                tint = onAccentColor,
            )
        }
    }
}

private val CapsuleButtonSize = 38.dp

@Composable
private fun CapsuleIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color,
) {
    Box(
        modifier = Modifier
            .size(CapsuleButtonSize)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}
