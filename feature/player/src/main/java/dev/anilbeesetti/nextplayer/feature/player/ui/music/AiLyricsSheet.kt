package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_MLKIT
import dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_VOXNEXUS
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.player.ai.AI_TRANSLATION_COMMON_LANGUAGES
import dev.anilbeesetti.nextplayer.feature.player.ai.AI_TRANSLATION_LANGUAGE_CODES
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsDisplayMode
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelCatalog
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelDownloadState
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
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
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
            if (vad == AiVadKind.WHISPER_ASMR.id) {
                VadDownloadStatus(
                    vadKind = AiVadKind.WHISPER_ASMR,
                    state = modelState.whisperVad,
                    onDownload = onDownloadWhisperVad,
                    onCancel = onCancelWhisperVadDownload,
                )
            } else if (vad == AiVadKind.FSMN_VAD.id) {
                VadDownloadStatus(
                    vadKind = AiVadKind.FSMN_VAD,
                    state = modelState.fsmnVad,
                    onDownload = onDownloadFsmnVad,
                    onCancel = onCancelFsmnVadDownload,
                )
            }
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
            SelectedModelStatus(
                state = modelState.model(selectedModel.id),
                onDownload = { onDownloadModel(selectedModel.id) },
                onCancel = { onCancelModelDownload(selectedModel.id) },
                onDelete = { onDeleteModel(selectedModel.id) },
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
                VoxNexusModelSection(
                    state = voxNexusModelState,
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
            onDismiss = { picker = null },
            onSelected = {
                onTranslationEngineChanged(it)
                picker = null
            },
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
            onDismiss = { picker = null },
            onSelected = {
                onVadChanged(it)
                picker = null
            },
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
                    Text(stringResource(R.string.delete))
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
        modifier = Modifier.padding(top = 22.dp, bottom = 10.dp),
    )
}

@Composable
private fun AiDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(start = 56.dp),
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
            .selectable(selected = false, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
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
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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
            .selectable(selected = false, onClick = onClick)
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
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
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 44.dp, top = 8.dp),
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
                            .selectable(
                                selected = code == selected,
                                onClick = { onSelected(code) },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = code == selected, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyLarge)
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
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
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
                    .verticalScroll(rememberScrollState()),
            ) {
                engines.forEachIndexed { index, engine ->
                    val selected = engine.id == selectedEngineId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                onClick = { onSelected(engine.id) },
                            )
                            .padding(vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelected(engine.id) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(engine.nameRes),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = stringResource(engine.coverageRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(engine.descriptionRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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

private data class AiVadOption(
    val id: String,
    val nameRes: Int,
    val coverageRes: Int,
    val descriptionRes: Int,
)

@Composable
private fun VadPickerDialog(
    selectedVadId: String,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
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
                    .verticalScroll(rememberScrollState()),
            ) {
                options.forEachIndexed { index, option ->
                    val selected = option.id == selectedVadId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                onClick = { onSelected(option.id) },
                            )
                            .padding(vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelected(option.id) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(option.nameRes),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = stringResource(option.coverageRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(option.descriptionRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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
                                .selectable(
                                    selected = code == selected,
                                    onClick = { onSelected(code) },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = code == selected, onClick = null)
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
            .selectable(selected = selected, onClick = onSelect)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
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
                style = MaterialTheme.typography.bodySmall,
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
private fun VoxNexusModelSection(
    state: VoxNexusModelState,
    onImport: () -> Unit,
    onDownload: () -> Unit,
    onChooseDownloadSource: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenOfficialPage: () -> Unit,
    onShowLicense: () -> Unit,
    onOpenRegistration: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    Column {
        AiDivider()
        AiSettingRow(
            icon = NextIcons.Storage,
            title = stringResource(R.string.music_ai_translation_vox_model_title),
            subtitle = when {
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
                state.error != null -> state.error
                state.partialBytes > 0L -> stringResource(
                    R.string.music_ai_translation_vox_model_partial,
                    formatModelSize(state.partialBytes),
                )
                state.invalidBytes > 0L -> stringResource(
                    R.string.music_ai_translation_vox_model_invalid,
                    formatModelSize(state.invalidBytes),
                )
                else -> stringResource(R.string.music_ai_translation_vox_model_not_imported)
            },
            onClick = { if (state.available && !state.importing && !state.downloading) onImport() },
            trailing = {
                if (state.imported && !state.importing) {
                    Icon(
                        NextIcons.Delete,
                        contentDescription = stringResource(
                            R.string.music_ai_translation_vox_model_delete,
                        ),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .size(22.dp)
                            .selectable(selected = false, onClick = onDeleteRequest),
                    )
                } else if (state.imported) {
                    Icon(
                        NextIcons.CheckBox,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                } else {
                    Icon(
                        NextIcons.Cloud,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        )
        if (state.importing) {
            LinearProgressIndicator(
                progress = { state.progress ?: 0f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp, end = 12.dp),
            )
        }
        if (state.available) {
            FlowRow(
                modifier = Modifier.padding(start = 36.dp, top = 2.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
                }
                TextButton(onClick = onOpenOfficialPage) {
                    Text(stringResource(R.string.music_ai_translation_vox_official_page))
                }
                TextButton(onClick = onShowLicense) {
                    Text(stringResource(R.string.music_ai_translation_vox_license))
                }
                TextButton(onClick = onOpenRegistration) {
                    Text(stringResource(R.string.music_ai_translation_vox_register_commercial))
                }
            }
        }
        if (state.imported && state.error != null) {
            AiInlineNote(state.error)
        }
        Text(
            text = stringResource(R.string.music_ai_translation_vox_attribution),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 44.dp, top = 8.dp),
        )
        AiInlineNote(stringResource(R.string.music_ai_translation_vox_engine_note))
        AiInlineNote(stringResource(R.string.music_ai_translation_vox_download_note))
    }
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("LICENSE", "NOTICE", "GEMMA_TERMS").forEach { fileName ->
                        TextButton(onClick = { selectedFile = fileName }) {
                            Text(
                                fileName,
                                color = if (selectedFile == fileName) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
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
    Column(modifier = Modifier.padding(start = 44.dp, top = 8.dp)) {
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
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
private fun SelectedModelStatus(
    state: AiModelDownloadState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val status = state.status
    Column(modifier = Modifier.padding(start = 44.dp, bottom = 8.dp)) {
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
                    style = MaterialTheme.typography.bodySmall,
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
            -> Column(modifier = Modifier.padding(top = 4.dp)) {
                val statusText = when {
                    status == AiModelStatus.ERROR ->
                        state.error ?: stringResource(R.string.music_ai_model_error)
                    state.error != null -> state.error.orEmpty()
                    else -> stringResource(R.string.music_ai_model_not_downloaded_short)
                }
                if (statusText.isNotBlank()) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status == AiModelStatus.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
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
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onCancel) {
                    Text(stringResource(R.string.cancel))
                }
            }

            AiModelStatus.DELETING -> Text(
                text = stringResource(R.string.music_ai_model_deleting),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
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
                AiModelCatalog.models.forEachIndexed { index, spec ->
                    AiModelOptionCard(
                        spec = spec,
                        selected = spec.id == selectedModelId,
                        state = modelState.model(spec.id),
                        onSelected = { onSelected(spec.id) },
                        onDownload = { onDownload(spec.id) },
                        onCancel = { onCancel(spec.id) },
                        onDelete = { onDelete(spec.id) },
                    )
                    if (index != AiModelCatalog.models.lastIndex) {
                        HorizontalDivider()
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
            .selectable(selected = selected, onClick = onSelected)
            .padding(vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            RadioButton(selected = selected, onClick = onSelected)
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(spec.nameRes),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.music_ai_model_size, spec.sizeMb),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = stringResource(spec.coverageRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (spec.requiresProxy) {
                    Text(
                        text = stringResource(R.string.music_ai_model_proxy_required),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .background(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(4.dp),
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(spec.descriptionRes),
                    style = MaterialTheme.typography.bodySmall,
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

@Composable
private fun VadDownloadStatus(
    vadKind: AiVadKind,
    state: AiModelDownloadState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    val isWhisper = vadKind == AiVadKind.WHISPER_ASMR
    val status = state.status
    val statusText = when (status) {
        AiModelStatus.NOT_DOWNLOADED -> stringResource(
            if (isWhisper) {
                R.string.music_ai_vad_whisper_not_downloaded
            } else {
                R.string.music_ai_vad_fsmn_not_downloaded
            },
        )
        AiModelStatus.DOWNLOADING -> stringResource(
            if (isWhisper) {
                R.string.music_ai_vad_whisper_downloading
            } else {
                R.string.music_ai_vad_fsmn_downloading
            },
        )
        AiModelStatus.PREPARING -> stringResource(
            if (isWhisper) {
                R.string.music_ai_vad_whisper_preparing
            } else {
                R.string.music_ai_vad_fsmn_preparing
            },
        )
        AiModelStatus.READY -> stringResource(
            if (isWhisper) {
                R.string.music_ai_vad_whisper_ready
            } else {
                R.string.music_ai_vad_fsmn_ready
            },
        )
        AiModelStatus.ERROR -> state.error ?: stringResource(
            if (isWhisper) {
                R.string.music_ai_vad_whisper_error
            } else {
                R.string.music_ai_vad_fsmn_error
            },
        )
        AiModelStatus.DELETING -> ""
    }
    Column(modifier = Modifier.padding(start = 44.dp, bottom = 8.dp)) {
        if (statusText.isNotBlank()) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (status == AiModelStatus.ERROR) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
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
            AiModelStatus.NOT_DOWNLOADED,
            AiModelStatus.ERROR,
            -> TextButton(onClick = onDownload) {
                Text(
                    stringResource(
                        if (isWhisper) {
                            R.string.music_ai_vad_whisper_download
                        } else {
                            R.string.music_ai_vad_fsmn_download
                        },
                    ),
                )
            }
            AiModelStatus.DOWNLOADING,
            AiModelStatus.PREPARING,
            -> OutlinedButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
            else -> Unit
        }
    }
}
