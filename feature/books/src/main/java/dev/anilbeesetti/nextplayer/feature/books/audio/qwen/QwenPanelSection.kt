package dev.anilbeesetti.nextplayer.feature.books.audio.qwen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookState
import dev.anilbeesetti.nextplayer.feature.books.audio.CircleIconButton
import dev.anilbeesetti.nextplayer.feature.books.audio.PanelActionButton
import java.util.Locale

/**
 * Qwen3 引擎在听书面板中的独立区块：与 Kokoro 的状态 / 音色条 / 下载弹窗完全分离，
 * 只复用面板内既有的传输按钮与主按钮样式。播放 / 暂停 / 上下句 / 停止仍走同一个 Controller。
 */
@Composable
internal fun QwenPanelSection(
    state: AudiobookState,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onVoiceSelected: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onSwitchToKokoro: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (val qwen = state.qwenStatus) {
            QwenStatus.Unsupported -> UnsupportedBlock(
                reason = QwenAvailability.unsupportedReason ?: "当前设备不支持 Qwen3 引擎",
                onSwitchToKokoro = onSwitchToKokoro,
                contentColor = contentColor,
                accentColor = accentColor,
                onAccentColor = onAccentColor,
            )

            QwenStatus.NotReady -> NotReadyBlock(
                onDownload = onDownload,
                contentColor = contentColor,
                accentColor = accentColor,
                onAccentColor = onAccentColor,
            )

            is QwenStatus.Error -> ErrorBlock(
                message = qwen.message,
                onRetry = onDownload,
                contentColor = contentColor,
                accentColor = accentColor,
                onAccentColor = onAccentColor,
            )

            is QwenStatus.Preparing -> PreparingBlock(
                status = qwen,
                onCancel = onCancelDownload,
                contentColor = contentColor,
                accentColor = accentColor,
            )

            is QwenStatus.Ready -> ReadyBlock(
                state = state,
                onTogglePlay = onTogglePlay,
                onPrevious = onPrevious,
                onNext = onNext,
                onStop = onStop,
                onVoiceSelected = onVoiceSelected,
                onPreviewVoice = onPreviewVoice,
                contentColor = contentColor,
                accentColor = accentColor,
                onAccentColor = onAccentColor,
            )
        }
    }
}

@Composable
private fun UnsupportedBlock(
    reason: String,
    onSwitchToKokoro: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Qwen3 引擎当前不可用",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = reason,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor.copy(alpha = 0.72f),
        )
        PanelActionButton(
            text = "继续使用 Kokoro 引擎",
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            onClick = onSwitchToKokoro,
        )
    }
}

@Composable
private fun NotReadyBlock(
    onDownload: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Qwen3-TTS-0.6B 本地流式语音（实验性旁路引擎）。必下组件共约 1.30GB：" +
                "运行桥接约 20MB、音频编解码器约 617MiB、主语音模型约 600MiB。" +
                "已内置 CNB 国内镜像与 GitHub 线路并发测速、自动选路和断点续传，" +
                "下载后经 SHA-256 校验，完成即可离线朗读。",
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
        )
        Text(
            text = "当前桥接为 VoiceBag qwen3-runtime-v7 预编译版本，仅用于开发联调；" +
                "Qwen 引擎暂无语速调节，读音纠错中的文本替换规则同样生效。",
            style = MaterialTheme.typography.bodySmall,
            color = contentColor.copy(alpha = 0.62f),
        )
        PanelActionButton(
            text = "下载 Qwen 语音组件并启用",
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            onClick = onDownload,
        )
    }
}

@Composable
private fun ErrorBlock(
    message: String,
    onRetry: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectionContainer {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
            )
        }
        if (message.contains("QD7F3A")) {
            OutlinedButton(
                onClick = { clipboard.setText(AnnotatedString(message)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("复制诊断详情（粘贴发给助手）")
            }
        }
        PanelActionButton(
            text = "重新下载 / 重试",
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            onClick = onRetry,
        )
    }
}

@Composable
private fun PreparingBlock(
    status: QwenStatus.Preparing,
    onCancel: () -> Unit,
    contentColor: Color,
    accentColor: Color,
) {
    val downloading = status.phase == QwenPreparePhase.DOWNLOAD
    val title = when (status.phase) {
        QwenPreparePhase.DOWNLOAD -> "${status.component.title} · ${status.percent}%"
        QwenPreparePhase.VERIFY -> "正在校验${status.component.title}的完整性…"
        QwenPreparePhase.EXTRACT -> "正在解压 Qwen 运行桥接…"
        QwenPreparePhase.LOAD -> "正在加载 Qwen 语音引擎，首次可能需要数十秒…"
    }
    val hint = when (status.phase) {
        QwenPreparePhase.DOWNLOAD -> {
            val done = formatMb(status.downloadedBytes)
            val total = formatMb(status.totalBytes)
            "已下载 $done / $total。取消后保留进度，下次自动续传。"
        }

        QwenPreparePhase.VERIFY -> "正在计算 SHA-256 摘要，确认下载完整且未被篡改，请稍候…"
        QwenPreparePhase.EXTRACT -> "正在按原始布局解压桥接 .so 与 assets 资源，请勿退出页面。"
        QwenPreparePhase.LOAD -> "正在打开 Talker 与 Codec 模型并初始化 CPU 推理后端。"
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium)
        if (downloading) {
            LinearProgressIndicator(
                progress = { status.percent / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = accentColor,
                trackColor = contentColor.copy(alpha = 0.16f),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = accentColor,
                trackColor = contentColor.copy(alpha = 0.16f),
            )
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor.copy(alpha = 0.68f),
        )
        if (downloading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(contentColor.copy(alpha = 0.08f))
                    .clickable(onClick = onCancel)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "取消下载（保留断点）",
                    color = contentColor,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun ReadyBlock(
    state: AudiobookState,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onVoiceSelected: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    QwenStatusBadges(state.qwenBackendLabel)
    QwenSessionNotice(state.qwenSessionNotice)

    Text(
        text = state.chunkText.ifBlank {
            if (state.isPreparing) "正在准备 Qwen 语音…" else "Qwen3 就绪，点击播放从当前位置朗读"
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

    QwenVoiceChipRow(
        selectedVoiceId = state.qwenVoiceId,
        previewingVoiceId = state.previewingQwenVoiceId,
        onSelect = onVoiceSelected,
        onPreview = onPreviewVoice,
        contentColor = contentColor,
        accentColor = accentColor,
        onAccentColor = onAccentColor,
    )
}

/**
 * Qwen 状态标签：播放通路、CPU 后端、GPU 后端。
 * GPU 模式下 native 仍会保留 CPU 后端用于调度/回退；label=null 时不占位。
 */
@Composable
private fun QwenStatusBadges(label: String?) {
    if (label.isNullOrBlank()) return

    val gpu = label.contains("Vulkan0", ignoreCase = true) ||
        label.contains("GPU", ignoreCase = true) ||
        label.contains("OpenCL", ignoreCase = true)
    val session = label.contains("连续会话")

    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QwenStatusTag(
            text = if (session) "连续会话" else "逐句通路",
            containerColor = if (session) {
                Color(0xFF2F6FED).copy(alpha = 0.14f)
            } else {
                Color(0xFF8A8A8A).copy(alpha = 0.16f)
            },
            textColor = if (session) Color(0xFF2457C5) else Color(0xFF5F6368),
        )
        QwenStatusTag(
            text = "CPU已启用",
            containerColor = Color(0xFF8A8A8A).copy(alpha = 0.16f),
            textColor = Color(0xFF5F6368),
        )
        QwenStatusTag(
            text = if (gpu) "GPU已启用" else "GPU未启用",
            containerColor = if (gpu) {
                Color(0xFF2E9E5B).copy(alpha = 0.14f)
            } else {
                Color(0xFF8A8A8A).copy(alpha = 0.16f)
            },
            textColor = if (gpu) Color(0xFF1E8E4F) else Color(0xFF5F6368),
        )
    }
}

@Composable
private fun QwenStatusTag(
    text: String,
    containerColor: Color,
    textColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun QwenSessionNotice(notice: String?) {
    if (notice.isNullOrBlank()) return
    SelectionContainer {
        Text(
            text = notice,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFB26A00),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QwenVoiceChipRow(
    selectedVoiceId: String,
    previewingVoiceId: String?,
    onSelect: (String) -> Unit,
    onPreview: (String) -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QwenVoice.entries.forEach { voice ->
            val selected = voice.id == selectedVoiceId
            val previewing = voice.id == previewingVoiceId
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) accentColor.copy(alpha = 0.16f)
                        else contentColor.copy(alpha = 0.06f),
                    )
                    .clickable { onSelect(voice.id) }
                    .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${voice.displayName} · ${voice.languageTag}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) accentColor else contentColor.copy(alpha = 0.82f),
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (previewing) accentColor else accentColor.copy(alpha = 0.12f))
                        .clickable { onPreview(voice.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (previewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = if (previewing) "停止试听" else "试听 ${voice.displayName}",
                        tint = if (previewing) onAccentColor else accentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    if (bytes <= 0L) return "0MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2fGB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.0fMB", mb)
    }
}
