package dev.anilbeesetti.nextplayer.settings.screens.general

import android.os.Environment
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.common.extensions.hasAllFilesAccess
import dev.anilbeesetti.nextplayer.core.common.extensions.openAllFilesAccessSettings
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.DataBackupLocationType
import dev.anilbeesetti.nextplayer.core.model.WebDavBackupTarget
import dev.anilbeesetti.nextplayer.core.ui.components.ClickablePreferenceItem
import dev.anilbeesetti.nextplayer.core.ui.components.ListSectionTitle
import dev.anilbeesetti.nextplayer.core.ui.components.NextDialog
import dev.anilbeesetti.nextplayer.core.ui.components.PreferenceSwitchWithDivider
import dev.anilbeesetti.nextplayer.core.ui.components.RadioTextButton
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.settings.backup.DATA_BACKUP_FILE_NAME
import dev.anilbeesetti.nextplayer.settings.backup.DataBackupManager
import dev.anilbeesetti.nextplayer.settings.backup.defaultLocalBackupPath
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val backupIntervalOptions = listOf(
    15L to "15 分钟",
    30L to "半小时",
    60L to "1 小时",
    12L * 60L to "12 小时",
    24L * 60L to "24 小时",
    48L * 60L to "48 小时",
    72L * 60L to "72 小时",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DataBackupSection(
    state: GeneralPreferencesUiState,
    onAction: (GeneralPreferencesUiEvent) -> Unit,
) {
    val prefs = state.applicationPreferences ?: ApplicationPreferences()
    val context = LocalContext.current
    var showLocationTypeDialog by remember { mutableStateOf(false) }
    var showStoragePermissionDialog by remember { mutableStateOf(false) }

    val locationDescription = when (prefs.dataBackupLocationType) {
        DataBackupLocationType.LOCAL -> {
            val dir = prefs.dataBackupLocalPath.ifBlank { defaultLocalBackupPath }
            "本地：$dir/$DATA_BACKUP_FILE_NAME"
        }

        DataBackupLocationType.WEBDAV -> {
            prefs.dataBackupWebDav?.displayName
                ?.takeIf { it.isNotBlank() }
                ?.let { "WebDAV：$it/$DATA_BACKUP_FILE_NAME" }
                ?: "WebDAV：未配置服务器"
        }
    }

    val scheduleDescription = buildList {
        if (prefs.dataBackupOnStartup) add("每次启动")
        if (prefs.dataBackupPeriodicEnabled) {
            add(
                backupIntervalOptions.firstOrNull { it.first == prefs.dataBackupIntervalMinutes }
                    ?.second
                    ?: "每 ${prefs.dataBackupIntervalMinutes} 分钟",
            )
        }
    }.joinToString("；").ifBlank { "未设置自动时机，可使用立即备份" }

    ListSectionTitle(text = "数据备份")
    Column(verticalArrangement = Arrangement.spacedBy(androidx.compose.material3.ListItemDefaults.SegmentedGap)) {
        PreferenceSwitchWithDivider(
            title = "启用数据备份",
            description = "选择备份位置",
            icon = NextIcons.Update,
            isChecked = prefs.dataBackupEnabled,
            enabled = !state.isBusy,
            onClick = { showLocationTypeDialog = true },
            onChecked = {
                onAction(GeneralPreferencesUiEvent.ToggleDataBackup(!prefs.dataBackupEnabled))
            },
            isFirstItem = true,
        )

        when (prefs.dataBackupLocationType) {
            DataBackupLocationType.LOCAL -> ClickablePreferenceItem(
                title = "本地备份文件夹",
                description = prefs.dataBackupLocalPath.ifBlank {
                    "默认：$defaultLocalBackupPath"
                },
                icon = NextIcons.Folder,
                enabled = !state.isBusy,
                onClick = {
                    if (context.hasAllFilesAccess()) {
                        onAction(
                            GeneralPreferencesUiEvent.ShowDialog(
                                GeneralPreferencesDialog.LocalBackupPathDialog,
                            ),
                        )
                    } else {
                        showStoragePermissionDialog = true
                    }
                },
            )

            DataBackupLocationType.WEBDAV -> ClickablePreferenceItem(
                title = "WebDAV 备份配置",
                description = prefs.dataBackupWebDav?.displayName
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "当前：$it/$DATA_BACKUP_FILE_NAME；点击修改配置" }
                    ?: "点击配置名称、主机、端口、路径、账号、密码和 HTTPS",
                icon = NextIcons.Cloud,
                enabled = !state.isBusy,
                onClick = {
                    onAction(
                        GeneralPreferencesUiEvent.ShowDialog(
                            GeneralPreferencesDialog.WebDavBackupDialog,
                        ),
                    )
                },
            )
        }

        ClickablePreferenceItem(
            title = "备份时机",
            description = scheduleDescription,
            icon = NextIcons.Timer,
            enabled = !state.isBusy,
            onClick = {
                onAction(
                    GeneralPreferencesUiEvent.ShowDialog(
                        GeneralPreferencesDialog.BackupScheduleDialog,
                    ),
                )
            },
        )

        ClickablePreferenceItem(
            title = "恢复数据",
            description = "从本地或 WebDAV 恢复数据",
            icon = NextIcons.History,
            enabled = !state.isBusy,
            onClick = {
                onAction(
                    GeneralPreferencesUiEvent.ShowDialog(
                        GeneralPreferencesDialog.RestoreBackupDialog,
                    ),
                )
            },
        )

        ClickablePreferenceItem(
            title = "立即备份",
            description = "立即备份数据到本地或 WebDAV",
            icon = NextIcons.ArrowUpward,
            enabled = !state.isBusy,
            onClick = { onAction(GeneralPreferencesUiEvent.BackupNow) },
            isLastItem = true,
        )
    }

    if (showLocationTypeDialog) {
        BackupLocationTypeDialog(
            selected = prefs.dataBackupLocationType,
            onDismiss = { showLocationTypeDialog = false },
            onSelect = { type ->
                showLocationTypeDialog = false
                // 这一行只负责选择位置类型；具体目录 / WebDAV 配置由下方独立配置项完成。
                onAction(GeneralPreferencesUiEvent.SelectBackupLocationType(type))
            },
        )
    }

    if (showStoragePermissionDialog) {
        StoragePermissionDialog(
            onDismiss = { showStoragePermissionDialog = false },
            onGrant = {
                showStoragePermissionDialog = false
                context.openAllFilesAccessSettings()
            },
        )
    }

    when (state.showDialog) {
        GeneralPreferencesDialog.BackupScheduleDialog -> BackupScheduleDialog(
            startup = prefs.dataBackupOnStartup,
            periodic = prefs.dataBackupPeriodicEnabled,
            intervalMinutes = prefs.dataBackupIntervalMinutes,
            busy = state.isBusy,
            onDismiss = {
                onAction(GeneralPreferencesUiEvent.ShowDialog(null))
            },
            onConfirm = { startup, periodic, interval ->
                onAction(
                    GeneralPreferencesUiEvent.SaveBackupSchedule(
                        startup = startup,
                        periodic = periodic,
                        intervalMinutes = interval,
                    ),
                )
            },
        )

        GeneralPreferencesDialog.WebDavBackupDialog -> WebDavBackupDialog(
            initial = prefs.dataBackupWebDav ?: WebDavBackupTarget(path = "/"),
            busy = state.isBusy,
            onDismiss = { onAction(GeneralPreferencesUiEvent.ShowDialog(null)) },
            onConfirm = { target ->
                onAction(GeneralPreferencesUiEvent.SaveWebDavBackup(target))
            },
        )

        GeneralPreferencesDialog.LocalBackupPathDialog -> LocalBackupPathDialog(
            initialPath = prefs.dataBackupLocalPath,
            busy = state.isBusy,
            onDismiss = { onAction(GeneralPreferencesUiEvent.ShowDialog(null)) },
            onConfirm = { path ->
                onAction(GeneralPreferencesUiEvent.SaveLocalBackupPath(path))
            },
        )

        GeneralPreferencesDialog.RestoreBackupDialog -> RestoreBackupDialog(
            locationDescription = locationDescription,
            busy = state.isBusy,
            onDismiss = { onAction(GeneralPreferencesUiEvent.ShowDialog(null)) },
            onConfirm = { onAction(GeneralPreferencesUiEvent.RestoreBackup) },
        )

        else -> Unit
    }
}

@Composable
private fun BackupLocationTypeDialog(
    selected: DataBackupLocationType,
    onDismiss: () -> Unit,
    onSelect: (DataBackupLocationType) -> Unit,
) {
    NextDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择备份位置", modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LocationOption(
                    title = "本地文件夹",
                    description = "直接使用真实目录，可选内部存储根",
                    selected = selected == DataBackupLocationType.LOCAL,
                    onClick = { onSelect(DataBackupLocationType.LOCAL) },
                )
                LocationOption(
                    title = "WebDAV",
                    description = "配置独立的 WebDAV 备份服务器",
                    selected = selected == DataBackupLocationType.WEBDAV,
                    onClick = { onSelect(DataBackupLocationType.WEBDAV) },
                )
            }
        },
    )
}

@Composable
private fun LocationOption(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * 应用内 MD3 目录选择弹窗：直接浏览真实文件系统（依赖“所有文件访问”权限），
 * 支持进入子目录、返回上级、回到内部存储根、新建文件夹，以及手动输入绝对路径跳转。
 */
@Composable
private fun LocalBackupPathDialog(
    initialPath: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val storageRoot = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember(initialPath) {
        val initial = initialPath.takeIf { it.isNotBlank() }
            ?.let { File(it) }
            ?.takeIf { dir -> dir.exists() && dir.isDirectory }
            ?: storageRoot
        mutableStateOf(initial)
    }
    var folders by remember { mutableStateOf<List<File>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var listRefreshTick by remember { mutableStateOf(0) }
    var editingPath by remember { mutableStateOf(false) }
    var pathInput by remember { mutableStateOf(currentDir.absolutePath) }
    var pathInputError by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentDir, listRefreshTick) {
        loading = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                currentDir.listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            }
        }
        folders = result.getOrNull().orEmpty()
        loadFailed = result.isFailure || result.getOrNull() == null
        loading = false
    }

    val displayPath = remember(currentDir, storageRoot) {
        val rootPath = storageRoot.absolutePath
        val absolute = currentDir.absolutePath
        when {
            absolute == rootPath -> "内部存储"
            absolute.startsWith(rootPath) ->
                "内部存储/" + absolute.removePrefix(rootPath).trimStart('/')

            else -> absolute
        }
    }

    NextDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择备份目录", modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentDir.absolutePath) },
                enabled = !busy,
            ) { Text(if (busy) "保存中..." else "选择此文件夹") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { currentDir.parentFile?.let { currentDir = it } },
                        enabled = currentDir.parentFile != null &&
                            currentDir.absolutePath != storageRoot.absolutePath,
                    ) {
                        Icon(NextIcons.ArrowUpward, contentDescription = "上一级")
                    }

                    if (editingPath) {
                        OutlinedTextField(
                            value = pathInput,
                            onValueChange = {
                                pathInput = it
                                pathInputError = null
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            isError = pathInputError != null,
                            supportingText = pathInputError?.let { message ->
                                { Text(message) }
                            },
                        )
                        IconButton(
                            onClick = {
                                val target = runCatching {
                                    File(pathInput.trim()).canonicalFile
                                }.getOrNull()
                                if (target != null && target.exists() && target.isDirectory) {
                                    currentDir = target
                                    editingPath = false
                                    pathInputError = null
                                } else {
                                    pathInputError = "目录不存在"
                                }
                            },
                        ) {
                            Icon(NextIcons.Check, contentDescription = "跳转到输入路径")
                        }
                    } else {
                        Text(
                            text = displayPath,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            pathInput = currentDir.absolutePath
                            pathInputError = null
                            editingPath = true
                        }) {
                            Icon(NextIcons.Edit, contentDescription = "手动输入路径")
                        }
                    }
                }

                HorizontalDivider()

                when {
                    loading -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }

                    loadFailed -> DirectoryMessage(
                        text = "无法读取该目录",
                        color = MaterialTheme.colorScheme.error,
                    )

                    folders.isEmpty() -> DirectoryMessage(
                        text = "没有子文件夹，可直接选择当前目录",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp),
                    ) {
                        items(folders, key = { it.absolutePath }) { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { currentDir = folder }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = NextIcons.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()

                TextButton(
                    onClick = { showCreateDialog = true },
                    enabled = !busy,
                ) {
                    Icon(NextIcons.CreateNewFolder, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("新建文件夹")
                }
            }
        },
    )

    if (showCreateDialog) {
        CreateBackupFolderDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { folderName ->
                withContext(Dispatchers.IO) {
                    val newDir = File(currentDir, folderName)
                    if (!newDir.exists() && !newDir.mkdirs()) {
                        throw IOException("无法创建文件夹：$folderName")
                    }
                }
                currentDir = File(currentDir, folderName)
                listRefreshTick++
                showCreateDialog = false
            },
        )
    }
}

@Composable
private fun DirectoryMessage(text: String, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

@Composable
private fun CreateBackupFolderDialog(
    onDismiss: () -> Unit,
    onCreate: suspend (String) -> Unit,
) {
    var folderName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    NextDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text("新建文件夹", modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            Button(
                enabled = !working && folderName.isNotBlank(),
                onClick = {
                    working = true
                    scope.launch {
                        try {
                            onCreate(folderName.trim())
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (exception: Exception) {
                            error = exception.message ?: "创建失败"
                            working = false
                        }
                    }
                },
            ) { Text(if (working) "创建中..." else "创建") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !working) { Text("取消") }
        },
        content = {
            OutlinedTextField(
                value = folderName,
                onValueChange = {
                    folderName = it
                    error = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("文件夹名称") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { message -> { Text(message) } },
            )
        },
    )
}

@Composable
private fun StoragePermissionDialog(
    onDismiss: () -> Unit,
    onGrant: () -> Unit,
) {
    NextDialog(
        onDismissRequest = onDismiss,
        title = { Text("需要所有文件访问权限", modifier = Modifier.fillMaxWidth()) },
        confirmButton = { Button(onClick = onGrant) { Text("去授权") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        content = {
            Text(
                "直接读写真实目录（包括内部存储根目录）需要在系统设置中授予“所有文件访问”权限。" +
                    "授权后返回本页，再次点击“本地备份文件夹”即可填写路径。",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
    )
}

@Composable
private fun BackupScheduleDialog(
    startup: Boolean,
    periodic: Boolean,
    intervalMinutes: Long,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Boolean, Long) -> Unit,
) {
    var startupChecked by remember(startup) { mutableStateOf(startup) }
    var periodicChecked by remember(periodic) { mutableStateOf(periodic) }
    var selectedInterval by remember(intervalMinutes) {
        mutableStateOf(
            backupIntervalOptions.firstOrNull { it.first == intervalMinutes }?.first
                ?: DataBackupManager.MIN_PERIODIC_MINUTES,
        )
    }

    NextDialog(
        onDismissRequest = onDismiss,
        title = { Text("备份时机", modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            Button(
                onClick = { onConfirm(startupChecked, periodicChecked, selectedInterval) },
                enabled = !busy,
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        content = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CheckboxOption(
                    title = "每次启动",
                    description = "打开 App 后自动备份一次",
                    checked = startupChecked,
                    onCheckedChange = { startupChecked = it },
                )
                CheckboxOption(
                    title = "固定频率",
                    description = "由系统周期任务调度；Android 标准周期最短 15 分钟",
                    checked = periodicChecked,
                    onCheckedChange = { periodicChecked = it },
                )

                if (periodicChecked) {
                    // 与设置页其他单选弹窗（如主题）保持同一规范：
                    // HorizontalDivider 分区 + RadioTextButton（12dp 内边距、8dp 图文间距）。
                    HorizontalDivider()
                    Column {
                        backupIntervalOptions.forEach { (minutes, label) ->
                            RadioTextButton(
                                text = label,
                                selected = selectedInterval == minutes,
                                onClick = { selectedInterval = minutes },
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun CheckboxOption(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = checked, onClick = { onCheckedChange(!checked) })
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WebDavBackupDialog(
    initial: WebDavBackupTarget,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (WebDavBackupTarget) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var host by remember(initial) { mutableStateOf(initial.host) }
    var port by remember(initial) {
        mutableStateOf(initial.port?.toString().orEmpty())
    }
    var path by remember(initial) { mutableStateOf(initial.path) }
    var username by remember(initial) { mutableStateOf(initial.username) }
    var password by remember(initial) { mutableStateOf(initial.password) }
    var useHttps by remember(initial) { mutableStateOf(initial.useHttps) }

    NextDialog(
        onDismissRequest = onDismiss,
        title = { Text("配置 WebDAV 备份", modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        WebDavBackupTarget(
                            name = name,
                            host = host,
                            port = port.toIntOrNull(),
                            path = path,
                            username = username,
                            password = password,
                            useHttps = useHttps,
                        ),
                    )
                },
                enabled = !busy && host.isNotBlank(),
            ) { Text(if (busy) "测试中..." else "测试并保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        content = {
            Column(
                modifier = Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("主机 / IP") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit).take(5) },
                    label = {
                        Text("端口（默认为 ${if (useHttps) 443 else 80}）")
                    },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("路径/备份目录（可选）") },
                    placeholder = { Text("/backup/noahaven") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("用户名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("使用 HTTPS", modifier = Modifier.weight(1f))
                    Switch(checked = useHttps, onCheckedChange = { useHttps = it })
                }
            }
        },
    )
}

@Composable
private fun RestoreBackupDialog(
    locationDescription: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    NextDialog(
        onDismissRequest = onDismiss,
        title = { Text("恢复备份数据", modifier = Modifier.fillMaxWidth()) },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !busy) {
                Text(if (busy) "恢复中..." else "确认恢复")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将从以下位置读取 $DATA_BACKUP_FILE_NAME：")
                Text(locationDescription, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "恢复会覆盖本机现有设置、网络连接、凭据、阅读进度和备份中包含的其他数据。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
    )
}
