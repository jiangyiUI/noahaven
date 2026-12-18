package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_MLKIT
import dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_VOXNEXUS
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalAppLightColorScheme
import dev.anilbeesetti.nextplayer.feature.player.ai.AI_TRANSLATION_COMMON_LANGUAGES
import dev.anilbeesetti.nextplayer.feature.player.ai.AI_TRANSLATION_LANGUAGE_CODES
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsDisplayMode
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelCatalog
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelDownloadState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelGroup
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelSpec
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelStatus
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationModelState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiVadKind
import dev.anilbeesetti.nextplayer.feature.player.ai.VOXNEXUS_COMMERCIAL_REGISTRATION_URL
import dev.anilbeesetti.nextplayer.feature.player.ai.VOXNEXUS_DOWNLOAD_SOURCE_AUTO
import dev.anilbeesetti.nextplayer.feature.player.ai.VOXNEXUS_DOWNLOAD_SOURCES
import dev.anilbeesetti.nextplayer.feature.player.ai.VOXNEXUS_OFFICIAL_MODEL_PAGE
import dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusModelState
import dev.anilbeesetti.nextplayer.feature.player.ai.aiSourceLanguageForEngine
import dev.anilbeesetti.nextplayer.feature.player.ai.aiTranslationLanguageName
import dev.anilbeesetti.nextplayer.feature.player.ai.aiTranslationTargetLanguages

private val AI_LANGUAGES = listOf(
    "auto" to R.string.music_ai_language_auto,
    "zh" to R.string.music_ai_language_zh,
    "en" to R.string.music_ai_language_en,
    "ja" to R.string.music_ai_language_ja,
    "ko" to R.string.music_ai_language_ko,
    "yue" to R.string.music_ai_language_yue,
)

private enum class AiPicker {
    RECOGNITION_LANGUAGE,
    TARGET_LANGUAGE,
    VAD,
    MODEL,
    DISPLAY_MODE,
    TRANSLATION_ENGINE,
    TRANSLATION_PACKS,
    VOX_MODEL,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiLyricsSheet(
    enabled: Boolean,
    language: String,
    vad: String,
    modelId: String = AiModelCatalog.senseVoice.id,
    modelState: AiModelState = AiModelState(),
    isVideo: Boolean = false,
    translationEnabled: Boolean = false,
    recognitionLanguage: String = "auto",
    translationTarget: String = "zh",
    translationEngine: String = TRANSLATION_ENGINE_VOXNEXUS,
    displayMode: AiLyricsDisplayMode = AiLyricsDisplayMode.BILINGUAL,
    translationModelState: AiTranslationModelState = AiTranslationModelState(),
    voxNexusModelState: VoxNexusModelState = VoxNexusModelState(),
    missingTranslationModels: Set<String> = emptySet(),
    generationMessage: String? = null,
    onTranslationEnabledChanged: (Boolean) -> Unit = {},
    onTranslationTargetChanged: (String) -> Unit = {},
    onTranslationEngineChanged: (String) -> Unit = {},
    onImportVoxNexusModel: (android.net.Uri) -> Unit = {},
    onDownloadVoxNexusModel: (String) -> Unit = {},
    onCancelVoxNexusDownload: () -> Unit = {},
    onDeleteVoxNexusModel: () -> Unit = {},
    onDisplayModeChanged: (String) -> Unit = {},
    onRefreshTranslationModels: () -> Unit = {},
    onDownloadTranslationModel: (String) -> Unit = {},
    onDeleteTranslationModel: (String) -> Unit = {},
    onRetryTranslation: () -> Unit = {},
    onEnabledChanged: (Boolean) -> Unit,
    onLanguageChanged: (String) -> Unit,
    onVadChanged: (String) -> Unit,
    onModelChanged: (String) -> Unit = {},
    onDownloadModel: (String) -> Unit = {},
    onCancelModelDownload: (String) -> Unit = {},
    onDownloadWhisperVad: () -> Unit,
    onCancelWhisperVadDownload: () -> Unit,
    onDownloadFsmnVad: () -> Unit = {},
    onCancelFsmnVadDownload: () -> Unit = {},
    onDeleteModel: (String) -> Unit = {},
    onClearSongCache: () -> Unit,
    onDeleteOwnedSrt: () -> Unit,
    onDismiss: () -> Unit,
) {
    var picker by remember { mutableStateOf<AiPicker?>(null) }
    var showDeleteVoxModelConfirm by remember { mutableStateOf(false) }
    var showVoxDownloadSourceDialog by remember { mutableStateOf(false) }
    var showVoxLicenseDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val openVoxRegistration: () -> Unit = {
        runCatching {
            context.startActivity(
                android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(VOXNEXUS_COMMERCIAL_REGISTRATION_URL),
                ),
            )
        }
    }
    val ggufPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            onImportVoxNexusModel(uri)
        }
    }
    LaunchedEffect(Unit) { onRefreshTranslationModels() }
    val recognitionName = AI_LANGUAGES.firstOrNull { it.first == language }?.second
        ?: R.string.music_ai_language_auto
    val vadName = when (vad) {
        AiVadKind.WHISPER_ASMR.id -> R.string.music_ai_vad_whisper_asmr
        AiVadKind.FSMN_VAD.id -> R.string.music_ai_vad_fsmn
        else -> R.string.music_ai_vad_silero
    }
    val displayName = when (displayMode) {
        AiLyricsDisplayMode.BILINGUAL -> R.string.music_ai_display_bilingual
        AiLyricsDisplayMode.TRANSLATION_ONLY -> R.string.music_ai_display_translation
        AiLyricsDisplayMode.ORIGINAL_ONLY -> R.string.music_ai_display_original
    }

    MusicModalBottomSheet(
        title = stringResource(R.string.music_ai_title),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            AiGroupTitle(stringResource(R.string.music_ai_group_subtitles))
            AiSwitchRow(
                icon = NextIcons.SmartButton,
                title = stringResource(R.string.music_ai_title),
                subtitle = stringResource(R.string.music_ai_description),
                checked = enabled,
                onCheckedChange = onEnabledChanged,
            )
            if (!generationMessage.isNullOrBlank()) {
                AiInlineNote(generationMessage)
            }
            AiDivider()
            AiSettingRow(
                icon = NextIcons.Language,
                title = stringResource(R.string.music_ai_language),
                subtitle = stringResource(recognitionName),
                onClick = { picker = AiPicker.RECOGNITION_LANGUAGE },
            )
            AiDivider()
            AiSettingRow(
                icon = Icons.Rounded.Translate,
                title = stringResource(R.string.music_ai_target_language),
                subtitle = aiTranslationLanguageName(translationTarget),
                onClick = { picker = AiPicker.TARGET_LANGUAGE },
            )

            AiGroupTitle(stringResource(R.string.music_ai_group_generation))
            AiSettingRow(
                icon = NextIcons.Audio,
                title = stringResource(R.string.music_ai_vad),
                subtitle = stringResource(vadName),
                onClick = { picker = AiPicker.VAD },
            )
            AiDivider()
            val selectedModel = AiModelCatalog.resolve(modelId)
            val selectedModelSubtitle = "${stringResource(selectedModel.nameRes)} · " +
                stringResource(selectedModel.coverageRes) +
                if (selectedModel.requiresProxy) {
                    " · ${stringResource(R.string.music_ai_model_proxy_required)}"
                } else {
                    ""
                }
            AiSettingRow(
                icon = NextIcons.Storage,
                title = stringResource(R.string.music_ai_model),
                subtitle = selectedModelSubtitle,
                onClick = { picker = AiPicker.MODEL },
            )
            AiGroupTitle(stringResource(R.string.music_ai_translation))
            AiSwitchRow(
                icon = Icons.Rounded.Translate,
                title = stringResource(R.string.music_ai_translation_enable),
                subtitle = stringResource(R.string.music_ai_translation_description),
                checked = translationEnabled,
                onCheckedChange = onTranslationEnabledChanged,
            )
            AiDivider()
            AiSettingRow(
                icon = NextIcons.Subtitle,
                title = stringResource(R.string.music_ai_lyrics_display),
                subtitle = stringResource(displayName),
                onClick = { picker = AiPicker.DISPLAY_MODE },
            )
            AiDivider()
            AiSettingRow(
                icon = NextIcons.Storage,
                title = stringResource(R.string.music_ai_translation_engine),
                subtitle = stringResource(
                    if (translationEngine == TRANSLATION_ENGINE_VOXNEXUS) {
                        R.string.music_ai_translation_engine_voxnexus
                    } else {
                        R.string.music_ai_translation_engine_mlkit
                    },
                ),
                onClick = { picker = AiPicker.TRANSLATION_ENGINE },
            )
            if (translationEngine == TRANSLATION_ENGINE_VOXNEXUS) {
                AiDivider()
                AiSettingRow(
                    icon = NextIcons.Storage,
                    title = stringResource(R.string.music_ai_translation_vox_model_title),
                    subtitle = voxNexusStatusText(voxNexusModelState),
                    onClick = { picker = AiPicker.VOX_MODEL },
                )
            } else {
                AiDivider()
                AiSettingRow(
                    icon = NextIcons.Cloud,
                    title = stringResource(R.string.music_ai_translation_models_title),
                    subtitle = stringResource(
                        R.string.music_ai_translation_models_summary,
                        translationModelState.downloaded.size,
                    ),
                    onClick = { picker = AiPicker.TRANSLATION_PACKS },
                )
            }
            if (aiSourceLanguageForEngine(recognitionLanguage, translationEngine) ==
                translationTarget
            ) {
                AiInlineNote(stringResource(R.string.music_ai_translation_same_language))
            }
            if (translationEngine == TRANSLATION_ENGINE_MLKIT) {
                TranslationModelFeedback(
                    language = translationTarget,
                    modelState = translationModelState,
                    onDownload = { onDownloadTranslationModel(translationTarget) },
                    onRetryTranslation = onRetryTranslation,
                )
            }

            AiGroupTitle(
                stringResource(
                    if (isVideo) R.string.music_ai_video_data else R.string.music_ai_song_data,
                ),
            )
            AiActionRow(
                icon = NextIcons.DeleteSweep,
                title = stringResource(
                    if (isVideo) {
                        R.string.music_ai_clear_video_cache
                    } else {
                        R.string.music_ai_clear_song_cache
                    },
                ),
                onClick = onClearSongCache,
            )
            AiDivider()
            AiActionRow(
                icon = NextIcons.Delete,
                title = stringResource(R.string.music_ai_delete_generated_srt),
                onClick = onDeleteOwnedSrt,
                destructive = true,
            )
        }
    }

    when (picker) {
        AiPicker.RECOGNITION_LANGUAGE -> AiSingleChoiceDialog(
            title = stringResource(R.string.music_ai_language),
            options = AI_LANGUAGES.map { (code, label) ->
                code to stringResource(label)
            },
            selected = language,
            onDismiss = { picker = null },
            onSelected = {
                onLanguageChanged(it)
                picker = null
            },
        )

        AiPicker.TARGET_LANGUAGE -> TranslationLanguagePicker(
            selected = translationTarget,
            engineId = translationEngine,
            onDismiss = { picker = null },
            onSelected = {
                onTranslationTargetChanged(it)
                picker = null
            },
        )

        AiPicker.TRANSLATION_ENGINE -> TranslationEnginePickerDialog(
            selectedEngineId = translationEngine,
            voxNexusState = voxNexusModelState,
            translationModelState = translationModelState,
            translationTarget = translationTarget,
            onDismiss = { picker = null },
            onSelected = {
                onTranslationEngineChanged(it)
                picker = null
            },
            onDownloadVoxNexusModel = {
                onDownloadVoxNexusModel(VOXNEXUS_DOWNLOAD_SOURCE_AUTO)
            },
            onCancelVoxNexusDownload = onCancelVoxNexusDownload,
            onDownloadTranslationModel = { onDownloadTranslationModel(translationTarget) },
            onManageTranslationPacks = { picker = AiPicker.TRANSLATION_PACKS },
        )

        AiPicker.VOX_MODEL -> VoxNexusModelDialog(
            state = voxNexusModelState,
            onDismiss = { picker = null },
            onImport = {
                ggufPicker.launch(
                    arrayOf("application/octet-stream", "*/*"),
                )
            },
            onDownload = { onDownloadVoxNexusModel(VOXNEXUS_DOWNLOAD_SOURCE_AUTO) },
            onChooseDownloadSource = { showVoxDownloadSourceDialog = true },
            onCancelDownload = onCancelVoxNexusDownload,
            onOpenOfficialPage = {
                runCatching {
                    context.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(VOXNEXUS_OFFICIAL_MODEL_PAGE),
                        ),
                    )
                }
            },
            onShowLicense = { showVoxLicenseDialog = true },
            onOpenRegistration = openVoxRegistration,
            onDeleteRequest = { showDeleteVoxModelConfirm = true },
        )

        AiPicker.MODEL -> AiModelPickerDialog(
            selectedModelId = AiModelCatalog.resolve(modelId).id,
            modelState = modelState,
            onDismiss = { picker = null },
            onSelected = { onModelChanged(it) },
            onDownload = onDownloadModel,
            onCancel = onCancelModelDownload,
            onDelete = onDeleteModel,
        )

        AiPicker.VAD -> VadPickerDialog(
            selectedVadId = vad,
            modelState = modelState,
            onDismiss = { picker = null },
            onSelected = {
                onVadChanged(it)
                picker = null
            },
            onDownloadWhisperVad = onDownloadWhisperVad,
            onCancelWhisperVadDownload = onCancelWhisperVadDownload,
            onDownloadFsmnVad = onDownloadFsmnVad,
            onCancelFsmnVadDownload = onCancelFsmnVadDownload,
        )

        AiPicker.DISPLAY_MODE -> AiSingleChoiceDialog(
            title = stringResource(R.string.music_ai_lyrics_display),
            options = listOf(
                AiLyricsDisplayMode.BILINGUAL.id to stringResource(
                    R.string.music_ai_display_bilingual,
                ),
                AiLyricsDisplayMode.TRANSLATION_ONLY.id to stringResource(
                    R.string.music_ai_display_translation,
                ),
                AiLyricsDisplayMode.ORIGINAL_ONLY.id to stringResource(
                    R.string.music_ai_display_original,
                ),
            ),
            selected = displayMode.id,
            onDismiss = { picker = null },
            onSelected = {
                onDisplayModeChanged(it)
                picker = null
            },
        )

        AiPicker.TRANSLATION_PACKS -> TranslationPacksDialog(
            targetLanguage = translationTarget,
            modelState = translationModelState,
            missingModels = missingTranslationModels,
            onDismiss = { picker = null },
            onTargetSelected = {
                onTranslationTargetChanged(it)
                picker = null
            },
            onDownload = onDownloadTranslationModel,
            onDelete = onDeleteTranslationModel,
            onRetryTranslation = onRetryTranslation,
        )

        null -> Unit
    }

    if (showVoxDownloadSourceDialog) {
        AiSingleChoiceDialog(
            title = stringResource(R.string.music_ai_translation_vox_download_source),
            options = listOf(
                VOXNEXUS_DOWNLOAD_SOURCE_AUTO to stringResource(
                    R.string.music_ai_translation_vox_source_auto,
                ),
            ) + VOXNEXUS_DOWNLOAD_SOURCES.map { source ->
                source.id to voxNexusSourceLabel(source.id)
            },
            selected = voxNexusModelState.sourceId ?: VOXNEXUS_DOWNLOAD_SOURCE_AUTO,
            onDismiss = { showVoxDownloadSourceDialog = false },
            onSelected = { sourceId ->
                showVoxDownloadSourceDialog = false
                onDownloadVoxNexusModel(sourceId)
            },
        )
    }

    if (showVoxLicenseDialog) {
        VoxNexusLicenseDialog(
            onDismiss = { showVoxLicenseDialog = false },
            onOpenRegistration = openVoxRegistration,
        )
    }

    if (showDeleteVoxModelConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteVoxModelConfirm = false },
            title = { Text(stringResource(R.string.music_ai_translation_vox_delete_title)) },
            text = { Text(stringResource(R.string.music_ai_translation_vox_model_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteVoxModelConfirm = false
                    onDeleteVoxNexusModel()
                }) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteVoxModelConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun AiGroupTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun AiDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(start = 40.dp),
    )
}

@Composable
private fun AiSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = NextIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun AiSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun AiActionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    val color = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (destructive) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = NextIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun AiInlineNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 40.dp, top = 8.dp),
    )
}

@Composable
private fun AiSingleChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (code, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = code == selected,
                                role = Role.RadioButton,
                                onClick = { onSelected(code) },
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = code == selected, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        val (labelTitle, labelPurposeTag) =
                            remember(label) { splitModelName(label) }
                        Column {
                            Text(labelTitle, style = MaterialTheme.typography.bodyLarge)
                            if (labelPurposeTag != null) {
                                AiOptionTags(
                                    purposeTag = labelPurposeTag,
                                    coverage = null,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private data class AiTranslationEngineOption(
    val id: String,
    val nameRes: Int,
    val coverageRes: Int,
    val descriptionRes: Int,
)

@Composable
private fun TranslationEnginePickerDialog(
    selectedEngineId: String,
    voxNexusState: VoxNexusModelState,
    translationModelState: AiTranslationModelState,
    translationTarget: String,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
    onDownloadVoxNexusModel: () -> Unit,
    onCancelVoxNexusDownload: () -> Unit,
    onDownloadTranslationModel: () -> Unit,
    onManageTranslationPacks: () -> Unit,
) {
    val engines = listOf(
        AiTranslationEngineOption(
            id = TRANSLATION_ENGINE_VOXNEXUS,
            nameRes = R.string.music_ai_translation_engine_voxnexus_name,
            coverageRes = R.string.music_ai_translation_engine_voxnexus_coverage,
            descriptionRes = R.string.music_ai_translation_engine_voxnexus_desc,
        ),
        AiTranslationEngineOption(
            id = TRANSLATION_ENGINE_MLKIT,
            nameRes = R.string.music_ai_translation_engine_mlkit_name,
            coverageRes = R.string.music_ai_translation_engine_mlkit_coverage,
            descriptionRes = R.string.music_ai_translation_engine_mlkit_desc,
        ),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_ai_translation_engine)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                engines.forEachIndexed { index, engine ->
                    val selected = engine.id == selectedEngineId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelected(engine.id) },
                            )
                            .padding(bottom = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                modifier = Modifier.height(48.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 12.dp),
                            ) {
                                val engineName = stringResource(engine.nameRes)
                                val (engineTitle, enginePurposeTag) =
                                    remember(engineName) { splitModelName(engineName) }
                                Text(
                                    text = engineTitle,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                AiOptionTags(
                                    purposeTag = enginePurposeTag,
                                    coverage = stringResource(engine.coverageRes),
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(engine.descriptionRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                when (engine.id) {
                                    TRANSLATION_ENGINE_VOXNEXUS -> VoxNexusOptionStatus(
                                        state = voxNexusState,
                                        onDownload = onDownloadVoxNexusModel,
                                        onCancel = onCancelVoxNexusDownload,
                                    )

                                    TRANSLATION_ENGINE_MLKIT -> MlKitOptionStatus(
                                        targetLanguage = translationTarget,
                                        state = translationModelState,
                                        onDownload = onDownloadTranslationModel,
                                        onManagePacks = onManageTranslationPacks,
                                    )
                                }
                            }
                        }
                    }
                    if (index != engines.lastIndex) HorizontalDivider()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.music_ai_model_done))
            }
        },
    )
}

@Composable
private fun VoxNexusOptionStatus(
    state: VoxNexusModelState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    if (!state.available) {
        Text(
            text = stringResource(R.string.music_ai_translation_vox_unavailable),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        return
    }
    val busy = state.importing || state.downloading
    if (busy) {
        val progress = state.progress
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            val statusText = when {
                state.cancelling -> stringResource(
                    R.string.music_ai_translation_vox_operation_cancelling,
                )

                state.downloading && progress != null -> stringResource(
                    R.string.music_ai_translation_vox_model_downloading,
                    (progress * 100).toInt(),
                    formatModelSize(state.downloadedBytes),
                    formatModelSize(state.totalBytes),
                )

                state.importing && progress != null -> stringResource(
                    R.string.music_ai_translation_vox_model_importing,
                    (progress * 100).toInt(),
                )

                state.importing && !state.downloading -> stringResource(
                    R.string.music_ai_translation_vox_model_checking,
                )

                else -> stringResource(
                    R.string.music_ai_translation_vox_model_download_starting,
                )
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onCancel,
                enabled = !state.cancelling,
            ) {
                Text(
                    stringResource(
                        if (state.cancelling) {
                            R.string.music_ai_translation_vox_operation_cancelling
                        } else {
                            R.string.music_ai_translation_vox_cancel_operation
                        },
                    ),
                )
            }
        }
        return
    }
    if (state.imported) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Icon(
                NextIcons.CheckBox,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.music_ai_model_downloaded),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (!state.error.isNullOrBlank()) {
            Text(
                text = state.error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp),
    ) {
        val hasError = !state.error.isNullOrBlank()
        val statusText = when {
            hasError -> state.error.orEmpty()
            state.partialBytes > 0L -> stringResource(
                R.string.music_ai_translation_vox_model_partial,
                formatModelSize(state.partialBytes),
            )

            state.invalidBytes > 0L -> stringResource(
                R.string.music_ai_translation_vox_model_invalid,
                formatModelSize(state.invalidBytes),
            )

            else -> stringResource(R.string.music_ai_model_not_downloaded_short)
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = if (hasError) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDownload) {
            Text(
                stringResource(
                    if (hasError) {
                        R.string.music_ai_retry
                    } else {
                        R.string.music_ai_translation_vox_model_download
                    },
                ),
            )
        }
    }
}

@Composable
private fun MlKitOptionStatus(
    targetLanguage: String,
    state: AiTranslationModelState,
    onDownload: () -> Unit,
    onManagePacks: () -> Unit,
) {
    val progress = state.progress[targetLanguage]
    val busy = targetLanguage in state.busy
    val error = state.errors[targetLanguage] ?: state.errors[""]
    val downloaded = targetLanguage == "en" || targetLanguage in state.downloaded
    if (busy) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }
        Text(
            text = if (progress != null) {
                stringResource(
                    R.string.music_ai_translation_pack_progress,
                    (progress * 100).toInt(),
                )
            } else {
                stringResource(R.string.music_ai_translation_pack_busy)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        return
    }
    if (downloaded && error.isNullOrBlank()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Icon(
                NextIcons.CheckBox,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.music_ai_model_downloaded),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onManagePacks) {
                Text(stringResource(R.string.music_ai_translation_manage_packs))
            }
        }
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp),
    ) {
        val hasError = !error.isNullOrBlank()
        val statusText = when {
            hasError -> error.orEmpty()
            targetLanguage == "en" -> stringResource(
                R.string.music_ai_translation_english_builtin,
            )

            else -> stringResource(R.string.music_ai_translation_pack_missing)
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = if (hasError) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
        )
        if (targetLanguage != "en") {
            TextButton(onClick = onDownload) {
                Text(
                    stringResource(
                        if (hasError) {
                            R.string.music_ai_retry
                        } else {
                            R.string.music_ai_translation_pack_download
                        },
                    ),
                )
            }
        }
    }
}

private data class AiVadOption(
    val id: String,
    val nameRes: Int,
    val coverageRes: Int,
    val descriptionRes: Int,
)

@Composable
private fun VadPickerDialog(
    selectedVadId: String,
    modelState: AiModelState,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
    onDownloadWhisperVad: () -> Unit,
    onCancelWhisperVadDownload: () -> Unit,
    onDownloadFsmnVad: () -> Unit,
    onCancelFsmnVadDownload: () -> Unit,
) {
    val options = listOf(
        AiVadOption(
            id = AiVadKind.SILERO.id,
            nameRes = R.string.music_ai_vad_silero,
            coverageRes = R.string.music_ai_vad_silero_coverage,
            descriptionRes = R.string.music_ai_vad_silero_desc,
        ),
        AiVadOption(
            id = AiVadKind.WHISPER_ASMR.id,
            nameRes = R.string.music_ai_vad_whisper_asmr,
            coverageRes = R.string.music_ai_vad_whisper_coverage,
            descriptionRes = R.string.music_ai_vad_whisper_desc,
        ),
        AiVadOption(
            id = AiVadKind.FSMN_VAD.id,
            nameRes = R.string.music_ai_vad_fsmn,
            coverageRes = R.string.music_ai_vad_fsmn_coverage,
            descriptionRes = R.string.music_ai_vad_fsmn_desc,
        ),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_ai_vad)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                options.forEachIndexed { index, option ->
                    val selected = option.id == selectedVadId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelected(option.id) },
                            )
                            .padding(bottom = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                modifier = Modifier.height(48.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 12.dp),
                            ) {
                                val optionName = stringResource(option.nameRes)
                                val (optionTitle, optionPurposeTag) =
                                    remember(optionName) { splitModelName(optionName) }
                                Text(
                                    text = optionTitle,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                AiOptionTags(
                                    purposeTag = optionPurposeTag,
                                    coverage = stringResource(option.coverageRes),
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(option.descriptionRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                when (option.id) {
                                    AiVadKind.WHISPER_ASMR.id -> VadOptionStatus(
                                        vadKind = AiVadKind.WHISPER_ASMR,
                                        state = modelState.whisperVad,
                                        onDownload = onDownloadWhisperVad,
                                        onCancel = onCancelWhisperVadDownload,
                                    )

                                    AiVadKind.FSMN_VAD.id -> VadOptionStatus(
                                        vadKind = AiVadKind.FSMN_VAD,
                                        state = modelState.fsmnVad,
                                        onDownload = onDownloadFsmnVad,
                                        onCancel = onCancelFsmnVadDownload,
                                    )
                                }
                            }
                        }
                    }
                    if (index != options.lastIndex) HorizontalDivider()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.music_ai_model_done))
            }
        },
    )
}

@Composable
private fun VadOptionStatus(
    vadKind: AiVadKind,
    state: AiModelDownloadState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    val isWhisper = vadKind == AiVadKind.WHISPER_ASMR
    val status = state.status
    val statusContainerColor = when (status) {
        AiModelStatus.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    if (status == AiModelStatus.DOWNLOADING) {
        LinearProgressIndicator(
            progress = { state.progress ?: 0f },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
    }
    when (status) {
        AiModelStatus.READY -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Icon(
                NextIcons.CheckBox,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.music_ai_model_downloaded),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        AiModelStatus.NOT_DOWNLOADED,
        AiModelStatus.ERROR,
        -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            val statusText = when {
                status == AiModelStatus.ERROR ->
                    state.error ?: stringResource(
                        if (isWhisper) {
                            R.string.music_ai_vad_whisper_error
                        } else {
                            R.string.music_ai_vad_fsmn_error
                        },
                    )

                isWhisper -> stringResource(R.string.music_ai_vad_whisper_not_downloaded)
                else -> stringResource(R.string.music_ai_vad_fsmn_not_downloaded)
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = statusContainerColor,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDownload) {
                Text(
                    stringResource(
                        when {
                            status == AiModelStatus.ERROR -> R.string.music_ai_retry
                            isWhisper -> R.string.music_ai_vad_whisper_download
                            else -> R.string.music_ai_vad_fsmn_download
                        },
                    ),
                )
            }
        }

        AiModelStatus.DOWNLOADING,
        AiModelStatus.PREPARING,
        -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Text(
                text = stringResource(
                    when {
                        status == AiModelStatus.PREPARING && isWhisper ->
                            R.string.music_ai_vad_whisper_preparing

                        status == AiModelStatus.PREPARING ->
                            R.string.music_ai_vad_fsmn_preparing

                        isWhisper -> R.string.music_ai_vad_whisper_downloading
                        else -> R.string.music_ai_vad_fsmn_downloading
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        }

        AiModelStatus.DELETING -> Unit
    }
}

@Composable
private fun TranslationLanguagePicker(
    selected: String,
    engineId: String = TRANSLATION_ENGINE_VOXNEXUS,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val supported = aiTranslationTargetLanguages(engineId)
    val languages = remember(query, supported) {
        supported
            .sortedWith(
                compareByDescending<String> { it in AI_TRANSLATION_COMMON_LANGUAGES }
                    .thenBy { aiTranslationLanguageName(it) },
            )
            .filter { code ->
                query.isBlank() ||
                    code.contains(query.trim(), ignoreCase = true) ||
                    aiTranslationLanguageName(code).contains(query.trim(), ignoreCase = true)
            }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_ai_target_language)) },
        text = {
            Column {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    languages.forEach { code ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .selectable(
                                    selected = code == selected,
                                    role = Role.RadioButton,
                                    onClick = { onSelected(code) },
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = code == selected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = aiTranslationLanguageName(code),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun TranslationPacksDialog(
    targetLanguage: String,
    modelState: AiTranslationModelState,
    missingModels: Set<String>,
    onDismiss: () -> Unit,
    onTargetSelected: (String) -> Unit,
    onDownload: (String) -> Unit,
    onDelete: (String) -> Unit,
    onRetryTranslation: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val languages = remember(query) {
        AI_TRANSLATION_LANGUAGE_CODES
            .sortedWith(
                compareByDescending<String> { it in modelState.downloaded }
                    .thenByDescending { it in AI_TRANSLATION_COMMON_LANGUAGES }
                    .thenBy { aiTranslationLanguageName(it) },
            )
            .filter { code ->
                query.isBlank() ||
                    aiTranslationLanguageName(code).contains(query.trim(), ignoreCase = true)
            }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_ai_translation_models_title)) },
        text = {
            Column {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    languages.forEach { code ->
                        TranslationPackRow(
                            language = code,
                            selected = code == targetLanguage,
                            downloaded = code in modelState.downloaded,
                            busy = code in modelState.busy,
                            progress = modelState.progress[code],
                            error = modelState.errors[code],
                            required = code in missingModels,
                            onSelect = { onTargetSelected(code) },
                            onDownload = { onDownload(code) },
                            onDelete = { onDelete(code) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun TranslationPackRow(
    language: String,
    selected: Boolean,
    downloaded: Boolean,
    busy: Boolean,
    progress: Float?,
    error: String?,
    required: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            modifier = Modifier.height(48.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 12.dp),
        ) {
            Text(
                text = aiTranslationLanguageName(language),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = when {
                    language == "en" -> stringResource(
                        R.string.music_ai_translation_english_builtin,
                    )
                    busy && progress != null -> stringResource(
                        R.string.music_ai_translation_pack_progress,
                        (progress * 100).toInt(),
                    )
                    busy -> stringResource(R.string.music_ai_translation_pack_busy)
                    downloaded -> stringResource(R.string.music_ai_translation_pack_ready)
                    required -> stringResource(R.string.music_ai_translation_pack_required)
                    else -> stringResource(R.string.music_ai_translation_pack_size)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (error != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (busy) {
                LinearProgressIndicator(
                    progress = { progress ?: 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            language == "en" -> Icon(
                NextIcons.CheckBox,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 12.dp),
            )
            busy -> Unit
            downloaded -> TextButton(onClick = onDelete) {
                Text(stringResource(R.string.music_ai_translation_pack_delete))
            }
            else -> TextButton(onClick = onDownload) {
                Text(
                    stringResource(
                        if (error == null) {
                            R.string.music_ai_translation_pack_download
                        } else {
                            R.string.music_ai_translation_pack_retry_short
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun voxNexusStatusText(state: VoxNexusModelState): String = when {
    !state.available -> stringResource(
        R.string.music_ai_translation_vox_unavailable,
    )

    state.cancelling -> stringResource(
        R.string.music_ai_translation_vox_operation_cancelling,
    )

    state.downloading && state.progress != null -> stringResource(
        R.string.music_ai_translation_vox_model_downloading,
        (state.progress * 100).toInt(),
        formatModelSize(state.downloadedBytes),
        formatModelSize(state.totalBytes),
    )

    state.importing && state.progress != null -> stringResource(
        R.string.music_ai_translation_vox_model_importing,
        (state.progress * 100).toInt(),
    )

    state.importing && !state.downloading -> stringResource(
        R.string.music_ai_translation_vox_model_checking,
    )

    state.downloading -> stringResource(
        R.string.music_ai_translation_vox_model_download_starting,
    )

    state.imported -> stringResource(
        R.string.music_ai_translation_vox_model_ready,
        state.fileName.orEmpty(),
        formatModelSize(state.sizeBytes),
    )

    state.error != null -> state.error.orEmpty()
    state.partialBytes > 0L -> stringResource(
        R.string.music_ai_translation_vox_model_partial,
        formatModelSize(state.partialBytes),
    )

    state.invalidBytes > 0L -> stringResource(
        R.string.music_ai_translation_vox_model_invalid,
        formatModelSize(state.invalidBytes),
    )

    else -> stringResource(R.string.music_ai_translation_vox_model_not_imported)
}

@Composable
private fun VoxNexusModelDialog(
    state: VoxNexusModelState,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
    onDownload: () -> Unit,
    onChooseDownloadSource: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenOfficialPage: () -> Unit,
    onShowLicense: () -> Unit,
    onOpenRegistration: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_ai_translation_vox_model_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = if (state.imported && !state.importing) {
                            NextIcons.CheckBox
                        } else {
                            NextIcons.Storage
                        },
                        contentDescription = null,
                        tint = if (state.imported && !state.importing) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = voxNexusStatusText(state),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.error != null && !state.imported) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        if (state.imported && state.error != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = state.error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                if (state.importing) {
                    LinearProgressIndicator(
                        progress = { state.progress ?: 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
                if (state.available) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.importing) {
                            TextButton(onClick = onCancelDownload, enabled = !state.cancelling) {
                                Text(
                                    stringResource(
                                        if (state.cancelling) {
                                            R.string.music_ai_translation_vox_operation_cancelling
                                        } else {
                                            R.string.music_ai_translation_vox_cancel_operation
                                        },
                                    ),
                                )
                            }
                        } else {
                            TextButton(onClick = onDownload) {
                                Text(
                                    stringResource(
                                        if (state.imported) {
                                            R.string.music_ai_translation_vox_model_redownload
                                        } else {
                                            R.string.music_ai_translation_vox_model_download
                                        },
                                    ),
                                )
                            }
                            TextButton(onClick = onChooseDownloadSource) {
                                Text(stringResource(R.string.music_ai_translation_vox_choose_source))
                            }
                            TextButton(onClick = onImport) {
                                Text(
                                    stringResource(
                                        if (state.imported) {
                                            R.string.music_ai_translation_vox_model_replace
                                        } else {
                                            R.string.music_ai_translation_vox_model_import
                                        },
                                    ),
                                )
                            }
                            if (state.imported) {
                                TextButton(onClick = onDeleteRequest) {
                                    Text(
                                        stringResource(
                                            R.string.music_ai_translation_vox_model_delete,
                                        ),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                        TextButton(onClick = onOpenOfficialPage) {
                            Text(stringResource(R.string.music_ai_translation_vox_official_page))
                        }
                        TextButton(onClick = onShowLicense) {
                            Text(stringResource(R.string.music_ai_translation_vox_license))
                        }
                        TextButton(onClick = onOpenRegistration) {
                            Text(
                                stringResource(
                                    R.string.music_ai_translation_vox_register_commercial,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.music_ai_translation_vox_attribution),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AiInlineNote(stringResource(R.string.music_ai_translation_vox_engine_note))
                AiInlineNote(stringResource(R.string.music_ai_translation_vox_download_note))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.music_ai_model_done))
            }
        },
    )
}

@Composable
private fun voxNexusSourceLabel(sourceId: String): String = when (sourceId) {
    "direct" -> stringResource(R.string.music_ai_translation_vox_source_direct)
    "ghproxy" -> stringResource(R.string.music_ai_translation_vox_source_ghproxy)
    "ghfast" -> stringResource(R.string.music_ai_translation_vox_source_ghfast)
    "ghproxyNet" -> stringResource(R.string.music_ai_translation_vox_source_ghproxy_net)
    else -> sourceId
}

@Composable
private fun VoxNexusLicenseDialog(
    onDismiss: () -> Unit,
    onOpenRegistration: () -> Unit,
) {
    val context = LocalContext.current
    var selectedFile by remember { mutableStateOf("LICENSE") }
    val licenseText = remember(selectedFile) {
        runCatching {
            context.assets.open("voxnexus-model/$selectedFile").use { input ->
                input.readBytes().decodeToString()
            }
        }.getOrDefault("License file unavailable: $selectedFile")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_ai_translation_vox_license_title)) },
        text = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("LICENSE", "NOTICE", "GEMMA_TERMS").forEach { fileName ->
                        FilterChip(
                            selected = selectedFile == fileName,
                            onClick = { selectedFile = fileName },
                            label = { Text(fileName) },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.music_ai_translation_vox_license_commercial_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Text(
                    text = licenseText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenRegistration) {
                Text(stringResource(R.string.music_ai_translation_vox_register_commercial))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done))
            }
        },
    )
}

private fun formatModelSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "${bytes / 1024L / 1024L} MB"
    else -> "${bytes / 1024L} KB"
}

@Composable
private fun TranslationModelFeedback(
    language: String,
    modelState: AiTranslationModelState,
    onDownload: () -> Unit,
    onRetryTranslation: () -> Unit,
) {
    val busy = language in modelState.busy
    val error = modelState.errors[language] ?: modelState.errors[""]
    val details = modelState.errorDetails[language] ?: modelState.errorDetails[""]
    var showDetails by remember { mutableStateOf(false) }
    if (!busy && error == null) return
    Column(modifier = Modifier.padding(start = 40.dp, top = 8.dp)) {
        if (busy) {
            val progress = modelState.progress[language]
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(
                text = if (progress != null) {
                    stringResource(
                        R.string.music_ai_translation_pack_progress,
                        (progress * 100).toInt(),
                    )
                } else {
                    stringResource(R.string.music_ai_translation_pack_busy)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDownload) {
                    Text(stringResource(R.string.music_ai_translation_pack_retry))
                }
                TextButton(onClick = onRetryTranslation) {
                    Text(stringResource(R.string.music_ai_translation_retry_failed))
                }
                if (!details.isNullOrBlank()) {
                    TextButton(onClick = { showDetails = !showDetails }) {
                        Text(stringResource(R.string.music_ai_translation_technical_details))
                    }
                }
            }
            if (showDetails && !details.isNullOrBlank()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.heightIn(max = 220.dp),
                )
            }
        }
    }
}

@Composable
private fun AiModelPickerDialog(
    selectedModelId: String,
    modelState: AiModelState,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var showMore by remember {
        mutableStateOf(
            AiModelCatalog.find(selectedModelId)?.group == AiModelGroup.MORE,
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_ai_model_picker_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.music_ai_model_group_main),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                AiModelCatalog.primaryModels.forEach { spec ->
                    AiModelOptionCard(
                        spec = spec,
                        selected = spec.id == selectedModelId,
                        state = modelState.model(spec.id),
                        onSelected = { onSelected(spec.id) },
                        onDownload = { onDownload(spec.id) },
                        onCancel = { onCancel(spec.id) },
                        onDelete = { onDelete(spec.id) },
                    )
                    HorizontalDivider()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showMore = !showMore }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.music_ai_model_group_more),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = NextIcons.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.rotate(if (showMore) 180f else 0f),
                    )
                }
                if (showMore) {
                    val moreModels = AiModelCatalog.moreModels
                    moreModels.forEachIndexed { index, spec ->
                        AiModelOptionCard(
                            spec = spec,
                            selected = spec.id == selectedModelId,
                            state = modelState.model(spec.id),
                            onSelected = { onSelected(spec.id) },
                            onDownload = { onDownload(spec.id) },
                            onCancel = { onCancel(spec.id) },
                            onDelete = { onDelete(spec.id) },
                        )
                        if (index != moreModels.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.music_ai_model_done))
            }
        },
    )
}

@Composable
private fun AiModelTag(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = contentColor,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .background(color = containerColor, shape = MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun splitModelName(fullName: String): Pair<String, String?> {
    val open = fullName.indexOfFirst { it == '（' || it == '(' }
    if (open <= 0) return fullName to null
    val closeChar = if (fullName[open] == '（') '）' else ')'
    val close = fullName.indexOf(closeChar, open + 1)
    if (close <= open + 1) return fullName to null
    return fullName.substring(0, open).trim() to fullName.substring(open + 1, close).trim()
}

@Composable
private fun AiOptionTags(
    purposeTag: String?,
    coverage: String?,
    modifier: Modifier = Modifier,
) {
    val tagScheme = LocalAppLightColorScheme.current ?: MaterialTheme.colorScheme
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (purposeTag != null) {
            AiModelTag(
                text = purposeTag,
                containerColor = tagScheme.tertiary,
                contentColor = Color.White,
            )
        }
        if (coverage != null) {
            AiModelTag(
                text = coverage,
                containerColor = tagScheme.primary,
                contentColor = Color.White,
            )
        }
    }
}

@Composable
private fun AiModelOptionCard(
    spec: AiModelSpec,
    selected: Boolean,
    state: AiModelDownloadState,
    onSelected: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val status = state.status
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelected,
            )
            .padding(bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            RadioButton(
                selected = selected,
                onClick = null,
                modifier = Modifier.height(48.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 12.dp),
            ) {
                val fullName = stringResource(spec.nameRes)
                val (modelName, purposeTag) = remember(fullName) { splitModelName(fullName) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = modelName,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .alignByBaseline(),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.music_ai_model_size, spec.sizeMb),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                AiOptionTags(
                    purposeTag = purposeTag,
                    coverage = stringResource(spec.coverageRes),
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (spec.requiresProxy) {
                    Text(
                        text = stringResource(R.string.music_ai_model_proxy_required),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .background(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = MaterialTheme.shapes.small,
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(spec.descriptionRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (status == AiModelStatus.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { state.progress ?: 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
                when (status) {
                    AiModelStatus.READY -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Icon(
                            NextIcons.CheckBox,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.music_ai_model_downloaded),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDelete) {
                            Text(
                                stringResource(R.string.music_ai_delete_model),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    AiModelStatus.NOT_DOWNLOADED,
                    AiModelStatus.ERROR,
                    -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        val statusText = when {
                            status == AiModelStatus.ERROR ->
                                state.error ?: stringResource(R.string.music_ai_model_error)
                            state.error != null -> state.error.orEmpty()
                            else -> stringResource(R.string.music_ai_model_not_downloaded_short)
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status == AiModelStatus.ERROR) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDownload) {
                            Text(
                                stringResource(
                                    if (status == AiModelStatus.ERROR) {
                                        R.string.music_ai_retry
                                    } else {
                                        R.string.music_ai_model_download
                                    },
                                ),
                            )
                        }
                    }

                    AiModelStatus.DOWNLOADING,
                    AiModelStatus.PREPARING,
                    -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (status == AiModelStatus.PREPARING) {
                                    R.string.music_ai_model_preparing
                                } else {
                                    R.string.music_ai_model_downloading
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onCancel) {
                            Text(stringResource(R.string.cancel))
                        }
                    }

                    AiModelStatus.DELETING -> Text(
                        text = stringResource(R.string.music_ai_model_deleting),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

