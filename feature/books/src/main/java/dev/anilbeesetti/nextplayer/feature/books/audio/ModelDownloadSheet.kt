package dev.anilbeesetti.nextplayer.feature.books.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * 语音模型下载线路选择弹窗：与读音纠错 / 音色选择一致的阅读器 MD3 ModalBottomSheet。
 *
 * 用户可显式选择直连、内置镜像或自定义前缀；下载中展示字节进度并允许取消，
 * 觉得当前线路慢时可直接在同一弹窗里换线重下。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelDownloadSheet(
    status: ModelStatus,
    onStart: (ModelDownloadMirror?) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    val downloading = status as? ModelStatus.Downloading
    val errorMessage = (status as? ModelStatus.Error)?.message
    val canChooseLine = downloading == null ||
        downloading.stage == ModelPrepareStage.DOWNLOAD

    var selectedId by remember {
        // 与更新模块一致：优先恢复本次下载线路 / 进程内上次选择；否则默认第一条「GitHub 直连」。
        mutableStateOf(
            downloading?.mirrorId
                ?: ModelDownloadMirrors.lastMirrorId
                ?: ModelDownloadMirrors.builtIn.first().id,
        )
    }
    var customUrl by remember { mutableStateOf(ModelDownloadMirrors.lastCustomUrl) }
    val customInvalid = selectedId == ModelDownloadMirrors.CUSTOM_ID && customUrl.isBlank()

    fun submit() {
        val mirror = when (selectedId) {
            ModelDownloadMirrors.AUTO_ID -> null

            ModelDownloadMirrors.CUSTOM_ID ->
                ModelDownloadMirrors.resolveCustom(customUrl) ?: return

            else -> ModelDownloadMirrors.byId(selectedId) ?: return
        }

        ModelDownloadMirrors.lastMirrorId = selectedId
        if (selectedId == ModelDownloadMirrors.CUSTOM_ID) {
            ModelDownloadMirrors.lastCustomUrl = customUrl.trim()
        }
        onStart(mirror)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = containerColor,
        contentColor = contentColor,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = contentColor.copy(alpha = 0.40f)) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "下载语音模型",
                style = TextStyle(
                    color = contentColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Text(
                text = "模型约 350MB，仅首次听书需要。可选择直连或国内镜像；如果当前线路速度很慢，取消后换一条即可，所有线路都会做 SHA-256 校验。",
                style = TextStyle(
                    color = contentColor.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                ),
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )

            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = TextStyle(
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp,
                    ),
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }

            downloading?.let {
                ModelDownloadProgress(
                    status = it,
                    contentColor = contentColor,
                    accentColor = accentColor,
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(ModelDownloadMirrors.builtIn, key = { it.id }) { option ->
                    ModelMirrorRow(
                        option = option,
                        selected = selectedId == option.id,
                        enabled = canChooseLine,
                        onSelect = { selectedId = option.id },
                        contentColor = contentColor,
                        accentColor = accentColor,
                    )
                }
                item(key = ModelDownloadMirrors.AUTO_ID) {
                    ModelMirrorRow(
                        option = ModelDownloadMirrors.autoOption,
                        selected = selectedId == ModelDownloadMirrors.AUTO_ID,
                        enabled = canChooseLine,
                        onSelect = { selectedId = ModelDownloadMirrors.AUTO_ID },
                        contentColor = contentColor,
                        accentColor = accentColor,
                    )
                }
                item(key = ModelDownloadMirrors.CUSTOM_ID) {
                    ModelMirrorRow(
                        option = ModelDownloadMirrors.customOption,
                        selected = selectedId == ModelDownloadMirrors.CUSTOM_ID,
                        enabled = canChooseLine,
                        onSelect = { selectedId = ModelDownloadMirrors.CUSTOM_ID },
                        contentColor = contentColor,
                        accentColor = accentColor,
                    )
                }
            }

            if (selectedId == ModelDownloadMirrors.CUSTOM_ID) {
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    singleLine = true,
                    label = { Text("镜像前缀或完整模型地址") },
                    placeholder = { Text("https://gh-proxy.com/") },
                    isError = customInvalid,
                    supportingText = if (customInvalid) {
                        { Text("请输入镜像前缀或完整模型地址") }
                    } else {
                        null
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = contentColor.copy(alpha = 0.28f),
                        focusedLabelColor = accentColor,
                        unfocusedLabelColor = contentColor.copy(alpha = 0.62f),
                        cursorColor = accentColor,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    downloading?.stage == ModelPrepareStage.DOWNLOAD -> {
                        ModelDownloadPill(
                            text = "取消下载",
                            filled = false,
                            onClick = onCancel,
                            contentColor = contentColor,
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            modifier = Modifier.weight(1f),
                        )

                        val sameLine = selectedId != ModelDownloadMirrors.CUSTOM_ID &&
                            selectedId == (downloading?.mirrorId ?: ModelDownloadMirrors.AUTO_ID)
                        val canRestart = canChooseLine &&
                            !sameLine &&
                            (selectedId != ModelDownloadMirrors.CUSTOM_ID || customUrl.isNotBlank())

                        ModelDownloadPill(
                            text = if (sameLine) "当前线路下载中" else "换线重新下载",
                            filled = true,
                            enabled = canRestart,
                            onClick = { submit() },
                            contentColor = contentColor,
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    downloading != null -> {
                        ModelDownloadPill(
                            text = "后台显示进度",
                            filled = true,
                            onClick = onDismiss,
                            contentColor = contentColor,
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    else -> {
                        ModelDownloadPill(
                            text = "开始下载",
                            filled = true,
                            enabled = !customInvalid,
                            onClick = { submit() },
                            contentColor = contentColor,
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelDownloadProgress(
    status: ModelStatus.Downloading,
    contentColor: Color,
    accentColor: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(contentColor.copy(alpha = 0.05f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (status.stage == ModelPrepareStage.DOWNLOAD) {
                "${status.stage.panelTitle} ${status.percent}%"
            } else {
                status.stage.panelTitle
            },
            style = TextStyle(
                color = contentColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )

        if (status.stage.indeterminate) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = accentColor,
                trackColor = contentColor.copy(alpha = 0.16f),
            )
        } else {
            LinearProgressIndicator(
                progress = { status.percent / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = accentColor,
                trackColor = contentColor.copy(alpha = 0.16f),
            )
        }

        Text(
            text = if (status.stage == ModelPrepareStage.DOWNLOAD) {
                "${formatModelBytes(status.downloadedBytes)} / " +
                    "${formatModelBytes(status.totalBytes)} · ${status.mirrorLabel ?: "自动选择"}"
            } else {
                status.stage.panelHint
            },
            style = TextStyle(
                color = contentColor.copy(alpha = 0.68f),
                fontSize = 12.sp,
            ),
        )

        if (status.stage == ModelPrepareStage.DOWNLOAD) {
            Text(
                text = "如果速度长期只有几 KB/s，可取消后选择其他线路；取消会删除当前残片。",
                style = TextStyle(
                    color = contentColor.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                ),
            )
        }
    }
}

@Composable
private fun ModelMirrorRow(
    option: ModelDownloadMirror,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    contentColor: Color,
    accentColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accentColor.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onSelect)
            .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
            colors = RadioButtonDefaults.colors(
                selectedColor = accentColor,
                unselectedColor = contentColor.copy(alpha = 0.55f),
            ),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = option.label,
                style = TextStyle(
                    color = contentColor,
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (option.description.isNotBlank()) {
                Text(
                    text = option.description,
                    style = TextStyle(
                        color = contentColor.copy(alpha = 0.62f),
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun ModelDownloadPill(
    text: String,
    filled: Boolean,
    onClick: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val backgroundColor = when {
        filled && !enabled -> accentColor.copy(alpha = 0.35f)
        filled -> accentColor
        else -> accentColor.copy(alpha = 0.12f)
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(backgroundColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = if (filled) onAccentColor else accentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatModelBytes(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val megabytes = bytes / 1048576.0
    return String.format(Locale.US, "%.1f MB", megabytes)
}
