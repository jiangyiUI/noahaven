package dev.anilbeesetti.nextplayer.feature.books.audio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import kotlinx.coroutines.delay

/**
 * 读音纠错规则列表弹窗：与阅读器目录 / 章节规则面板同款 MD3 ModalBottomSheet。
 *
 * 支持新建、编辑、删除、逐条启停，以及整表导入 / 导出（TXT 单文件）与恢复内置默认。
 * 配色全部沿用听书面板传入的阅读器主题色。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PronunciationSheet(
    rules: List<PronunciationRule>,
    notice: String?,
    onSave: (PronunciationRule) -> Unit,
    onDelete: (String) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onReset: () -> Unit,
    onImport: (String, Boolean) -> Unit,
    exportText: () -> String,
    onClearNotice: () -> Unit,
    onDismiss: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    var editorVisible by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<PronunciationRule?>(null) }
    var pendingDelete by remember { mutableStateOf<PronunciationRule?>(null) }
    var pendingImportText by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    val context = LocalContext.current

    // 导出走系统「新建文件」：文件内容由 Controller 现场生成，用户可保存到任意目录再拷到电脑编辑。
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            val text = exportText()
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
            }
        }
    }

    // 导入走系统「打开文件」：选中后先暂存文本，再让用户选择合并还是整表覆盖。
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!text.isNullOrBlank()) pendingImportText = text
        }
    }

    // 操作反馈几秒后自动消失，避免长期占位。
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(4_000)
            onClearNotice()
        }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "读音纠错",
                    style = TextStyle(
                        color = contentColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier.weight(1f),
                )
                PronunciationPillButton(
                    text = "新建",
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    filled = true,
                    onClick = {
                        editingRule = null
                        editorVisible = true
                    },
                )
            }
            Text(
                text = "一条规则纠正一个读音。同音替换下一句即生效；指定拼音会精确锁定声韵母与声调，切换后重建一次引擎。",
                style = TextStyle(
                    color = contentColor.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                ),
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PronunciationPillButton(
                    text = "导入",
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                )
                PronunciationPillButton(
                    text = "导出",
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    onClick = { exportLauncher.launch("读音纠错规则.txt") },
                )
                PronunciationPillButton(
                    text = "恢复默认",
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    onClick = { confirmReset = true },
                )
            }

            if (notice != null) {
                Text(
                    text = notice,
                    style = TextStyle(color = accentColor, fontSize = 12.sp),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (rules.isEmpty()) {
                Text(
                    text = "还没有任何规则，点右上角「新建」添加第一条。",
                    style = TextStyle(color = contentColor.copy(alpha = 0.55f), fontSize = 13.sp),
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(rules, key = { it.id }) { rule ->
                        PronunciationRuleRow(
                            rule = rule,
                            contentColor = contentColor,
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            onEdit = {
                                editingRule = rule
                                editorVisible = true
                            },
                            onToggle = { enabled -> onToggleEnabled(rule.id, enabled) },
                            onDelete = { pendingDelete = rule },
                        )
                    }
                }
            }
        }
    }

    if (editorVisible) {
        PronunciationEditSheet(
            rule = editingRule,
            onSave = { saved ->
                onSave(saved)
                editorVisible = false
                editingRule = null
            },
            onDismiss = {
                editorVisible = false
                editingRule = null
            },
            containerColor = containerColor,
            contentColor = contentColor,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
        )
    }

    pendingDelete?.let { rule ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = containerColor,
            titleContentColor = contentColor,
            textContentColor = contentColor.copy(alpha = 0.72f),
            title = { Text(if (rule.builtin) "删除内置规则？" else "删除这条规则？") },
            text = {
                Text(
                    if (rule.builtin) {
                        "「${rule.from}」是内置规则，删除后可以用「恢复默认」找回。"
                    } else {
                        "「${rule.from}」删除后无法恢复，需要重新添加。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(rule.id)
                    pendingDelete = null
                }) {
                    Text(text = "删除", color = accentColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(text = "取消", color = contentColor.copy(alpha = 0.70f))
                }
            },
        )
    }

    pendingImportText?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingImportText = null },
            containerColor = containerColor,
            titleContentColor = contentColor,
            textContentColor = contentColor.copy(alpha = 0.72f),
            title = { Text("导入规则") },
            text = {
                Text("「合并」保留现有规则，同原词同类型的以文件为准；「覆盖」只保留文件里的规则（内置会变成可编辑的自建）。")
            },
            confirmButton = {
                TextButton(onClick = {
                    onImport(text, true)
                    pendingImportText = null
                }) {
                    Text(text = "合并", color = accentColor)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onImport(text, false)
                        pendingImportText = null
                    }) {
                        Text(text = "覆盖", color = contentColor.copy(alpha = 0.70f))
                    }
                    TextButton(onClick = { pendingImportText = null }) {
                        Text(text = "取消", color = contentColor.copy(alpha = 0.70f))
                    }
                }
            },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = containerColor,
            titleContentColor = contentColor,
            textContentColor = contentColor.copy(alpha = 0.72f),
            title = { Text("恢复内置默认规则？") },
            text = { Text("会补回所有被删除的内置规则，你自己添加的规则和开关状态不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    onReset()
                    confirmReset = false
                }) {
                    Text(text = "恢复", color = accentColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text(text = "取消", color = contentColor.copy(alpha = 0.70f))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PronunciationRuleRow(
    rule: PronunciationRule,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val rowAlpha = if (rule.enabled) 1f else 0.5f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (rule.enabled) accentColor.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(enabled = !rule.builtin, onClick = onEdit)
            .padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(
            checked = rule.enabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = onAccentColor,
                checkedTrackColor = accentColor,
                uncheckedThumbColor = contentColor.copy(alpha = 0.65f),
                uncheckedTrackColor = contentColor.copy(alpha = 0.14f),
                uncheckedBorderColor = contentColor.copy(alpha = 0.22f),
            ),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp, end = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = rule.from,
                    style = TextStyle(
                        color = contentColor.copy(alpha = rowAlpha),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (rule.builtin) "内置" else "自建",
                    style = TextStyle(
                        color = if (rule.builtin) contentColor.copy(alpha = 0.45f) else accentColor,
                        fontSize = 10.sp,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (rule.builtin) {
                                contentColor.copy(alpha = 0.06f)
                            } else {
                                accentColor.copy(alpha = 0.12f)
                            },
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Text(
                text = if (rule.kind == PronunciationKind.PINYIN) {
                    "拼音 · ${rule.to}"
                } else {
                    "替换 · ${rule.to}"
                },
                style = TextStyle(
                    color = contentColor.copy(alpha = 0.60f * rowAlpha),
                    fontSize = 12.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (rule.note.isNotBlank()) {
                Text(
                    text = rule.note,
                    style = TextStyle(
                        color = contentColor.copy(alpha = 0.42f * rowAlpha),
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = NextIcons.Delete,
                contentDescription = "删除 ${rule.from}",
                tint = contentColor.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 新增 / 编辑单条规则的底部弹窗；叠在列表弹窗之上，scrim 更浅以免双重压暗。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PronunciationEditSheet(
    rule: PronunciationRule?,
    onSave: (PronunciationRule) -> Unit,
    onDismiss: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    var from by remember(rule) { mutableStateOf(rule?.from.orEmpty()) }
    var to by remember(rule) { mutableStateOf(rule?.to.orEmpty()) }
    var kind by remember(rule) { mutableStateOf(rule?.kind ?: PronunciationKind.REPLACE) }
    var note by remember(rule) { mutableStateOf(rule?.note.orEmpty()) }

    val pinyinInvalid = kind == PronunciationKind.PINYIN && to.isNotBlank() && !PinyinPhonemes.isValid(to)
    val canSave = from.isNotBlank() && to.isNotBlank() && !pinyinInvalid

    fun commit() {
        if (!canSave) return
        val base = rule ?: PronunciationRule(
            id = "",
            from = "",
            to = "",
            kind = PronunciationKind.REPLACE,
        )
        onSave(
            base.copy(
                from = from.trim(),
                to = to.trim(),
                kind = kind,
                note = note.trim(),
            ),
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = containerColor,
        contentColor = contentColor,
        scrimColor = Color.Black.copy(alpha = 0.25f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = contentColor.copy(alpha = 0.40f)) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (rule == null) "新增规则" else "编辑规则",
                    style = TextStyle(
                        color = contentColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { commit() }, enabled = canSave) {
                    Text(
                        text = "保存",
                        style = TextStyle(
                            color = if (canSave) accentColor else contentColor.copy(alpha = 0.35f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            OutlinedTextField(
                value = from,
                onValueChange = { from = it },
                label = { Text("原词（书里出现的写法）") },
                singleLine = true,
                colors = pronunciationTextFieldColors(contentColor, accentColor),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "纠正方式",
                style = TextStyle(color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PronunciationPillButton(
                    text = "同音替换",
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    filled = kind == PronunciationKind.REPLACE,
                    onClick = { kind = PronunciationKind.REPLACE },
                )
                PronunciationPillButton(
                    text = "指定拼音",
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    filled = kind == PronunciationKind.PINYIN,
                    onClick = { kind = PronunciationKind.PINYIN },
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = to,
                onValueChange = { to = it },
                label = {
                    Text(
                        if (kind == PronunciationKind.PINYIN) {
                            "拼音（数字声调，如 hang2 zhang3）"
                        } else {
                            "替换文本（读音无歧义的同音写法）"
                        },
                    )
                },
                singleLine = true,
                isError = pinyinInvalid,
                supportingText = {
                    Text(
                        text = when {
                            pinyinInvalid -> "拼音格式不正确。示例：hang2 zhang3（声调 1-4，轻声写 5）"
                            kind == PronunciationKind.PINYIN -> "音节之间用空格分开；无需声调时默认轻声 5。"
                            else -> "例：银行 → 银航；没有同音字时可改用同义词兜底。"
                        },
                        style = TextStyle(
                            color = if (pinyinInvalid) {
                                MaterialColorError
                            } else {
                                contentColor.copy(alpha = 0.5f)
                            },
                            fontSize = 11.sp,
                        ),
                    )
                },
                colors = pronunciationTextFieldColors(contentColor, accentColor),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选，便于自己辨认）") },
                singleLine = true,
                colors = pronunciationTextFieldColors(contentColor, accentColor),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PronunciationPillButton(
    text: String,
    accentColor: Color,
    onAccentColor: Color,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (filled) accentColor else accentColor.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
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
        )
    }
}

@Composable
private fun pronunciationTextFieldColors(
    contentColor: Color,
    accentColor: Color,
) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = contentColor,
    unfocusedTextColor = contentColor,
    cursorColor = accentColor,
    focusedBorderColor = accentColor,
    unfocusedBorderColor = contentColor.copy(alpha = 0.25f),
    focusedLabelColor = accentColor,
    unfocusedLabelColor = contentColor.copy(alpha = 0.55f),
)

/** 表单错误色：不跟随应用主题，与阅读器其它表单保持一致的高对比红。 */
private val MaterialColorError = Color(0xFFB3261E)
