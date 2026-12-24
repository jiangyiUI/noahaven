package dev.anilbeesetti.nextplayer.feature.books.audio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenAvailability
import dev.anilbeesetti.nextplayer.feature.books.audio.qwen.QwenPanelSection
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
    onToggleVoiceEnabled: (Int) -> Unit,
    onPreviewVoice: (Int) -> Unit,
    onStopPreview: () -> Unit,
    onDownloadModel: (ModelDownloadMirror?) -> Unit,
    onCancelModelDownload: () -> Unit,
    onSavePronunciationRule: (PronunciationRule) -> Unit,
    onDeletePronunciationRule: (String) -> Unit,
    onTogglePronunciationRule: (String, Boolean) -> Unit,
    onSetDefaultsMaster: (Boolean) -> Unit,
    onClearCustomPronunciationRules: () -> Unit,
    onResetPronunciationRules: () -> Unit,
    onImportPronunciationRules: (String, Boolean) -> Unit,
    exportPronunciationRules: () -> String,
    onClearPronunciationNotice: () -> Unit,
    // Qwen3 旁路引擎回调：均带默认空实现，避免影响其他潜在预览调用点；ReaderScreen 会传入真实实现。
    onEngineSelected: (AudiobookEngineKind) -> Unit = {},
    onQwenVoiceSelected: (String) -> Unit = {},
    onPreviewQwenVoice: (String) -> Unit = {},
    onDownloadQwen: () -> Unit = {},
    onCancelQwenDownload: () -> Unit = {},
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onAccentColor: Color = Color.White,
) {
    // 「更多音色」全量选择底部弹窗的可见性仅属于面板 UI 状态，不进入 AudiobookState。
    var showVoiceSheet by remember { mutableStateOf(false) }
    // 读音纠错弹窗同理：纯粹的规则管理界面，不参与播放状态机。
    var showPronunciationSheet by remember { mutableStateOf(false) }
    // 下载线路选择 / 下载进度弹窗：用户主动点「选择线路」后出现，下载完成自动关闭。
    var showModelSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.modelStatus) {
        if (state.modelStatus is ModelStatus.Ready) showModelSheet = false
    }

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
                // 入口胶囊：与阅读器目录面板的「正序 / 重新分章」同款样式（全圆角、主题色淡底）。
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.12f))
                        .clickable { showPronunciationSheet = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "读音纠错",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        maxLines = 1,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                CircleIconButton(
                    icon = NextIcons.Minimize,
                    contentDescription = "收起听书面板",
                    onClick = onClose,
                    tint = contentColor,
                )
            }

            // 三引擎切换条：系统 TTS（默认快速通路）/ Qwen3（自然质量）/ Kokoro（离线兜底）。
            EngineSwitchRow(
                current = state.engineKind,
                qwenSupported = QwenAvailability.isSupported,
                onSelect = onEngineSelected,
                contentColor = contentColor,
                accentColor = accentColor,
                onAccentColor = onAccentColor,
            )

            if (state.engineKind == AudiobookEngineKind.SYSTEM) {
                SystemPanelSection(
                    state = state,
                    onTogglePlay = onTogglePlay,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onStop = onStop,
                    onSpeedSelected = onSpeedSelected,
                    contentColor = contentColor,
                    accentColor = accentColor,
                )
            } else if (state.engineKind == AudiobookEngineKind.QWEN) {
                QwenPanelSection(
                    state = state,
                    onTogglePlay = onTogglePlay,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onStop = onStop,
                    onVoiceSelected = onQwenVoiceSelected,
                    onPreviewVoice = onPreviewQwenVoice,
                    onDownload = onDownloadQwen,
                    onCancelDownload = onCancelQwenDownload,
                    onSwitchToKokoro = { onEngineSelected(AudiobookEngineKind.KOKORO) },
                    contentColor = contentColor,
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                )
            } else {
            val status = state.modelStatus
            when (status) {
                is ModelStatus.Downloading -> {
                    val stage = status.stage
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (stage == ModelPrepareStage.DOWNLOAD) {
                                "${stage.panelTitle} ${status.percent}%"
                            } else {
                                stage.panelTitle
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (stage.indeterminate) {
                            // 校验 / 解压 / 引擎加载没有可靠百分比，用循环进度条明确表示「仍在工作」，
                            // 避免用户在 100% 的静止条前误以为应用卡死。
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = accentColor,
                                trackColor = contentColor.copy(alpha = 0.16f),
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { status.percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                // 与语速滑杆同一套配色：激活段用阅读器主题色，轨道用正文色低透明。
                                color = accentColor,
                                trackColor = contentColor.copy(alpha = 0.16f),
                            )
                        }
                        Text(
                            text = stage.panelHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.68f),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ModelDownloadPill(
                                text = "线路 / 进度",
                                filled = true,
                                onClick = { showModelSheet = true },
                                contentColor = contentColor,
                                accentColor = accentColor,
                                onAccentColor = onAccentColor,
                                modifier = Modifier.weight(1f),
                            )
                            ModelDownloadPill(
                                text = "取消下载",
                                filled = false,
                                enabled = stage == ModelPrepareStage.DOWNLOAD,
                                onClick = onCancelModelDownload,
                                contentColor = contentColor,
                                accentColor = accentColor,
                                onAccentColor = onAccentColor,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                is ModelStatus.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = status.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ModelDownloadPill(
                                text = "选择线路",
                                filled = true,
                                onClick = { showModelSheet = true },
                                contentColor = contentColor,
                                accentColor = accentColor,
                                onAccentColor = onAccentColor,
                                modifier = Modifier.weight(1f),
                            )
                            ModelDownloadPill(
                                text = "自动重试",
                                filled = false,
                                onClick = onTogglePlay,
                                contentColor = contentColor,
                                accentColor = accentColor,
                                onAccentColor = onAccentColor,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                ModelStatus.NotReady -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "首次使用需下载约 350MB 的 Kokoro 中文语音模型（FP32 完整包，非 int8）。可自行选择直连或国内镜像，下载慢时能取消、换线，之后可离线朗读。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        PanelActionButton(
                            text = "选择线路并下载",
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            onClick = { showModelSheet = true },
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

                    VoiceChipRow(
                        voices = AudiobookVoices.optionsFor(state.enabledSids),
                        selectedSid = state.sid,
                        onSelect = onVoiceSelected,
                        onMore = { showVoiceSheet = true },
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

            // 「更多音色」与「Kokoro 下载线路」弹窗只属于 Kokoro 引擎；Qwen 使用独立区块与下载流程。
            if (showVoiceSheet && state.engineKind == AudiobookEngineKind.KOKORO) {
                VoicePickerSheet(
                    enabledSids = state.enabledSids,
                    selectedSid = state.sid,
                    previewingSid = state.previewingSid,
                    onToggle = onToggleVoiceEnabled,
                    onPreview = onPreviewVoice,
                    onSelect = { sid ->
                        // 点整行 = 直接使用该音色；若尚未勾选，先加入横向音色条再选中。
                        if (sid !in state.enabledSids) onToggleVoiceEnabled(sid)
                        onVoiceSelected(sid)
                    },
                    onDismiss = {
                        showVoiceSheet = false
                        // 关闭弹窗即停止试听，避免弹窗消失后试听声音仍在播放。
                        onStopPreview()
                    },
                    containerColor = containerColor,
                    contentColor = contentColor,
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                )
            }

            if (showModelSheet && state.engineKind == AudiobookEngineKind.KOKORO) {
                ModelDownloadSheet(
                    status = state.modelStatus,
                    onStart = onDownloadModel,
                    onCancel = onCancelModelDownload,
                    onDismiss = { showModelSheet = false },
                    containerColor = containerColor,
                    contentColor = contentColor,
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                )
            }

            if (showPronunciationSheet) {
                PronunciationSheet(
                    rules = state.pronunciationRules,
                    defaultsMaster = state.defaultsMasterEnabled,
                    notice = state.pronunciationNotice,
                    onSave = onSavePronunciationRule,
                    onDelete = onDeletePronunciationRule,
                    onToggleEnabled = onTogglePronunciationRule,
                    onSetDefaultsMaster = onSetDefaultsMaster,
                    onClearCustom = onClearCustomPronunciationRules,
                    onReset = onResetPronunciationRules,
                    onImport = onImportPronunciationRules,
                    exportText = exportPronunciationRules,
                    onClearNotice = onClearPronunciationNotice,
                    onDismiss = { showPronunciationSheet = false },
                    containerColor = containerColor,
                    contentColor = contentColor,
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                )
            }
        }
    }
}

@Composable
private fun SystemPanelSection(
    state: AudiobookState,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onSpeedSelected: (Float) -> Unit,
    contentColor: Color,
    accentColor: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val status = state.systemTtsStatus
        val statusText = when {
            state.chunkText.isNotBlank() -> state.chunkText
            status is SystemTtsStatus.Initializing -> "正在准备系统语音…"
            status is SystemTtsStatus.Unavailable -> status.message
            state.isPreparing -> "正在准备语音…"
            else -> "系统 TTS 就绪，点击播放从当前位置开始朗读"
        }

        Text(
            text = statusText,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = if (status is SystemTtsStatus.Unavailable) {
                MaterialTheme.colorScheme.error
            } else if (state.chunkText.isBlank()) {
                contentColor.copy(alpha = 0.68f)
            } else {
                contentColor
            },
        )

        if (status is SystemTtsStatus.Ready) {
            Text(
                text = "系统音色：${status.languageLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.58f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        state.error?.takeIf { it.isNotBlank() }?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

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

        SpeedSlider(
            speed = state.speed,
            onSpeedSelected = onSpeedSelected,
            contentColor = contentColor,
            accentColor = accentColor,
        )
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

/**
 * 音色横向滑动条：只展示用户在弹窗中勾选的音色，末尾固定一个「更多音色」入口。
 * 标签短（2–5 个汉字），不使用 weight 均分，数量多时可左右滑动，选中态用主题色描底。
 */
@Composable
private fun VoiceChipRow(
    voices: List<VoiceOption>,
    selectedSid: Int,
    onSelect: (Int) -> Unit,
    onMore: () -> Unit,
    contentColor: Color,
    accentColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        voices.forEach { voice ->
            val selected = voice.sid == selectedSid
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) accentColor.copy(alpha = 0.16f)
                        else contentColor.copy(alpha = 0.06f),
                    )
                    .clickable { onSelect(voice.sid) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = voice.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) accentColor else contentColor.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(accentColor.copy(alpha = 0.10f))
                .clickable(onClick = onMore)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Apps,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "更多音色",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * 全量音色选择底部弹窗：与阅读器目录 / 章节规则等面板完全同款的 MD3 ModalBottomSheet——
 * 默认顶部大圆角、顶部拖拽条，点 scrim、下滑或返回键关闭。按「精选 / 更多女声 / 更多男声」
 * 分组列出 Kokoro v1.1 全部 103 个音色；每行勾选框决定是否进入横向音色条，右侧按钮试听，
 * 点击整行直接选用。配色全部沿用阅读器主题，跟随阅读器主题变化。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoicePickerSheet(
    enabledSids: Set<Int>,
    selectedSid: Int,
    previewingSid: Int?,
    onToggle: (Int) -> Unit,
    onPreview: (Int) -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = containerColor,
        contentColor = contentColor,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = contentColor.copy(alpha = 0.40f)) },
    ) {
        // 横向 20dp、底部 24dp 的内边距与 ChapterRuleListSheet / ReaderTocSheet 保持一致；
        // 导航栏 inset 由 ModalBottomSheet 的 contentWindowInsets 默认处理。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "选择音色",
                style = TextStyle(
                    color = contentColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Text(
                text = "精选 6 个音色默认显示在音色条上；其余按女声 / 男声顺序编号，勾选后也会加入音色条，可左右滑动切换。",
                style = TextStyle(
                    color = contentColor.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                ),
                modifier = Modifier.padding(bottom = 10.dp),
            )

            // 与阅读器目录 sheet 相同的做法：标题 / 说明固定，列表最高 520dp 后内部滚动；
            // 小屏手机上 ModalBottomSheet 给的最大高度会进一步收口，列表不会顶出屏幕。
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "voice_header_featured") {
                    VoiceGroupHeader(
                        title = "精选音色（${AudiobookVoices.featured.size}）",
                        contentColor = contentColor,
                    )
                }
                items(AudiobookVoices.featured, key = { "featured_${it.sid}" }) { voice ->
                    VoicePickerRow(
                        voice = voice,
                        checked = voice.sid in enabledSids,
                        selected = voice.sid == selectedSid,
                        previewing = voice.sid == previewingSid,
                        onToggle = { onToggle(voice.sid) },
                        onPreview = { onPreview(voice.sid) },
                        onSelect = { onSelect(voice.sid) },
                        contentColor = contentColor,
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                    )
                }
                item(key = "voice_header_female") {
                    VoiceGroupHeader(
                        title = "更多女声（${AudiobookVoices.femaleVoices.size}）",
                        contentColor = contentColor,
                    )
                }
                items(AudiobookVoices.femaleVoices, key = { "female_${it.sid}" }) { voice ->
                    VoicePickerRow(
                        voice = voice,
                        checked = voice.sid in enabledSids,
                        selected = voice.sid == selectedSid,
                        previewing = voice.sid == previewingSid,
                        onToggle = { onToggle(voice.sid) },
                        onPreview = { onPreview(voice.sid) },
                        onSelect = { onSelect(voice.sid) },
                        contentColor = contentColor,
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                    )
                }
                item(key = "voice_header_male") {
                    VoiceGroupHeader(
                        title = "更多男声（${AudiobookVoices.maleVoices.size}）",
                        contentColor = contentColor,
                    )
                }
                items(AudiobookVoices.maleVoices, key = { "male_${it.sid}" }) { voice ->
                    VoicePickerRow(
                        voice = voice,
                        checked = voice.sid in enabledSids,
                        selected = voice.sid == selectedSid,
                        previewing = voice.sid == previewingSid,
                        onToggle = { onToggle(voice.sid) },
                        onPreview = { onPreview(voice.sid) },
                        onSelect = { onSelect(voice.sid) },
                        contentColor = contentColor,
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceGroupHeader(title: String, contentColor: Color) {
    Text(
        text = title,
        style = TextStyle(
            color = contentColor.copy(alpha = 0.62f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        // 外层 Column 已有 20dp 横向边距，这里只需与行内勾选框的起始内边距对齐。
        modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
    )
}

@Composable
private fun VoicePickerRow(
    voice: VoiceOption,
    checked: Boolean,
    selected: Boolean,
    previewing: Boolean,
    onToggle: () -> Unit,
    onPreview: () -> Unit,
    onSelect: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    // 行容器与阅读器目录 / 规则列表统一：12dp 圆角，选中行铺 accent 10% 底色，无水波纹之外的描边。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accentColor.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(
                checkedColor = accentColor,
                uncheckedColor = contentColor.copy(alpha = 0.55f),
                checkmarkColor = onAccentColor,
            ),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = voice.displayName,
                    style = TextStyle(
                        color = if (selected) accentColor else contentColor,
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                if (selected) {
                    Text(
                        text = "使用中",
                        style = TextStyle(
                            color = accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.padding(start = 8.dp),
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = "${voice.rawName} · sid ${voice.sid}",
                style = TextStyle(
                    color = contentColor.copy(alpha = 0.50f),
                    fontSize = 11.sp,
                ),
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (previewing) accentColor else accentColor.copy(alpha = 0.12f))
                .clickable(onClick = onPreview),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (previewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = if (previewing) "停止试听" else "试听 ${voice.displayName}",
                tint = if (previewing) onAccentColor else accentColor,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun PanelActionButton(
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
internal fun CircleIconButton(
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

/**
 * 系统 TTS / Qwen3 / Kokoro 引擎切换条。Qwen 不支持的设备上仍允许点入，由 QwenPanelSection
 * 展示具体不支持原因，而不是静默禁用导致用户找不到 Qwen 状态。
 *
 * 每个 Tab 两行：第一行是引擎名，第二行是定位标签；三列等宽，保证一屏内放下。
 */
@Composable
private fun EngineSwitchRow(
    current: AudiobookEngineKind,
    qwenSupported: Boolean,
    onSelect: (AudiobookEngineKind) -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(contentColor.copy(alpha = 0.06f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        EngineTab(
            title = "系统",
            subtitle = "默认",
            selected = current == AudiobookEngineKind.SYSTEM,
            onClick = { onSelect(AudiobookEngineKind.SYSTEM) },
            contentColor = contentColor,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            modifier = Modifier.weight(1f),
        )
        EngineTab(
            title = "Qwen3",
            subtitle = if (qwenSupported) "自然" else "不可用",
            selected = current == AudiobookEngineKind.QWEN,
            onClick = { onSelect(AudiobookEngineKind.QWEN) },
            contentColor = contentColor,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            modifier = Modifier.weight(1f),
        )
        EngineTab(
            title = "kokoro",
            subtitle = "兜底",
            selected = current == AudiobookEngineKind.KOKORO,
            onClick = { onSelect(AudiobookEngineKind.KOKORO) },
            contentColor = contentColor,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun EngineTab(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accentColor else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (selected) onAccentColor else contentColor.copy(alpha = 0.82f),
            maxLines = 1,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = if (selected) onAccentColor.copy(alpha = 0.82f)
            else contentColor.copy(alpha = 0.58f),
            maxLines = 1,
        )
    }
}
