/*
 * Copyright 2026 HuTune contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Source: https://github.com/hutaomao/HuTune
 * Modified for Noa Haven: Media3/NextPlayer controls, existing top-bar metrics,
 * application MaterialTheme colors, favorites, metadata loading and local lyrics.
 */

package dev.anilbeesetti.nextplayer.feature.player.ui.music

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import dev.anilbeesetti.nextplayer.feature.player.ai.AiGenerationState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsDisplayMode
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsGenerator
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelManager
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationCoordinator
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationModelManager
import dev.anilbeesetti.nextplayer.feature.player.ai.withSupportedTranslationTarget
import dev.anilbeesetti.nextplayer.feature.player.ai.AiVadKind
import dev.anilbeesetti.nextplayer.feature.player.ai.aiModelVersionFor
import dev.anilbeesetti.nextplayer.feature.player.ai.aiParamsVersionFor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberPlaybackSpeedState
import dev.anilbeesetti.nextplayer.core.common.extensions.getPath
import dev.anilbeesetti.nextplayer.core.common.extensions.isTelevision
import dev.anilbeesetti.nextplayer.core.common.extensions.round
import dev.anilbeesetti.nextplayer.core.media.services.AudioArtwork
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.MediaInfo
import dev.anilbeesetti.nextplayer.core.model.mediaAiSubtitleConfig
import dev.anilbeesetti.nextplayer.core.model.withDefaultRecordDebugValues
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.extensions.copy
import dev.anilbeesetti.nextplayer.core.ui.theme.LocalDarkTheme
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderRecoveryState
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderServiceState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberErrorState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVisiblePlaybackProgress
import dev.anilbeesetti.nextplayer.feature.player.ui.OverlayView
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerErrorDialogs
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
@Composable
internal fun MusicPlayerScreen(
    player: Player,
    applicationPreferences: ApplicationPreferences,
    onToggleFavorite: (String) -> Unit,
    onBackClick: () -> Unit,
    findMediaPath: suspend (String) -> String?,
    getMediaInfo: suspend (String) -> MediaInfo?,
    subtitleTextEncoding: String = "",
    seekIncrementMs: Long = 10_000L,
    onLyricsTextSizeChanged: (Int) -> Unit = {},
    onUpdateApplicationPreferences: ((ApplicationPreferences) -> ApplicationPreferences) -> Unit = { _ -> },
    onLyricsDelayChanged: (String, Long) -> Unit = { _, _ -> },
    onAiLyricsEnabledChanged: (String, Boolean) -> Unit = { _, _ -> },
    onAiLyricsLanguageChanged: (String, String) -> Unit = { _, _ -> },
    onAiLyricsVadChanged: (String, String) -> Unit = { _, _ -> },
    onAiLyricsModelChanged: (String, String) -> Unit = { _, _ -> },
    onAiTranslationEnabledChanged: (String, Boolean) -> Unit = { _, _ -> },
    onAiTranslationTargetChanged: (String, String) -> Unit = { _, _ -> },
    onAiTranslationEngineChanged: (String, String) -> Unit = { _, _ -> },
    onAiLyricsDisplayModeChanged: (String, String) -> Unit = { _, _ -> },
    onSelectSubtitle: () -> Unit = {},
    showMinimizeButton: Boolean = true,
    decoderRecoveryState: DecoderRecoveryState = DecoderServiceState().recoveryState,
    onTryDecoderFallback: () -> Unit = {},
    onExit: () -> Unit = {},
    suppressErrorMessage: Boolean = false,
) {
    val context = LocalContext.current
    val isInspection = androidx.compose.ui.platform.LocalInspectionMode.current
    val aiGenerator: AiLyricsGenerator? = if (isInspection) null else koinInject()
    val aiModelManager: AiModelManager? = if (isInspection) null else koinInject()
    val aiTranslationCoordinator: AiTranslationCoordinator? =
        if (isInspection) null else koinInject()
    val aiTranslationModelManager: AiTranslationModelManager? =
        if (isInspection) null else koinInject()
    val voxNexusModelManager: dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusModelManager? =
        if (isInspection) null else koinInject()
    val aiGenerationState by produceState<AiGenerationState?>(null, aiGenerator) {
        aiGenerator?.state?.collect { value = it }
    }
    val aiActiveLyrics by produceState<dev.anilbeesetti.nextplayer.feature.player.ai.AiActiveLyrics?>(
        initialValue = null,
        key1 = aiGenerator,
    ) {
        aiGenerator?.lyrics?.collect { value = it }
    }
    val aiModelState by produceState(
        initialValue = dev.anilbeesetti.nextplayer.feature.player.ai.AiModelState(),
        key1 = aiModelManager,
    ) {
        aiModelManager?.state?.collect { value = it }
    }
    val aiTranslationState by produceState(
        initialValue = dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationUiState(),
        key1 = aiTranslationCoordinator,
    ) {
        aiTranslationCoordinator?.state?.collect { value = it }
    }
    val aiTranslationModelState by produceState(
        initialValue = dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationModelState(),
        key1 = aiTranslationModelManager,
    ) {
        aiTranslationModelManager?.state?.collect { value = it }
    }
    val voxNexusModelState by produceState(
        initialValue = dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusModelState(),
        key1 = voxNexusModelManager,
    ) {
        voxNexusModelManager?.state?.collect { value = it }
    }
    LaunchedEffect(voxNexusModelManager) { voxNexusModelManager?.refresh() }
    val aiScope = rememberCoroutineScope()
    val isTv = remember(context) { context.isTelevision }
    val rootFocusRequester = remember { FocusRequester() }
    val darkTheme = LocalDarkTheme.current
    val activity = context.findActivity()
    DisposableEffect(activity) {
        val controller = activity?.let {
            WindowCompat.getInsetsController(it.window, it.window.decorView)
        }
        val previousStatusBars = controller?.isAppearanceLightStatusBars
        val previousNavigationBars = controller?.isAppearanceLightNavigationBars
        onDispose {
            if (controller != null) {
                previousStatusBars?.let { controller.isAppearanceLightStatusBars = it }
                previousNavigationBars?.let { controller.isAppearanceLightNavigationBars = it }
            }
        }
    }
    LaunchedEffect(darkTheme) {
        if (activity != null) {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    var currentItem by remember(player) { mutableStateOf(player.currentMediaItem) }
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var playbackModeVersion by remember(player) { mutableStateOf(0) }
    var tracksVersion by remember(player) { mutableStateOf(0) }
    val disabledLyricsSongs = remember(player) { mutableSetOf<String>() }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_MEDIA_METADATA_CHANGED,
                        Player.EVENT_TIMELINE_CHANGED,
                    )
                ) {
                    currentItem = player.currentMediaItem
                }
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                    isPlaying = player.isPlaying
                }
                if (events.containsAny(
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) {
                    playbackModeVersion++
                }
                if (events.containsAny(
                        Player.EVENT_TRACKS_CHANGED,
                        Player.EVENT_TRACK_SELECTION_PARAMETERS_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_TIMELINE_CHANGED,
                    )
                ) {
                    tracksVersion++
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val rawMediaId = currentItem?.mediaId.orEmpty()
    val uriString = currentItem?.localConfiguration?.uri?.toString()
        ?: rawMediaId
    val mediaId = rawMediaId.takeIf { it.isNotBlank() } ?: uriString
    val artworkPath = remember(uriString, mediaId) {
        uriString.takeIf { it.contains("://") || it.startsWith("content:") || it.startsWith("file:") }
            ?: mediaId
    }
    val uri = remember(uriString) { runCatching { Uri.parse(uriString) }.getOrNull() }

    var resolvedPath by remember(mediaId, uriString) { mutableStateOf<String?>(null) }
    // 区分“路径还在解析中”和“解析完成但不可用”，避免重进播放页首帧误报不支持并中止后台识别。
    var pathResolved by remember(mediaId, uriString) { mutableStateOf(false) }
    LaunchedEffect(mediaId, uriString) {
        pathResolved = false
        resolvedPath = if (uri?.scheme?.let { it in NETWORK_SCHEMES } == true) {
            null
        } else {
            withContext(Dispatchers.IO) {
                uri?.let {
                    runCatching { context.getPath(it) }.getOrNull()
                        ?: context.queryAudioDataColumn(it)
                }
            }?.takeIf(String::isUsablePath)
                ?: mediaId.takeIf(String::isUsablePath)
                ?: uriString.takeIf(String::isUsablePath)
                ?: findMediaPath(mediaId)?.takeIf(String::isUsablePath)
                ?: findMediaPath(uriString)?.takeIf(String::isUsablePath)
        }
        pathResolved = true
    }

    val fallbackTitle = remember(uriString, resolvedPath, currentItem) {
        currentItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: resolvedPath?.let { File(it).nameWithoutExtension }
            ?: uri?.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }
            ?: uriString.substringAfterLast('/').substringBeforeLast('?')
                .substringBeforeLast('.')
                .ifBlank { "—" }
    }
    val initialArtist = currentItem?.mediaMetadata?.artist?.toString()
        ?.takeIf { it.isNotBlank() && it != "<unknown>" }
        ?: currentItem?.mediaMetadata?.albumArtist?.toString()
            ?.takeIf { it.isNotBlank() && it != "<unknown>" }

    var tags by remember(mediaId) { mutableStateOf<MusicTags?>(null) }
    LaunchedEffect(mediaId, uriString, resolvedPath) {
        tags = withContext(Dispatchers.IO) {
            readMusicTags(context = context, uri = uri, path = resolvedPath)
        }
    }
    val title = tags?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
    val artist = initialArtist ?: tags?.artist.orEmpty()
    val album = currentItem?.mediaMetadata?.albumTitle?.toString()?.takeIf { it.isNotBlank() }
        ?: tags?.album

    val progressState = rememberVisiblePlaybackProgress(player = player, visible = true)
    val errorState = rememberErrorState(player = player)
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    var seeking by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var showRecordDebugSheet by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf<OverlayView?>(null) }
    var showAiLyricsSheet by remember { mutableStateOf(false) }
    var lyricsDisabledVersion by remember { mutableStateOf(0) }
    val lyricsDisabled = remember(mediaId, tracksVersion, lyricsDisabledVersion) {
        mediaId in disabledLyricsSongs ||
            player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    }
    var externalLyrics by remember(mediaId) { mutableStateOf<LoadedLyrics?>(null) }

    LaunchedEffect(mediaId) {
        overlay = null
    }
    LaunchedEffect(overlay, showInfo, showAiLyricsSheet) {
        if (overlay == null && !showInfo && !showAiLyricsSheet) {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(mediaId, resolvedPath) {
        externalLyrics = null
        val path = resolvedPath ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                MusicLyricsFiles.findForSong(path)?.let { file ->
                    val charset = subtitleTextEncoding.takeIf { it.isNotBlank() }
                        ?.let { encoding -> runCatching { java.nio.charset.Charset.forName(encoding) }.getOrNull() }
                        ?: Charsets.UTF_8
                    LoadedLyrics(
                        text = file.readText(charset),
                        format = MusicLyricsFiles.formatFor(file),
                    )
                }
            }.getOrNull()
        }
        externalLyrics = loaded
    }

    val lyricsText = externalLyrics?.text.orEmpty()
    val lyricsFormat = externalLyrics?.format
    val fileLyricLines by produceState<List<MusicLyricLine>>(
        initialValue = emptyList(),
        lyricsText,
        lyricsFormat,
    ) {
        value = emptyList()
        value = withContext(Dispatchers.Default) {
            MusicLyricsParser.parse(text = lyricsText, format = lyricsFormat)
        }
    }
    val selectedSubtitle = remember(player, tracksVersion, mediaId) {
        player.currentTracks.groups.firstNotNullOfOrNull { group ->
            if (group.type != androidx.media3.common.C.TRACK_TYPE_TEXT) {
                return@firstNotNullOfOrNull null
            }
            (0 until group.length).firstOrNull(group::isTrackSelected)
                ?.let(group::getTrackFormat)
        }
    }
    val subtitleConfigurations = currentItem?.localConfiguration?.subtitleConfigurations.orEmpty()
    val selectedSubtitleUri = remember(selectedSubtitle, subtitleConfigurations, mediaId) {
        if (selectedSubtitle == null) return@remember null
        val originalUri = selectedSubtitle.id
            ?.takeIf { it.startsWith("content:") || it.startsWith("file:") }
            ?.let(Uri::parse)
        val configuredUri = subtitleConfigurations.firstOrNull { configuration ->
            selectedSubtitle.id == configuration.id ||
                selectedSubtitle.id == configuration.uri.toString() ||
                selectedSubtitle.label == configuration.label
        }?.uri
        originalUri ?: configuredUri
    }
    var selectedSubtitleLines by remember(mediaId, selectedSubtitleUri) {
        mutableStateOf<List<MusicLyricLine>>(emptyList())
    }
    LaunchedEffect(selectedSubtitleUri, subtitleTextEncoding) {
        if (selectedSubtitleUri == null) {
            selectedSubtitleLines = emptyList()
            return@LaunchedEffect
        }
        selectedSubtitleLines = withContext(Dispatchers.IO) {
            runCatching {
                val charset = subtitleTextEncoding.takeIf { it.isNotBlank() }
                    ?.let { encoding -> runCatching { java.nio.charset.Charset.forName(encoding) }.getOrNull() }
                    ?: Charsets.UTF_8
                val text = context.contentResolver.openInputStream(selectedSubtitleUri)?.use { input ->
                    input.readBytes().toString(charset)
                } ?: return@runCatching emptyList()
                val format = when (selectedSubtitle?.sampleMimeType) {
                    MimeTypes.APPLICATION_SUBRIP -> "srt"
                    MimeTypes.TEXT_VTT -> "vtt"
                    MimeTypes.TEXT_SSA -> "ass"
                    MimeTypes.APPLICATION_TTML -> "ttml"
                    else -> selectedSubtitleUri.lastPathSegment
                        ?.substringAfterLast('.', missingDelimiterValue = "lrc")
                }
                MusicLyricsParser.parse(text, format)
            }.getOrDefault(emptyList())
        }
    }
    val originalLyricLines = when {
        lyricsDisabled || selectedSubtitle != null && selectedSubtitleUri == null -> emptyList()
        selectedSubtitleUri != null -> selectedSubtitleLines
        else -> fileLyricLines
    }
    val aiConfig = applicationPreferences.mediaAiSubtitleConfig(
        dev.anilbeesetti.nextplayer.core.model.MEDIA_AI_KIND_MUSIC,
        mediaId,
    ).withSupportedTranslationTarget()
    val aiEnabled = aiConfig.enabled
    val aiLanguage = aiConfig.language
    val aiVad = AiVadKind.fromId(aiConfig.vad)
    val aiModelId = dev.anilbeesetti.nextplayer.feature.player.ai.AiModelCatalog
        .resolve(aiConfig.model).id
    val selectedModelState = aiModelState.model(aiModelId)
    val aiTranslationEnabled = aiConfig.translationEnabled
    val aiTranslationTarget = aiConfig.targetLanguage
    val aiTranslationEngine = aiConfig.translationEngine
    val aiLyricsDisplayMode = AiLyricsDisplayMode.fromId(aiConfig.displayMode)
    val effectiveAiDisplayMode = if (aiTranslationEnabled) {
        aiLyricsDisplayMode
    } else {
        AiLyricsDisplayMode.ORIGINAL_ONLY
    }
    val currentAiLyrics = aiActiveLyrics?.takeIf {
        it.mediaId == mediaId &&
            it.language == aiLanguage &&
            it.audioKey == aiGenerationState?.audioKey &&
            it.snapshot.paramsVersion == aiParamsVersionFor(aiVad) &&
            it.snapshot.modelVersion == aiModelVersionFor(aiModelId)
    }
    val currentTranslations = aiTranslationState.takeIf {
        it.mediaId == mediaId && it.targetLanguage == aiTranslationTarget &&
            it.engineId == aiTranslationEngine
    }?.translations.orEmpty()
    val aiLyricLines = remember(currentAiLyrics, currentTranslations, effectiveAiDisplayMode) {
        currentAiLyrics?.let {
            AiLyricTiming.toMusicLines(
                lines = it.lines,
                translations = currentTranslations,
                displayMode = effectiveAiDisplayMode,
            )
        }.orEmpty()
    }
    val lyricLines = when {
        lyricsDisabled -> emptyList()
        aiEnabled && aiLyricLines.isNotEmpty() -> aiLyricLines
        else -> originalLyricLines
    }
    val currentAiGeneration = aiGenerationState?.takeIf { it.mediaId == mediaId }
    val lyricsSongKey = mediaId
    val lyricsDelayMs = applicationPreferences.musicLyricsDelayMs[lyricsSongKey] ?: 0L

    LaunchedEffect(
        aiEnabled,
        aiLanguage,
        aiVad,
        aiModelId,
        mediaId,
        resolvedPath,
        pathResolved,
        progressState.durationMs,
        selectedModelState.status,
        aiModelState.whisperVad.status,
        aiModelState.fsmnVad.status,
    ) {
        if (!aiEnabled) return@LaunchedEffect
        if (!pathResolved) return@LaunchedEffect
        if (resolvedPath == null) {
            aiGenerator?.reportUnavailable(
                mediaId,
                "仅支持可读取真实路径的本地音频；网络流或无法定位的 content Uri 暂不支持",
            )
            return@LaunchedEffect
        }
        val duration = progressState.durationMs.takeIf { it > 0L } ?: player.duration
        if (duration > 0L) {
            aiGenerator?.start(
                mediaId = mediaId,
                path = resolvedPath!!,
                durationMs = duration,
                positionMs = player.currentPosition,
                language = aiLanguage,
                vad = aiVad,
                modelId = aiModelId,
            )
        }
    }
    LaunchedEffect(mediaId, aiEnabled) {
        if (!aiEnabled && mediaId.isNotBlank()) aiGenerator?.stop(mediaId)
    }
    LaunchedEffect(
        mediaId,
        resolvedPath,
        aiEnabled,
        aiTranslationEnabled,
        aiLanguage,
        aiVad,
        aiTranslationTarget,
        aiTranslationEngine,
        progressState.durationMs,
    ) {
        val path = resolvedPath
        if (!aiEnabled || !aiTranslationEnabled || path == null) {
            aiTranslationCoordinator?.stop()
            return@LaunchedEffect
        }
        aiTranslationCoordinator?.configure(
            mediaId = mediaId,
            path = path,
            durationMs = progressState.durationMs.takeIf { it > 0L } ?: player.duration,
            recognitionLanguage = aiLanguage,
            vad = aiVad,
            targetLanguage = aiTranslationTarget,
            engineId = aiTranslationEngine,
            enabled = true,
            positionMs = player.currentPosition,
        )
    }
    LaunchedEffect(voxNexusModelState.revision) {
        if (voxNexusModelState.revision > 0L && voxNexusModelState.imported &&
            aiTranslationEngine == dev.anilbeesetti.nextplayer.core.model.TRANSLATION_ENGINE_VOXNEXUS
        ) {
            aiTranslationCoordinator?.retryFailed()
        }
    }
    LaunchedEffect(currentAiLyrics, aiTranslationEnabled, aiTranslationTarget, aiTranslationEngine) {
        if (aiEnabled && aiTranslationEnabled) {
            aiTranslationCoordinator?.updateLines(
                mediaId,
                currentAiLyrics?.lines.orEmpty(),
                player.currentPosition,
            )
        }
    }
    LaunchedEffect(progressState.currentPositionMs, aiTranslationEnabled) {
        if (aiTranslationEnabled) {
            aiTranslationCoordinator?.updatePosition(progressState.currentPositionMs)
        }
    }
    LaunchedEffect(aiTranslationTarget, aiTranslationModelState.downloaded) {
        aiTranslationCoordinator?.onDownloadedModelsChanged(
            aiTranslationModelState.downloaded,
        )
    }
    LaunchedEffect(mediaId, currentAiLyrics) {
        if (aiEnabled) {
            aiGenerator?.updateSrtPresentation(mediaId)
        }
    }
    DisposableEffect(Unit) {
        onDispose { aiTranslationCoordinator?.stop() }
    }
    LaunchedEffect(progressState.currentPositionMs, mediaId, aiEnabled) {
        if (aiEnabled) {
            aiGenerator?.updatePlaybackPosition(mediaId, progressState.currentPositionMs)
        }
    }
    DisposableEffect(mediaId) {
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    aiGenerator?.updatePlaybackPosition(
                        mediaId = newPosition.mediaItem?.mediaId ?: mediaId,
                        positionMs = newPosition.positionMs,
                        seeked = true,
                    )
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    fun closeOverlay() {
        overlay = null
    }

    BackHandler(enabled = !showInfo) {
        when {
            overlay != null -> closeOverlay()
            showAiLyricsSheet -> showAiLyricsSheet = false
            showRecordDebugSheet -> showRecordDebugSheet = false
            else -> onBackClick()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (isTv || overlay != null || showInfo ||
                    keyEvent.type != KeyEventType.KeyDown
                ) {
                    return@onPreviewKeyEvent false
                }
                val deltaMs = when (keyEvent.key) {
                    Key.DirectionLeft -> -seekIncrementMs
                    Key.DirectionRight -> seekIncrementMs
                    else -> return@onPreviewKeyEvent false
                }
                val duration = player.duration.takeIf { it > 0 }
                val target = (player.currentPosition + deltaMs).coerceAtLeast(0L)
                player.seekTo(duration?.let { target.coerceAtMost(it) } ?: target)
                true
            },
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = !seeking,
        ) { page ->
            when (page) {
                0 -> MusicNowPlayingPage(
                    title = title,
                    artist = artist,
                    artworkPath = artworkPath,
                    isFavorite = resolvedPath != null &&
                        resolvedPath in applicationPreferences.musicFavorites,
                    favoriteEnabled = resolvedPath != null,
                    onToggleFavorite = {
                        resolvedPath?.let(onToggleFavorite)
                    },
                    onBackClick = onBackClick,
                    showMinimizeButton = showMinimizeButton,
                    onSpeedClick = { overlay = OverlayView.PLAYBACK_SPEED },
                    onPlaylistClick = { overlay = OverlayView.PLAYLIST },
                    onInfoClick = { showInfo = true },
                    player = player,
                    isPlaying = isPlaying,
                    playbackModeVersion = playbackModeVersion,
                    queueVersion = tracksVersion,
                    positionMs = progressState.currentPositionMs,
                    durationMs = progressState.durationMs.takeIf { it > 0 } ?: 0L,
                    onSeekFraction = { fraction ->
                        val duration = progressState.durationMs
                        if (duration > 0) {
                            player.seekTo((fraction * duration).toLong().coerceIn(0L, duration))
                        }
                    },
                    onSeekingChanged = { seeking = it },
                    recordGlowOpacityLight =
                        applicationPreferences.debugRecordGlowLightOpacity / 100f,
                    recordGlowOpacityDark =
                        applicationPreferences.debugRecordGlowDarkOpacity / 100f,
                    recordGlowOpacityHighContrastDark =
                        applicationPreferences.debugRecordGlowHighContrastDarkOpacity / 100f,
                    recordShadowOpacityLight =
                        applicationPreferences.debugRecordShadowLightOpacity / 100f,
                    recordShadowOpacityDark =
                        applicationPreferences.debugRecordShadowDarkOpacity / 100f,
                    recordShadowOpacityHighContrastDark =
                        applicationPreferences.debugRecordShadowHighContrastDarkOpacity / 100f,
                    recordShadowBlurDpLight =
                        applicationPreferences.debugRecordShadowBlurLightDp.toFloat(),
                    recordShadowBlurDpDark =
                        applicationPreferences.debugRecordShadowBlurDarkDp.toFloat(),
                    recordShadowBlurDpHighContrastDark =
                        applicationPreferences.debugRecordShadowBlurHighContrastDarkDp.toFloat(),
                    onRecordTripleTap = {
                        if (applicationPreferences.showLegacyShelfImport) {
                            showRecordDebugSheet = true
                        }
                    },
                )

                1 -> MusicLyricsPage(
                    title = title,
                    artist = artist,
                    artworkPath = artworkPath,
                    coverSize = 96.dp,
                    lines = lyricLines,
                    positionMs = progressState.currentPositionMs - lyricsDelayMs,
                    textSizeSp = applicationPreferences.musicLyricsTextSizeSp,
                    onBackClick = onBackClick,
                    backDescription = stringResource(
                        if (showMinimizeButton) R.string.music_minimize else R.string.music_back,
                    ),
                    showMinimizeButton = showMinimizeButton,
                    onSpeedClick = { overlay = OverlayView.PLAYBACK_SPEED },
                    onPlaylistClick = { overlay = OverlayView.PLAYLIST },
                    onSubtitleClick = { overlay = OverlayView.SUBTITLE_SELECTOR },
                    onAiLyricsClick = { showAiLyricsSheet = true },
                    onSeekTo = player::seekTo,
                    isPlaying = isPlaying,
                    onPlayPauseClick = {
                        if (player.isPlaying) player.pause() else player.play()
                    },
                    player = player,
                    aiState = currentAiGeneration,
                    aiTranslationStatus = aiTranslationState.takeIf {
                        it.mediaId == mediaId && it.targetLanguage == aiTranslationTarget
                    },
                    onRetryTranslation = { aiTranslationCoordinator?.retryFailed() },
                    onDownloadTranslationLanguage = { language ->
                        aiTranslationModelManager?.download(language)
                    },
                    aiIntervals = currentAiLyrics?.snapshot?.intervals.orEmpty()
                        .map { it.startMs to it.endMs },
                    onRetryAi = {
                        val path = resolvedPath ?: return@MusicLyricsPage
                        aiGenerator?.retry(
                            mediaId = mediaId,
                            path = path,
                            durationMs = progressState.durationMs,
                            positionMs = player.currentPosition,
                            language = aiLanguage,
                            vad = aiVad,
                            modelId = aiModelId,
                        )
                    },
                )
            }
        }
    }

    when (overlay) {
        OverlayView.PLAYBACK_SPEED -> MusicPlaybackSpeedSheet(
            player = player,
            onDismiss = ::closeOverlay,
        )

        OverlayView.PLAYLIST -> MusicPlaylistSheet(
            player = player,
            onDismiss = ::closeOverlay,
        )

        OverlayView.SUBTITLE_SELECTOR -> MusicLyricsSelectorView(
            show = true,
            player = player,
            textSizeSp = applicationPreferences.musicLyricsTextSizeSp,
            delayMs = lyricsDelayMs,
            onTextSizeChanged = onLyricsTextSizeChanged,
            onDelayChanged = { delay -> onLyricsDelayChanged(lyricsSongKey, delay) },
            onSelectLyricsClick = onSelectSubtitle,
            onEnableLyrics = {
                disabledLyricsSongs.remove(mediaId)
                lyricsDisabledVersion++
            },
            onDisableLyrics = {
                disabledLyricsSongs.add(mediaId)
                lyricsDisabledVersion++
            },
            onDismiss = ::closeOverlay,
        )

        else -> Unit
    }

    if (showAiLyricsSheet) {
        AiLyricsSheet(
            enabled = aiEnabled,
            language = aiLanguage,
            vad = aiVad.id,
            modelId = aiModelId,
            modelState = aiModelState,
            translationEnabled = aiTranslationEnabled,
            recognitionLanguage = aiLanguage,
            translationTarget = aiTranslationTarget,
            translationEngine = aiTranslationEngine,
            displayMode = aiLyricsDisplayMode,
            translationModelState = aiTranslationModelState,
            voxNexusModelState = voxNexusModelState,
            missingTranslationModels = aiTranslationState.takeIf {
                it.mediaId == mediaId && it.targetLanguage == aiTranslationTarget &&
                    it.engineId == aiTranslationEngine
            }?.missingModels.orEmpty(),
            onTranslationEnabledChanged = { onAiTranslationEnabledChanged(mediaId, it) },
            onTranslationTargetChanged = { onAiTranslationTargetChanged(mediaId, it) },
            onTranslationEngineChanged = { onAiTranslationEngineChanged(mediaId, it) },
            onImportVoxNexusModel = { uri -> voxNexusModelManager?.importModel(uri) },
            onDownloadVoxNexusModel = { sourceId -> voxNexusModelManager?.downloadModel(sourceId) },
            onCancelVoxNexusDownload = { voxNexusModelManager?.cancelOperation() },
            onDeleteVoxNexusModel = { voxNexusModelManager?.deleteModel() },
            onDisplayModeChanged = { onAiLyricsDisplayModeChanged(mediaId, it) },
            onRefreshTranslationModels = { aiTranslationModelManager?.refresh() },
            onDownloadTranslationModel = { language ->
                aiTranslationModelManager?.download(language)
            },
            onDeleteTranslationModel = { language ->
                aiTranslationModelManager?.delete(language)
            },
            onRetryTranslation = { aiTranslationCoordinator?.retryFailed() },
            onEnabledChanged = { onAiLyricsEnabledChanged(mediaId, it) },
            onLanguageChanged = { onAiLyricsLanguageChanged(mediaId, it) },
            onVadChanged = { onAiLyricsVadChanged(mediaId, it) },
            onModelChanged = { onAiLyricsModelChanged(mediaId, it) },
            onDownloadModel = { aiModelManager?.startDownload(it) },
            onCancelModelDownload = { aiModelManager?.cancelDownload(it) },
            onDownloadWhisperVad = { aiModelManager?.startWhisperVadDownload() },
            onCancelWhisperVadDownload = { aiModelManager?.cancelWhisperVadDownload() },
            onDownloadFsmnVad = { aiModelManager?.startFsmnVadDownload() },
            onCancelFsmnVadDownload = { aiModelManager?.cancelFsmnVadDownload() },
            onDeleteModel = { deletedModelId ->
                aiGenerator?.stop()
                aiTranslationCoordinator?.stop()
                aiScope.launch { aiModelManager?.deleteModel(deletedModelId) }
            },
            onClearSongCache = {
                aiScope.launch {
                    val path = resolvedPath
                    aiTranslationCoordinator?.stopAndWait(mediaId)
                    val cleared = aiGenerator?.clearCurrentCache(mediaId, aiLanguage) == true
                    if (cleared && aiEnabled && path != null) {
                        aiTranslationCoordinator?.configure(
                            mediaId = mediaId,
                            path = path,
                            durationMs = progressState.durationMs,
                            recognitionLanguage = aiLanguage,
                            vad = aiVad,
                            targetLanguage = aiTranslationTarget,
                            engineId = aiTranslationEngine,
                            enabled = aiTranslationEnabled,
                            positionMs = player.currentPosition,
                        )
                        aiGenerator?.retry(
                            mediaId = mediaId,
                            path = path,
                            durationMs = progressState.durationMs,
                            positionMs = player.currentPosition,
                            language = aiLanguage,
                            vad = aiVad,
                            modelId = aiModelId,
                        )
                    }
                }
            },
            onDeleteOwnedSrt = {
                aiScope.launch { aiGenerator?.deleteOwnedSrt(mediaId) }
            },
            onDismiss = { showAiLyricsSheet = false },
        )
    }

    if (currentAiGeneration?.requiresOverwriteConfirmation == true) {
        AlertDialog(
            onDismissRequest = { aiGenerator?.confirmOverwrite(mediaId, confirmed = false) },
            title = { Text(stringResource(R.string.music_ai_overwrite_title)) },
            text = { Text(stringResource(R.string.music_ai_overwrite_message)) },
            confirmButton = {
                TextButton(onClick = { aiGenerator?.confirmOverwrite(mediaId, confirmed = true) }) {
                    Text(stringResource(R.string.music_ai_overwrite_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { aiGenerator?.confirmOverwrite(mediaId, confirmed = false) }) {
                    Text(stringResource(R.string.music_ai_overwrite_cancel))
                }
            },
        )
    }

    if (showRecordDebugSheet) {
        RecordDebugSheet(
            preferences = applicationPreferences,
            onValueChange = { field, value ->
                onUpdateApplicationPreferences { preferences ->
                    when (field) {
                        RecordDebugField.GLOW_LIGHT ->
                            preferences.copy(debugRecordGlowLightOpacity = value)
                        RecordDebugField.GLOW_DARK ->
                            preferences.copy(debugRecordGlowDarkOpacity = value)
                        RecordDebugField.GLOW_HIGH_CONTRAST_DARK ->
                            preferences.copy(debugRecordGlowHighContrastDarkOpacity = value)
                        RecordDebugField.SHADOW_LIGHT ->
                            preferences.copy(debugRecordShadowLightOpacity = value)
                        RecordDebugField.SHADOW_DARK ->
                            preferences.copy(debugRecordShadowDarkOpacity = value)
                        RecordDebugField.SHADOW_HIGH_CONTRAST_DARK ->
                            preferences.copy(debugRecordShadowHighContrastDarkOpacity = value)
                        RecordDebugField.SHADOW_BLUR_LIGHT ->
                            preferences.copy(debugRecordShadowBlurLightDp = value)
                        RecordDebugField.SHADOW_BLUR_DARK ->
                            preferences.copy(debugRecordShadowBlurDarkDp = value)
                        RecordDebugField.SHADOW_BLUR_HIGH_CONTRAST_DARK ->
                            preferences.copy(debugRecordShadowBlurHighContrastDarkDp = value)
                    }
                }
            },
            onReset = {
                onUpdateApplicationPreferences { preferences ->
                    preferences.withDefaultRecordDebugValues()
                }
            },
            onDismiss = { showRecordDebugSheet = false },
        )
    }

    if (showInfo) {
        SongInfoSheet(
            mediaId = mediaId,
            title = title,
            artist = artist,
            album = album,
            durationMs = progressState.durationMs.takeIf { it > 0 },
            path = resolvedPath,
            bitrate = tags?.bitrate,
            loadMediaInfo = {
                withContext(Dispatchers.IO) {
                    runCatching {
                        getMediaInfo(mediaId)
                            ?: uriString.takeIf { it != mediaId }?.let { alternateUri ->
                                getMediaInfo(alternateUri)
                            }
                    }.getOrNull()
                }
            },
            onDismiss = { showInfo = false },
        )
    }

    if (!suppressErrorMessage) {
        PlayerErrorDialogs(
            decoderRecoveryState = decoderRecoveryState,
            playbackError = errorState.playbackError,
            hasNextMediaItem = player.hasNextMediaItem(),
            onTryDecoderFallback = {
                errorState.dismiss()
                onTryDecoderFallback()
            },
            onPlayNextVideo = {
                errorState.dismiss()
                player.seekToNext()
                player.play()
            },
            onExit = {
                errorState.dismiss()
                onExit()
            },
        )
    }

}

@Composable
private fun MusicNowPlayingPage(
    title: String,
    artist: String,
    artworkPath: String,
    isFavorite: Boolean,
    favoriteEnabled: Boolean,
    onToggleFavorite: () -> Unit,
    onBackClick: () -> Unit,
    showMinimizeButton: Boolean,
    onSpeedClick: () -> Unit,
    onPlaylistClick: () -> Unit,
    onInfoClick: () -> Unit,
    player: Player,
    isPlaying: Boolean,
    playbackModeVersion: Int,
    queueVersion: Int,
    positionMs: Long,
    durationMs: Long,
    onSeekFraction: (Float) -> Unit,
    onSeekingChanged: (Boolean) -> Unit,
    recordGlowOpacityLight: Float = 0.70f,
    recordGlowOpacityDark: Float = 0.50f,
    recordGlowOpacityHighContrastDark: Float = 0.60f,
    recordShadowOpacityLight: Float = 0.40f,
    recordShadowOpacityDark: Float = 0.50f,
    recordShadowOpacityHighContrastDark: Float = 0.70f,
    recordShadowBlurDpLight: Float = 40f,
    recordShadowBlurDpDark: Float = 40f,
    recordShadowBlurDpHighContrastDark: Float = 40f,
    onRecordTripleTap: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MusicTopBar(
            onBackClick = onBackClick,
            showMinimizeButton = showMinimizeButton,
            backDescription = stringResource(
                if (showMinimizeButton) R.string.music_minimize else R.string.music_back,
            ),
            actions = {
                MusicTopBarButton(
                    onClick = onPlaylistClick,
                    description = stringResource(R.string.playlists),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_playlist),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }

                MusicTopBarSpeedButton(
                    player = player,
                    onClick = onSpeedClick,
                )

                MusicTopBarButton(
                    onClick = onInfoClick,
                    description = stringResource(R.string.music_details),
                ) {
                    Icon(
                        imageVector = NextIcons.Info,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            MusicRecordArtwork(
                artworkPath = artworkPath,
                title = title,
                isPlaying = isPlaying,
                glowOpacityLight = recordGlowOpacityLight,
                glowOpacityDark = recordGlowOpacityDark,
                glowOpacityHighContrastDark = recordGlowOpacityHighContrastDark,
                shadowOpacityLight = recordShadowOpacityLight,
                shadowOpacityDark = recordShadowOpacityDark,
                shadowOpacityHighContrastDark = recordShadowOpacityHighContrastDark,
                shadowBlurDpLight = recordShadowBlurDpLight,
                shadowBlurDpDark = recordShadowBlurDpDark,
                shadowBlurDpHighContrastDark = recordShadowBlurDpHighContrastDark,
                onRecordTripleTap = onRecordTripleTap,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(
                        iterations = Int.MAX_VALUE,
                        repeatDelayMillis = 1200,
                    ),
            )
            Text(
                text = artist.ifBlank { stringResource(R.string.music_unknown_artist) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(8.dp))
        WavySeekBar(
            progress = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
            onSeek = onSeekFraction,
            onSeekingChanged = onSeekingChanged,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            isPlaying = isPlaying,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatMusicTime(positionMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = formatMusicTime(durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            MusicFavoriteButton(
                isFavorite = isFavorite,
                enabled = favoriteEnabled,
                onClick = onToggleFavorite,
            )
            MusicPreviousButton(player = player, queueVersion = queueVersion)
            FilledIconButton(
                onClick = {
                    if (player.isPlaying) player.pause() else player.play()
                },
                modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Icon(
                    imageVector = if (isPlaying) NextIcons.Pause else NextIcons.Play,
                    contentDescription = stringResource(R.string.play_pause),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                )
            }
            MusicNextButton(player = player, queueVersion = queueVersion)
            MusicPlaybackModeButton(
                player = player,
                stateVersion = playbackModeVersion,
            )
        }
        Spacer(Modifier.height(52.dp))
    }
}

@Composable
internal fun MusicTopBar(
    onBackClick: () -> Unit,
    backDescription: String,
    showMinimizeButton: Boolean = false,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val systemBarsPadding = WindowInsets.systemBars.union(
        WindowInsets.displayCutout,
    ).asPaddingValues()
    val extraTopPadding = if (systemBarsPadding.calculateTopPadding() == 0.dp) 16.dp else 0.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(systemBarsPadding.copy(bottom = 0.dp))
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
            .padding(top = extraTopPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MusicIconButton(
            onClick = onBackClick,
            description = backDescription,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            if (showMinimizeButton) {
                Icon(
                    imageVector = NextIcons.Minimize,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_left),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = actions,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun MusicTopBarSpeedButton(
    player: Player,
    onClick: () -> Unit,
) {
    val state = rememberPlaybackSpeedState(player = player)
    val description = stringResource(R.string.select_playback_speed)
    IconButton(
        onClick = onClick,
        enabled = state.isEnabled,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = description },
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text(
            text = state.playbackSpeed.round(decimalPlaces = 2).toString(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
internal fun MusicTopBarButton(
    onClick: () -> Unit,
    description: String,
    content: @Composable () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = description },
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        content = content,
    )
}

@Composable
private fun MusicFavoriteButton(
    isFavorite: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    MusicIconButton(
        onClick = onClick,
        enabled = enabled,
        contentColor = if (isFavorite) {
            FavoriteRed
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        description = stringResource(
            if (isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites,
        ),
    ) {
        Icon(
            imageVector = if (isFavorite) NextIcons.Favorite else NextIcons.FavoriteBorder,
            contentDescription = null,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun MusicPreviousButton(player: Player, queueVersion: Int) {
    val enabled = remember(player, queueVersion) { player.mediaItemCount > 0 }
    MusicIconButton(
        onClick = { seekToPreviousSong(player) },
        enabled = enabled,
        contentColor = MaterialTheme.colorScheme.onSurface,
        description = stringResource(R.string.player_controls_previous),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_skip_prev),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun MusicNextButton(player: Player, queueVersion: Int) {
    val enabled = remember(player, queueVersion) { player.mediaItemCount > 0 }
    MusicIconButton(
        onClick = { seekToNextSong(player) },
        enabled = enabled,
        contentColor = MaterialTheme.colorScheme.onSurface,
        description = stringResource(R.string.player_controls_next),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_skip_next),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
        )
    }
}

private fun seekToPreviousSong(player: Player) {
    if (player.mediaItemCount == 0) return
    val currentIndex = player.currentMediaItemIndex
    val shuffle = player.shuffleModeEnabled
    var previousIndex = player.currentTimeline.getPreviousWindowIndex(
        currentIndex,
        Player.REPEAT_MODE_OFF,
        shuffle,
    )
    if (previousIndex == C.INDEX_UNSET) {
        previousIndex = player.currentTimeline.getLastWindowIndex(shuffle)
    }
    if (previousIndex != C.INDEX_UNSET) {
        player.seekTo(previousIndex, 0L)
    }
}

private fun seekToNextSong(player: Player) {
    if (player.mediaItemCount == 0) return
    val currentIndex = player.currentMediaItemIndex
    val shuffle = player.shuffleModeEnabled
    var nextIndex = player.currentTimeline.getNextWindowIndex(
        currentIndex,
        Player.REPEAT_MODE_OFF,
        shuffle,
    )
    if (nextIndex == C.INDEX_UNSET) {
        nextIndex = player.currentTimeline.getFirstWindowIndex(shuffle)
    }
    if (nextIndex != C.INDEX_UNSET) {
        player.seekTo(nextIndex, 0L)
    }
}

@Composable
private fun MusicPlaybackModeButton(player: Player, stateVersion: Int) {
    val shuffleOn = remember(player, stateVersion) { player.shuffleModeEnabled }
    val repeatMode = remember(player, stateVersion) { player.repeatMode }
    val isOne = !shuffleOn && repeatMode == Player.REPEAT_MODE_ONE
    val isAll = !shuffleOn && repeatMode == Player.REPEAT_MODE_ALL
    val tint = if (shuffleOn || isOne || isAll) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val description = when {
        shuffleOn -> stringResource(R.string.shuffle_on)
        isOne -> stringResource(R.string.loop_mode_one)
        isAll -> stringResource(R.string.loop_mode_all)
        else -> stringResource(R.string.music_playback_mode)
    }
    MusicIconButton(
        onClick = {
            when {
                shuffleOn -> {
                    player.shuffleModeEnabled = false
                    player.repeatMode = Player.REPEAT_MODE_ONE
                }

                repeatMode == Player.REPEAT_MODE_ONE -> {
                    player.repeatMode = Player.REPEAT_MODE_ALL
                }

                else -> {
                    player.repeatMode = Player.REPEAT_MODE_OFF
                    player.shuffleModeEnabled = true
                }
            }
        },
        contentColor = tint,
        description = description,
    ) {
        when {
            shuffleOn -> Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )

            else -> Icon(
                painter = painterResource(
                    if (isOne) R.drawable.ic_loop_one else R.drawable.ic_loop_all,
                ),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun MusicIconButton(
    onClick: () -> Unit,
    description: String,
    enabled: Boolean = true,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = description },
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor),
        content = content,
    )
}

@Composable
internal fun MusicCoverArt(
    pathOrUri: String,
    title: String,
    size: Dp,
    corner: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        key1 = pathOrUri,
    ) {
        value = AudioArtwork.load(context = context, pathOrUri = pathOrUri, maxSizePx = 1024)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        val artwork = bitmap
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = NextIcons.Audio,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(72.dp),
            )
        }
    }
}

@Composable
private fun WavySeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    onSeekingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    var dragging by remember { mutableStateOf(false) }
    val waveTransition = rememberInfiniteTransition(label = "music-wave")
    val phase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "music-wave-phase",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onSeek((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onSeekingChanged(true)
                        onSeek((offset.x / size.width).coerceIn(0f, 1f))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        onSeek((change.position.x / size.width).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        dragging = false
                        onSeekingChanged(false)
                    },
                    onDragCancel = {
                        dragging = false
                        onSeekingChanged(false)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp),
        ) {
            val centerY = size.height / 2f
            val strokeWidth = 4.dp.toPx()
            val amplitude = 3.dp.toPx()
            val wavelength = 40.dp.toPx()
            val gap = 6.dp.toPx()
            val progressX = size.width * progress.coerceIn(0f, 1f)
            val trackStartX = (progressX + gap).coerceAtMost(size.width)
            drawLine(
                color = track,
                start = Offset(trackStartX, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            if (progressX > 1f) {
                if (isPlaying) {
                    val path = Path()
                    var x = 0f
                    while (x <= progressX) {
                        val y = centerY + amplitude * sin(
                            (2f * PI * (x + phase * wavelength) / wavelength).toFloat(),
                        )
                        if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                        x += 2f
                    }
                    drawPath(
                        path = path,
                        color = primary,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                } else {
                    drawLine(
                        color = primary,
                        start = Offset(0f, centerY),
                        end = Offset(progressX, centerY),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                }
            }
            if (dragging) {
                drawCircle(
                    color = primary.copy(alpha = 0.15f),
                    radius = 8.dp.toPx(),
                    center = Offset(progressX, centerY),
                )
                drawCircle(
                    color = primary,
                    radius = 5.dp.toPx(),
                    center = Offset(progressX, centerY),
                )
            }
        }
    }
}

internal fun formatMusicTime(positionMs: Long): String {
    if (positionMs <= 0L) return "0:00"
    val totalSeconds = positionMs / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

private data class MusicTags(
    val title: String?,
    val artist: String?,
    val album: String?,
    val bitrate: Long?,
)

private fun readMusicTags(
    context: Context,
    uri: Uri?,
    path: String?,
): MusicTags? {
    if (uri?.scheme?.let { it in NETWORK_SCHEMES } == true) return null
    val retriever = MediaMetadataRetriever()
    return try {
        when {
            path != null && File(path).isFile -> retriever.setDataSource(path)
            uri != null -> retriever.setDataSource(context, uri)
            else -> return null
        }
        MusicTags(
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                .toReadableTag(),
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                .toReadableTag()
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    .toReadableTag(),
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                .toReadableTag(),
            bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()
                ?.takeIf { it > 0 },
        )
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private fun Context.queryAudioDataColumn(uri: Uri): String? = runCatching {
    contentResolver.query(
        uri,
        arrayOf(MediaStore.Audio.Media.DATA),
        null,
        null,
        null,
    )?.use { cursor ->
        val index = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
    }
}.getOrNull()

private fun String?.toReadableTag(): String? = this?.trim()?.takeIf {
    it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true)
}

private fun String.isUsablePath(): Boolean = isNotBlank() && File(this).isAbsolute

private fun Context.findActivity(): android.app.Activity? {
    var context = this
    while (context is android.content.ContextWrapper) {
        if (context is android.app.Activity) return context
        context = context.baseContext
    }
    return null
}

private val FavoriteRed = androidx.compose.ui.graphics.Color(0xFFE53935)
private val NETWORK_SCHEMES = setOf("http", "https", "rtsp", "rtmp", "smb", "ftp", "sftp", "webdav")
