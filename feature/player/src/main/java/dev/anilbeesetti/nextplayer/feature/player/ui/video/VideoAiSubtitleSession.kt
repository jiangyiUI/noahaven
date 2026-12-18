package dev.anilbeesetti.nextplayer.feature.player.ui.video

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.common.extensions.getPath
import dev.anilbeesetti.nextplayer.feature.player.ai.AiActiveLyrics
import dev.anilbeesetti.nextplayer.feature.player.ai.AiGenerationState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricLine
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsDisplayMode
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsGenerator
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelManager
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationCoordinator
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationDisplay
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationKeys
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationModelManager
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationModelState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationUiState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiVadKind
import dev.anilbeesetti.nextplayer.feature.player.state.CuesState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.File

internal data class VideoAiSubtitleSession(
    val mediaId: String,
    val path: String?,
    val positionMs: Long,
    val generationState: AiGenerationState?,
    val activeLyrics: AiActiveLyrics?,
    val translationState: AiTranslationUiState,
    val modelState: AiModelState,
    val translationModelState: AiTranslationModelState,
)

@UnstableApi
@Composable
internal fun rememberVideoAiSubtitleSession(
    player: Player,
    mediaId: String,
    enabled: Boolean,
    translationEnabled: Boolean,
    language: String,
    vad: AiVadKind,
    modelId: String,
    targetLanguage: String,
    translationEngine: String,
    modelRevision: Long,
    modelImported: Boolean,
    displayMode: AiLyricsDisplayMode,
    cuesState: CuesState,
    findMediaPath: suspend (String) -> String?,
): VideoAiSubtitleSession {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val generator: AiLyricsGenerator? = if (inspection) null else koinInject()
    val modelManager: AiModelManager? = if (inspection) null else koinInject()
    val translationCoordinator: AiTranslationCoordinator? = if (inspection) null else koinInject()
    val translationModelManager: AiTranslationModelManager? = if (inspection) null else koinInject()

    val uriString = remember(player, mediaId) {
        player.currentMediaItem?.localConfiguration?.uri?.toString() ?: mediaId
    }
    val uri = remember(uriString) { runCatching { Uri.parse(uriString) }.getOrNull() }
    var resolvedPath by remember(mediaId, uriString) { mutableStateOf<String?>(null) }
    var pathResolutionComplete by remember(mediaId, uriString) { mutableStateOf(false) }
    LaunchedEffect(mediaId, uriString) {
        pathResolutionComplete = false
        resolvedPath = if (uri?.scheme?.let { it in NETWORK_SCHEMES } == true) {
            null
        } else {
            withContext(Dispatchers.IO) {
                uri?.let {
                    runCatching { context.getPath(it) }.getOrNull()
                        ?: context.queryVideoDataColumn(it)
                }
            }?.takeIf(String::isUsablePath)
                ?: mediaId.takeIf(String::isUsablePath)
                ?: uriString.takeIf(String::isUsablePath)
                ?: findMediaPath(mediaId)?.takeIf(String::isUsablePath)
                ?: findMediaPath(uriString)?.takeIf(String::isUsablePath)
        }
        pathResolutionComplete = true
    }

    var positionMs by remember(mediaId) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var durationMs by remember(mediaId) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    LaunchedEffect(player, mediaId) {
        while (isActive) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            val latestDuration = player.duration.coerceAtLeast(0L)
            if (latestDuration > 0L && latestDuration != durationMs) {
                durationMs = latestDuration
            }
            generator?.updatePlaybackPosition(mediaId, positionMs)
            translationCoordinator?.updatePosition(positionMs)
            delay(200L)
        }
    }
    DisposableEffect(player, mediaId) {
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    val newPositionMs = newPosition.positionMs.coerceAtLeast(0L)
                    positionMs = newPositionMs
                    generator?.updatePlaybackPosition(mediaId, newPositionMs, seeked = true)
                    translationCoordinator?.updatePosition(newPositionMs)
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val generationState by produceState<AiGenerationState?>(null, generator) {
        generator?.state?.collect { value = it }
    }
    val activeLyrics by produceState<AiActiveLyrics?>(null, generator) {
        generator?.lyrics?.collect { value = it }
    }
    val translationState by produceState(AiTranslationUiState(), translationCoordinator) {
        translationCoordinator?.state?.collect { value = it }
    }
    val modelState by produceState(AiModelState(), modelManager) {
        modelManager?.state?.collect { value = it }
    }
    val translationModelState by produceState(AiTranslationModelState(), translationModelManager) {
        translationModelManager?.state?.collect { value = it }
    }
    LaunchedEffect(translationModelManager) {
        translationModelManager?.refresh()
    }

    LaunchedEffect(
        enabled,
        mediaId,
        resolvedPath,
        pathResolutionComplete,
        language,
        vad,
        modelId,
        durationMs,
        modelState.model(modelId).status,
        modelState.whisperVad.status,
        modelState.fsmnVad.status,
    ) {
        if (!enabled || !pathResolutionComplete) return@LaunchedEffect
        val path = resolvedPath
        if (path == null) {
            generator?.reportUnavailable(
                mediaId,
                "仅支持可读取真实路径的本地视频；网络流或无法定位的 content Uri 暂不支持 AI 字幕",
            )
            return@LaunchedEffect
        }
        if (durationMs > 0L) {
            generator?.start(
                mediaId = mediaId,
                path = path,
                durationMs = durationMs,
                positionMs = player.currentPosition,
                language = language,
                vad = vad,
                modelId = modelId,
            )
        }
    }
    LaunchedEffect(enabled, mediaId) {
        if (!enabled) {
            generator?.stop(mediaId)
            translationCoordinator?.stop(mediaId)
        }
    }
    DisposableEffect(generator, translationCoordinator, mediaId) {
        onDispose {
            // 离开播放页（后台仅播放声音等）不中断识别；真正停止播放或切视频时由 PlayerService 停止。
            translationCoordinator?.stop(mediaId)
            cuesState.aiCues = null
        }
    }

    LaunchedEffect(
        enabled,
        translationEnabled,
        resolvedPath,
        mediaId,
        language,
        vad,
        targetLanguage,
        translationEngine,
        durationMs,
    ) {
        val path = resolvedPath
        if (!enabled || !translationEnabled || path == null) {
            translationCoordinator?.stop()
            return@LaunchedEffect
        }
        if (durationMs > 0L) {
            translationCoordinator?.configure(
                mediaId = mediaId,
                path = path,
                durationMs = durationMs,
                recognitionLanguage = language,
                vad = vad,
                targetLanguage = targetLanguage,
                engineId = translationEngine,
                enabled = true,
                positionMs = player.currentPosition,
            )
        }
    }
    LaunchedEffect(activeLyrics, enabled, translationEnabled, targetLanguage, translationEngine) {
        if (enabled && translationEnabled) {
            translationCoordinator?.updateLines(
                mediaId,
                activeLyrics?.takeIf { it.mediaId == mediaId }?.lines.orEmpty(),
                player.currentPosition,
            )
        }
    }
    LaunchedEffect(translationModelState.downloaded) {
        translationCoordinator?.onDownloadedModelsChanged(translationModelState.downloaded)
    }
    LaunchedEffect(modelRevision) {
        if (modelRevision > 0L && modelImported &&
            translationEngine == dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_VOXNEXUS
        ) {
            translationCoordinator?.retryFailed()
        }
    }
    val translations = translationState.takeIf {
        it.mediaId == mediaId && it.targetLanguage == targetLanguage &&
            it.engineId == translationEngine
    }?.translations.orEmpty()
    LaunchedEffect(activeLyrics, enabled, mediaId) {
        if (enabled) {
            generator?.updateSrtPresentation(mediaId)
        }
    }

    val currentCueGroup = remember(
        enabled,
        activeLyrics,
        translations,
        translationEnabled,
        displayMode,
        positionMs,
        mediaId,
    ) {
        if (!enabled) {
            null
        } else {
            val lines = activeLyrics?.takeIf {
                it.mediaId == mediaId && it.language == language
            }?.lines.orEmpty()
            val line = findActiveAiSubtitleLine(lines, positionMs)
            val cue = line?.let { current ->
                val translation = translations[AiTranslationKeys.lineKey(current)]
                val effectiveMode = if (translationEnabled) {
                    displayMode
                } else {
                    AiLyricsDisplayMode.ORIGINAL_ONLY
                }
                val display = AiTranslationDisplay.resolve(current.text, translation, effectiveMode)
                val text = if (display.secondary.isNullOrBlank()) {
                    display.primary
                } else {
                    "${display.primary}\n${display.secondary}"
                }
                Cue.Builder().setText(text.trim()).build()
            }
            CueGroup(listOfNotNull(cue), positionMs * 1000L)
        }
    }
    LaunchedEffect(currentCueGroup) {
        cuesState.aiCues = currentCueGroup
    }

    return VideoAiSubtitleSession(
        mediaId = mediaId,
        path = resolvedPath,
        positionMs = positionMs,
        generationState = generationState?.takeIf { it.mediaId == mediaId },
        activeLyrics = activeLyrics?.takeIf { it.mediaId == mediaId },
        translationState = translationState,
        modelState = modelState,
        translationModelState = translationModelState,
    )
}

private fun Context.queryVideoDataColumn(uri: Uri): String? = runCatching {
    contentResolver.query(
        uri,
        arrayOf(MediaStore.Video.Media.DATA),
        null,
        null,
        null,
    )?.use { cursor ->
        val index = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
    }
}.getOrNull()

private fun String.isUsablePath(): Boolean = isNotBlank() && File(this).isAbsolute

private val NETWORK_SCHEMES = setOf(
    "http", "https", "rtsp", "rtmp", "smb", "ftp", "sftp", "webdav",
)
