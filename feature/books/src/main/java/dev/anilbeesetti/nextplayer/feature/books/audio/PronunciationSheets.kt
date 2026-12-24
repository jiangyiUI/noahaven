package dev.anilbeesetti.nextplayer.feature.books.audio

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.vector.ImageVector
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
    defaultsMaster: Boolean,
    notice: String?,
    onSave: (PronunciationRule) -> Unit,
    onDelete: (String) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onSetDefaultsMaster: (Boolean) -> Unit,
    onClearCustom: () -> Unit,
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
    var confirmClear by remember { mutableStateOf(false) }
    // 主页面 / 「默认规则」二级搜索页之间的切换仅属于弹窗内部 UI 状态。
    var showDefaultsPage by remember { mutableStateOf(false) }

    val defaultRules = rules.filter { it.builtin }
    val customRules = rules.filter { !it.builtin }

    // 二级页打开时，系统返回键先退回主页面，而不是直接关掉整个弹窗。
    BackHandler(enabled = showDefaultsPage) { showDefaultsPage = false }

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
            if (showDefaultsPage) {
                DefaultRulesPage(
                    rules = defaultRules,
                    masterEnabled = defaultsMaster,
                    onBack = { showDefaultsPage = false },
                    onToggle = onToggleEnabled,
                    containerColor = containerColor,
                    contentColor = contentColor,
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                )
            } else {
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
                        icon = NextIcons.Add,
                        onClick = {
                            editingRule = null
                            editorVisible = true
                        },
                    )
                }
                Text(
                    text = "同音 / 近义词替换对系统、Qwen3、Kokoro 三个引擎都生效，下一句即可听到；" +
                        "拼音规则可精确锁定声韵母与声调，但仅 Kokoro 支持（应用时重建一次引擎），" +
                        "系统与 Qwen3 会忽略拼音规则。",
                    style = TextStyle(
                        color = contentColor.copy(alpha = 0.62f),
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                    ),
                    modifier = Modifier.padding(top = 14.dp, bottom = 20.dp),
                )

                // 窄屏四个药丸可能放不下，整行可横向滑动，避免文字被挤压或溢出。
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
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
                    PronunciationPillButton(
                        text = "清空",
                        accentColor = accentColor,
                        onAccentColor = onAccentColor,
                        onClick = { confirmClear = true },
                    )
                }

                if (notice != null) {
                    Text(
                        text = notice,
                        style = TextStyle(color = accentColor, fontSize = 12.sp),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item(key = "defaults_entry") {
                        DefaultRulesEntryCard(
                            count = defaultRules.size,
                            masterEnabled = defaultsMaster,
                            onMasterChange = onSetDefaultsMaster,
                            onEnter = { showDefaultsPage = true },
                            contentColor = contentColor,
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                        )
                    }
                    if (customRules.isEmpty()) {
                        item(key = "custom_empty_hint") {
                            Text(
                                text = "还没有自定义规则。上方「默认规则」已内置 ${defaultRules.size} 条，点右侧箭头可搜索并单独开关。",
                                style = TextStyle(
                                    color = contentColor.copy(alpha = 0.55f),
                                    fontSize = 13.sp,
                                ),
                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 4.dp),
                            )
                        }
                    } else {
                        items(customRules, key = { it.id }) { rule ->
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
                Text("「合并」保留现有自定义规则，同原词同类型的以文件为准；「覆盖」用文件中的新规则替换全部自定义规则。内置默认规则始终保留，文件中与默认规则同键的条目只同步开关状态。")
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
            title = { Text("恢复全部默认规则为开启？") },
            text = {
                Text(
                    "将打开默认规则总开关，并把全部 ${defaultRules.size} 条默认规则的单条开关恢复为开启；你的 ${customRules.size} 条自定义规则不受影响。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onReset()
                    confirmReset = false
                }) {
                    Text(text = "全部开启", color = accentColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text(text = "取消", color = contentColor.copy(alpha = 0.70f))
                }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = containerColor,
            titleContentColor = contentColor,
            textContentColor = contentColor.copy(alpha = 0.72f),
            title = { Text("清空自定义规则？") },
            text = {
                Text(
                    if (customRules.isNotEmpty()) {
                        "将删除全部 ${customRules.size} 条你自己新建或导入的规则；${defaultRules.size} 条默认规则不受影响，一条都不会被删除。"
                    } else {
                        "当前没有任何自定义规则；${defaultRules.size} 条默认规则会原样保留。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onClearCustom()
                    confirmClear = false
                }) {
                    Text(text = "清空", color = MaterialColorError)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(text = "取消", color = contentColor.copy(alpha = 0.70f))
                }
            },
        )
    }
}

/**
 * 「默认规则」二级页：顶部返回 + 搜索框，下方列出全部内置规则。
 * 每行只有独立 Switch，不可删除、不可点进编辑；总开关关闭时给出提示，但单条 Switch 仍显示原始位置。
 */
@Composable
private fun DefaultRulesPage(
    rules: List<PronunciationRule>,
    masterEnabled: Boolean,
    onBack: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(rules, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            rules
        } else {
            rules.filter { rule ->
                rule.from.contains(keyword, ignoreCase = true) ||
                    rule.to.contains(keyword, ignoreCase = true) ||
                    rule.note.contains(keyword, ignoreCase = true)
            }
        }
    }

    // 标题行与 ChapterRuleListSheet / 本弹窗主标题一致：18sp SemiBold；返回图标用全局 IconButton 默认规格。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = NextIcons.ArrowBack,
                contentDescription = "返回规则列表",
                tint = contentColor,
            )
        }
        Text(
            text = "默认规则",
            style = TextStyle(
                color = contentColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${rules.size} 条",
            style = TextStyle(color = contentColor.copy(alpha = 0.55f), fontSize = 13.sp),
        )
    }

    // 搜索框完全沿用 ReaderSearchSheet 的固有样式：全药丸圆角、容器同底色、accent 聚焦描边。
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = {
            Text(
                text = "搜索原词 / 读音 / 备注",
                color = contentColor.copy(alpha = 0.55f),
            )
        },
        leadingIcon = {
            Icon(
                imageVector = NextIcons.Search,
                contentDescription = null,
                tint = contentColor.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 8.dp),
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { query = "" }) {
                    Icon(
                        imageVector = NextIcons.Close,
                        contentDescription = "清空搜索",
                        tint = contentColor.copy(alpha = 0.55f),
                    )
                }
            }
        } else {
            null
        },
        shape = RoundedCornerShape(50),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = containerColor,
            unfocusedContainerColor = containerColor,
            focusedTextColor = contentColor,
            unfocusedTextColor = contentColor,
            focusedBorderColor = accentColor,
            unfocusedBorderColor = contentColor.copy(alpha = 0.40f),
            cursorColor = accentColor,
        ),
    )

    // 与章节规则面板的副标题同款：纯文本提示，不加自创背景框。
    if (!masterEnabled) {
        Text(
            text = "总开关已关闭：下面的单条开关保持你设置的位置，但所有默认规则暂时都不生效。",
            style = TextStyle(color = contentColor.copy(alpha = 0.62f), fontSize = 12.sp),
            modifier = Modifier.padding(top = 10.dp),
        )
    }

    Spacer(modifier = Modifier.height(10.dp))

    if (filtered.isEmpty()) {
        Text(
            text = when {
                rules.isEmpty() -> "默认规则加载失败，请重启 App 后重试。"
                else -> "没有匹配「${query.trim()}」的默认规则。"
            },
            style = TextStyle(color = contentColor.copy(alpha = 0.55f), fontSize = 13.sp),
            modifier = Modifier.padding(vertical = 18.dp),
        )
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(filtered, key = { it.id }) { rule ->
                DefaultRuleRow(
                    rule = rule,
                    contentColor = contentColor,
                    accentColor = accentColor,
                    onAccentColor = onAccentColor,
                    onToggle = { enabled -> onToggle(rule.id, enabled) },
                )
            }
        }
    }
}

/**
 * 主列表顶部的「默认规则」入口行，按 MD3 两行列表项排版：
 * 左侧标题 + 副标题（整块点按进入二级页），尾部依次是总开关与进入箭头。
 * 行本身透明、仅保留水波纹，避免在列表里堆大色块。
 */
@Composable
private fun DefaultRulesEntryCard(
    count: Int,
    masterEnabled: Boolean,
    onMasterChange: (Boolean) -> Unit,
    onEnter: () -> Unit,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onEnter)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "默认规则",
                style = TextStyle(
                    color = contentColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$count 条 · 点按搜索与单独开关",
                style = TextStyle(color = contentColor.copy(alpha = 0.55f), fontSize = 12.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = masterEnabled,
            onCheckedChange = onMasterChange,
            colors = pronunciationSwitchColors(contentColor, accentColor, onAccentColor),
        )
        // 与自定义行尾部的删除 IconButton 同宽（48dp），让两行的 Switch 右缘对齐。
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = NextIcons.ChevronRight,
                contentDescription = "打开默认规则列表",
                tint = contentColor.copy(alpha = 0.45f),
            )
        }
    }
}

/**
 * 二级页中的内置规则行，按 MD3 列表项排版：左文右开关。
 * 没有删除按钮、整行不可点编辑；停用态整体降透明度，不再逐行铺底色。
 */
@Composable
private fun DefaultRuleRow(
    rule: PronunciationRule,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
    onToggle: (Boolean) -> Unit,
) {
    val rowAlpha = if (rule.enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rule.from,
                style = TextStyle(
                    color = contentColor.copy(alpha = rowAlpha),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
        Switch(
            checked = rule.enabled,
            onCheckedChange = onToggle,
            colors = pronunciationSwitchColors(contentColor, accentColor, onAccentColor),
        )
    }
}

/** 读音纠错弹窗内统一的 Switch 配色：选中用阅读器强调色，未选用内容色描边。 */
@Composable
private fun pronunciationSwitchColors(
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
) = SwitchDefaults.colors(
    checkedThumbColor = onAccentColor,
    checkedTrackColor = accentColor,
    uncheckedThumbColor = contentColor.copy(alpha = 0.65f),
    uncheckedTrackColor = contentColor.copy(alpha = 0.14f),
    uncheckedBorderColor = contentColor.copy(alpha = 0.22f),
)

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
    val rowAlpha = if (rule.enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !rule.builtin, onClick = onEdit)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = rule.from,
                    style = TextStyle(
                        color = contentColor.copy(alpha = rowAlpha),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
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
        Switch(
            checked = rule.enabled,
            onCheckedChange = onToggle,
            colors = pronunciationSwitchColors(contentColor, accentColor, onAccentColor),
        )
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
    icon: ImageVector? = null,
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (filled) onAccentColor else accentColor,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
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
