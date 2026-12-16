package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelStatus
import dev.anilbeesetti.nextplayer.feature.player.ai.AiVadKind

internal val AI_LANGUAGES = listOf(
    "auto" to R.string.music_ai_language_auto,
    "zh" to R.string.music_ai_language_zh,
    "en" to R.string.music_ai_language_en,
    "ja" to R.string.music_ai_language_ja,
    "ko" to R.string.music_ai_language_ko,
    "yue" to R.string.music_ai_language_yue,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiLyricsSheet(
    enabled: Boolean,
    language: String,
    vad: String,
    modelState: AiModelState,
    onEnabledChanged: (Boolean) -> Unit,
    onLanguageChanged: (String) -> Unit,
    onVadChanged: (String) -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDownloadWhisperVad: () -> Unit,
    onCancelWhisperVadDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    onClearSongCache: () -> Unit,
    onDeleteOwnedSrt: () -> Unit,
    onDismiss: () -> Unit,
) {
    MusicModalBottomSheet(
        title = stringResource(R.string.music_ai_title),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp),
        ) {
            EnableAiCard(
                enabled = enabled,
                onEnabledChanged = onEnabledChanged,
            )
            Spacer(Modifier.height(24.dp))
            AiSectionTitle(stringResource(R.string.music_ai_language))
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AI_LANGUAGES.forEach { (code, labelRes) ->
                    FilterChip(
                        selected = language == code,
                        onClick = { onLanguageChanged(code) },
                        label = { Text(stringResource(labelRes)) },
                        leadingIcon = if (language == code) {
                            {
                                Icon(
                                    imageVector = NextIcons.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            AiSectionTitle(stringResource(R.string.music_ai_vad))
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VadOption(
                    selected = vad == AiVadKind.SILERO.id,
                    title = stringResource(R.string.music_ai_vad_silero),
                    description = stringResource(R.string.music_ai_vad_silero_desc),
                    onClick = { onVadChanged(AiVadKind.SILERO.id) },
                )
                VadOption(
                    selected = vad == AiVadKind.WHISPER_ASMR.id,
                    title = stringResource(R.string.music_ai_vad_whisper_asmr),
                    description = stringResource(R.string.music_ai_vad_whisper_desc),
                    onClick = { onVadChanged(AiVadKind.WHISPER_ASMR.id) },
                )
            }
            if (vad == AiVadKind.WHISPER_ASMR.id) {
                Spacer(Modifier.height(10.dp))
                WhisperVadStatus(
                    modelState = modelState,
                    onDownload = onDownloadWhisperVad,
                    onCancel = onCancelWhisperVadDownload,
                )
            }
            Spacer(Modifier.height(24.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(20.dp))
            AiSectionTitle(stringResource(R.string.music_ai_model))
            Spacer(Modifier.height(10.dp))
            AiModelCard(
                modelState = modelState,
                onDownload = onDownload,
                onCancel = onCancelDownload,
                onDelete = onDeleteModel,
            )
            Spacer(Modifier.height(24.dp))
            AiSectionTitle(stringResource(R.string.music_ai_song_data))
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onClearSongCache) {
                    Text(stringResource(R.string.music_ai_clear_song_cache))
                }
                OutlinedButton(onClick = onDeleteOwnedSrt) {
                    Text(stringResource(R.string.music_ai_delete_generated_srt))
                }
            }
        }
    }
}

@Composable
private fun AiSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun EnableAiCard(
    enabled: Boolean,
    onEnabledChanged: (Boolean) -> Unit,
) {
    val container = if (enabled) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (enabled) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = container,
        contentColor = content,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.music_ai_enable),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.music_ai_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = content.copy(alpha = 0.78f),
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChanged,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VadOption(
    selected: Boolean,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = container,
        contentColor = content,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        content.copy(alpha = 0.78f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun WhisperVadStatus(
    modelState: AiModelState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    val status = modelState.whisperVadStatus
    val statusText = when (status) {
        AiModelStatus.NOT_DOWNLOADED -> stringResource(R.string.music_ai_vad_whisper_not_downloaded)
        AiModelStatus.DOWNLOADING -> stringResource(R.string.music_ai_vad_whisper_downloading)
        AiModelStatus.PREPARING -> stringResource(R.string.music_ai_vad_whisper_preparing)
        AiModelStatus.READY -> stringResource(R.string.music_ai_vad_whisper_ready)
        AiModelStatus.ERROR -> modelState.whisperVadError
            ?: stringResource(R.string.music_ai_vad_whisper_error)
        AiModelStatus.DELETING -> ""
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
    ) {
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
                progress = { modelState.whisperVadProgress ?: 0f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }
        when (status) {
            AiModelStatus.NOT_DOWNLOADED,
            AiModelStatus.ERROR,
            -> {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = onDownload) {
                    Text(
                        stringResource(
                            if (status == AiModelStatus.ERROR) {
                                R.string.music_ai_vad_whisper_retry
                            } else {
                                R.string.music_ai_vad_whisper_download
                            },
                        ),
                    )
                }
            }
            AiModelStatus.DOWNLOADING,
            AiModelStatus.PREPARING,
            -> {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onCancel) {
                    Text(stringResource(R.string.cancel))
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun AiModelCard(
    modelState: AiModelState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val status = modelState.status
    val statusText = when (status) {
        AiModelStatus.NOT_DOWNLOADED -> stringResource(R.string.music_ai_model_not_downloaded)
        AiModelStatus.DOWNLOADING -> stringResource(R.string.music_ai_model_downloading)
        AiModelStatus.PREPARING -> stringResource(R.string.music_ai_model_preparing)
        AiModelStatus.READY -> stringResource(R.string.music_ai_model_ready)
        AiModelStatus.ERROR -> modelState.error ?: stringResource(R.string.music_ai_model_error)
        AiModelStatus.DELETING -> stringResource(R.string.music_ai_model_deleting)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.music_ai_model_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.music_ai_model_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Icon(
                    imageVector = when (status) {
                        AiModelStatus.READY -> NextIcons.CheckBox
                        AiModelStatus.ERROR -> NextIcons.Priority
                        else -> NextIcons.Cloud
                    },
                    contentDescription = null,
                    tint = when (status) {
                        AiModelStatus.READY -> MaterialTheme.colorScheme.primary
                        AiModelStatus.ERROR -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (status == AiModelStatus.ERROR) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (status == AiModelStatus.DOWNLOADING) {
                LinearProgressIndicator(
                    progress = { modelState.progress ?: 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }
            when (status) {
                AiModelStatus.NOT_DOWNLOADED,
                AiModelStatus.ERROR,
                -> {
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onDownload,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.music_ai_download_or_retry))
                    }
                }
                AiModelStatus.DOWNLOADING,
                AiModelStatus.PREPARING,
                -> {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                }
                AiModelStatus.READY -> {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Text(stringResource(R.string.music_ai_delete_model))
                    }
                }
                AiModelStatus.DELETING -> Unit
            }
        }
    }
}
