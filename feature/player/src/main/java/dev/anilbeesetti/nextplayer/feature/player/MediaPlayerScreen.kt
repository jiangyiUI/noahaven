package dev.anilbeesetti.nextplayer.feature.player

import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.mediaAiSubtitleConfig
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.feature.player.state.ControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.PlayerOrientationEffect
import dev.anilbeesetti.nextplayer.feature.player.state.rememberBrightnessState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberCuesState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberErrorState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberMetadataState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberPictureInPictureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSeekGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSubtitlePositionState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberTapGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVideoZoomAndContentScaleState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVolumeAndBrightnessGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVolumeState
import dev.anilbeesetti.nextplayer.feature.player.ui.AudioArtworkView
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerErrorDialogs
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerGestures
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerVerticalGestureIndicators
import dev.anilbeesetti.nextplayer.feature.player.ui.SubtitleConfiguration
import dev.anilbeesetti.nextplayer.feature.player.ui.music.AiLyricsSheet
import dev.anilbeesetti.nextplayer.feature.player.ui.music.MusicPlayerScreen
import dev.anilbeesetti.nextplayer.feature.player.ui.preview.rememberPreviewPlayer
import dev.anilbeesetti.nextplayer.feature.player.ui.video.rememberVideoAiSubtitleSession
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsDisplayMode
import dev.anilbeesetti.nextplayer.feature.player.ai.AiLyricsGenerator
import dev.anilbeesetti.nextplayer.feature.player.ai.AiModelManager
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationCoordinator
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationModelManager
import dev.anilbeesetti.nextplayer.feature.player.ai.withSupportedTranslationTarget
import dev.anilbeesetti.nextplayer.feature.player.ai.AiVadKind
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import dev.anilbeesetti.nextplayer.feature.player.utils.PlayerApi
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

val LocalControlsVisibilityState = compositionLocalOf<ControlsVisibilityState?> { null }
val LocalUseMaterialYouControls = compositionLocalOf { false }

@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerScreen(viewModel: PlayerViewModel, player: Player?, api: PlayerApi? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    MediaPlayerContent(
        player = player,
        state = state,
        onAction = viewModel::onAction,
        api = api,
        onToggleMusicFavorite = viewModel::toggleMusicFavorite,
        findMediaPath = viewModel::findMediaPath,
        getMediaInfo = viewModel::getSongMediaInfo,
        onLyricsTextSizeChanged = viewModel::setMusicLyricsTextSize,
        onUpdateApplicationPreferences = viewModel::updateApplicationPreferences,
        onLyricsDelayChanged = viewModel::setMusicLyricsDelay,
        onAiLyricsEnabledChanged = viewModel::setMusicAiLyricsEnabled,
        onAiLyricsLanguageChanged = viewModel::setMusicAiLyricsLanguage,
        onAiLyricsVadChanged = viewModel::setMusicAiLyricsVad,
        onAiLyricsModelChanged = viewModel::setMusicAiLyricsModel,
        onAiTranslationEnabledChanged = viewModel::setMusicAiTranslationEnabled,
        onAiTranslationTargetChanged = viewModel::setMusicAiTranslationTargetLanguage,
        onAiTranslationEngineChanged = viewModel::setMusicAiTranslationEngine,
        onAiLyricsDisplayModeChanged = viewModel::setMusicAiLyricsDisplayMode,
        onVideoAiLyricsEnabledChanged = viewModel::setVideoAiLyricsEnabled,
        onVideoAiTranslationEnabledChanged = viewModel::setVideoAiTranslationEnabled,
        onVideoAiLanguageChanged = viewModel::setVideoAiLyricsLanguage,
        onVideoAiVadChanged = viewModel::setVideoAiLyricsVad,
        onVideoAiModelChanged = viewModel::setVideoAiLyricsModel,
        onVideoAiTargetChanged = viewModel::setVideoAiTranslationTargetLanguage,
        onVideoAiEngineChanged = viewModel::setVideoAiTranslationEngine,
        onVideoAiDisplayModeChanged = viewModel::setVideoAiLyricsDisplayMode,
    )
}

@OptIn(UnstableApi::class)
@Composable
internal fun MediaPlayerContent(
    player: Player?,
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    api: PlayerApi? = null,
    onToggleMusicFavorite: (String) -> Unit = {},
    findMediaPath: suspend (String) -> String? = { null },
    getMediaInfo: suspend (String) -> dev.anilbeesetti.nextplayer.core.model.MediaInfo? = { null },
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
    onVideoAiLyricsEnabledChanged: (String, Boolean) -> Unit = { _, _ -> },
    onVideoAiTranslationEnabledChanged: (String, Boolean) -> Unit = { _, _ -> },
    onVideoAiLanguageChanged: (String, String) -> Unit = { _, _ -> },
    onVideoAiVadChanged: (String, String) -> Unit = { _, _ -> },
    onVideoAiModelChanged: (String, String) -> Unit = { _, _ -> },
    onVideoAiTargetChanged: (String, String) -> Unit = { _, _ -> },
    onVideoAiEngineChanged: (String, String) -> Unit = { _, _ -> },
    onVideoAiDisplayModeChanged: (String, String) -> Unit = { _, _ -> },
) {
    val playerPreferences = state.playerPreferences
    val isPreview = LocalInspectionMode.current
    val audioOnly = api?.audioOnly == true
    if (player == null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (audioOnly) MaterialTheme.colorScheme.surfaceContainer else Color.Black,
                ),
        )
        return
    }
    if (audioOnly) {
        CompositionLocalProvider(
            LocalUseMaterialYouControls provides playerPreferences.useMaterialYouControls,
        ) {
            MusicPlayerScreen(
                player = player,
                applicationPreferences = state.applicationPreferences,
                onToggleFavorite = onToggleMusicFavorite,
                onBackClick = { onAction(PlayerAction.NavigateUp) },
                findMediaPath = findMediaPath,
                getMediaInfo = getMediaInfo,
                subtitleTextEncoding = playerPreferences.subtitleTextEncoding,
                seekIncrementMs = playerPreferences.seekIncrement.seconds.inWholeMilliseconds,
                onLyricsTextSizeChanged = onLyricsTextSizeChanged,
                onUpdateApplicationPreferences = onUpdateApplicationPreferences,
                onLyricsDelayChanged = onLyricsDelayChanged,
                onAiLyricsEnabledChanged = onAiLyricsEnabledChanged,
                onAiLyricsLanguageChanged = onAiLyricsLanguageChanged,
                onAiLyricsVadChanged = onAiLyricsVadChanged,
                onAiLyricsModelChanged = onAiLyricsModelChanged,
                onAiTranslationEnabledChanged = onAiTranslationEnabledChanged,
                onAiTranslationTargetChanged = onAiTranslationTargetChanged,
                onAiTranslationEngineChanged = onAiTranslationEngineChanged,
                onAiLyricsDisplayModeChanged = onAiLyricsDisplayModeChanged,
                onSelectSubtitle = { onAction(PlayerAction.SelectSubtitle) },
                showMinimizeButton = api?.minimizeOnNavigateUp == true,
                decoderRecoveryState = state.decoderServiceState.recoveryState,
                onTryDecoderFallback = { onAction(PlayerAction.TryDecoderFallback) },
                onExit = { onAction(PlayerAction.NavigateUp) },
                suppressErrorMessage = api?.suppressErrorMessage == true,
            )
        }
        return
    }
    // Layout previews have neither a PlayerActivity nor a live video/audio session.
    val volumeState = if (!isPreview) {
        rememberVolumeState(
            player = player,
            showVolumePanelIfHeadsetIsOn = playerPreferences.showSystemVolumePanel,
        )
    } else {
        null
    }
    val context = LocalContext.current
    val controlsVisibilityState = rememberControlsVisibilityState(
        player = player,
        hideAfter = playerPreferences.controllerAutoHideTimeout.seconds,
    )
    val tapGestureState = rememberTapGestureState(
        player = player,
        doubleTapGesture = playerPreferences.doubleTapGesture,
        seekIncrementMillis = playerPreferences.seekIncrement.seconds.inWholeMilliseconds,
        useLongPressGesture = playerPreferences.useLongPressControls,
        longPressSpeed = playerPreferences.longPressControlsSpeed,
    )
    val seekGestureState = rememberSeekGestureState(
        player = player,
        sensitivity = playerPreferences.seekSensitivity,
        enableSeekGesture = playerPreferences.useSeekControls,
    )
    val pictureInPictureState = if (!isPreview) {
        rememberPictureInPictureState(
            player = player,
            autoEnter = playerPreferences.autoPip && !audioOnly,
        )
    } else {
        null
    }
    val videoZoomAndContentScaleState = rememberVideoZoomAndContentScaleState(
        player = player,
        initialContentScale = api?.videoContentScale ?: playerPreferences.playerVideoZoom,
        enableZoomGesture = playerPreferences.useZoomControls,
        enablePanGesture = playerPreferences.enablePanGesture,
        onEvent = { onAction(PlayerAction.OnVideoZoomEvent(event = it)) },
    )
    val brightnessState = if (!isPreview) rememberBrightnessState() else null
    val volumeAndBrightnessGestureState = if (volumeState != null && brightnessState != null) {
        rememberVolumeAndBrightnessGestureState(
            volumeState = volumeState,
            brightnessState = brightnessState,
            enableVolumeGesture = playerPreferences.enableVolumeSwipeGesture,
            enableBrightnessGesture = playerPreferences.enableBrightnessSwipeGesture,
            volumeGestureSensitivity = playerPreferences.volumeGestureSensitivity,
            brightnessGestureSensitivity = playerPreferences.brightnessGestureSensitivity,
        )
    } else {
        null
    }
    if (!isPreview) {
        PlayerOrientationEffect(
            player = player,
            screenOrientation = playerPreferences.playerScreenOrientation,
            orientationOverride = api?.orientation,
        )
    }
    val errorState = rememberErrorState(player = player)
    val cuesState = rememberCuesState(player = player)
    val applicationPreferences = state.applicationPreferences
    val aiMediaId = rememberMetadataState(player).mediaId?.takeIf { it.isNotBlank() }
        ?: player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }
        ?: player.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
    val aiConfig = applicationPreferences.mediaAiSubtitleConfig(
        dev.anilbeesetti.nextplayer.core.model.MEDIA_AI_KIND_VIDEO,
        aiMediaId,
    ).withSupportedTranslationTarget()
    val aiEnabled = aiConfig.enabled
    val aiLanguage = aiConfig.language
    val aiVad = AiVadKind.fromId(aiConfig.vad)
    val aiModelId = dev.anilbeesetti.nextplayer.feature.player.ai.AiModelCatalog
        .resolve(aiConfig.model).id
    val aiTranslationEnabled = aiConfig.translationEnabled
    val aiTranslationTarget = aiConfig.targetLanguage
    val aiTranslationEngine = aiConfig.translationEngine
    val aiDisplayMode = AiLyricsDisplayMode.fromId(aiConfig.displayMode)
    val currentAiMediaId by rememberUpdatedState(aiMediaId)
    val currentAiEnabled by rememberUpdatedState(aiEnabled)
    val currentAiTranslationEnabled by rememberUpdatedState(aiTranslationEnabled)
    var showAiSubtitleSheet by remember { mutableStateOf(false) }
    val aiScope = rememberCoroutineScope()
    val aiGenerator: AiLyricsGenerator? = if (isPreview) null else koinInject()
    val aiModelManager: AiModelManager? = if (isPreview) null else koinInject()
    val aiTranslationCoordinator: AiTranslationCoordinator? = if (isPreview) null else koinInject()
    val aiTranslationModelManager: AiTranslationModelManager? =
        if (isPreview) null else koinInject()
    val voxNexusModelManager: dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusModelManager? =
        if (isPreview) null else koinInject()
    val voxNexusModelState by produceState(
        initialValue = dev.anilbeesetti.nextplayer.feature.player.ai.VoxNexusModelState(),
        key1 = voxNexusModelManager,
    ) {
        voxNexusModelManager?.state?.collect { value = it }
    }
    LaunchedEffect(voxNexusModelManager) { voxNexusModelManager?.refresh() }
    val aiSession = rememberVideoAiSubtitleSession(
        player = player,
        mediaId = aiMediaId,
        enabled = aiEnabled,
        translationEnabled = aiTranslationEnabled,
        language = aiLanguage,
        vad = aiVad,
        modelId = aiModelId,
        targetLanguage = aiTranslationTarget,
        translationEngine = aiTranslationEngine,
        modelRevision = voxNexusModelState.revision,
        modelImported = voxNexusModelState.imported,
        displayMode = aiDisplayMode,
        cuesState = cuesState,
        findMediaPath = findMediaPath,
    )
    val subtitlePositionState = rememberSubtitlePositionState(
        savedOffsetY = playerPreferences.subtitleOffsetY,
        onPositionSaved = { onAction(PlayerAction.UpdateSubtitleOffset(it)) },
    )
    val hapticFeedback = LocalHapticFeedback.current
    var wasDraggingSubtitle by remember { mutableStateOf(false) }
    LaunchedEffect(subtitlePositionState.isDragging) {
        if (subtitlePositionState.isDragging) {
            wasDraggingSubtitle = true
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            controlsVisibilityState.hideControls()
        } else if (wasDraggingSubtitle) {
            wasDraggingSubtitle = false
            controlsVisibilityState.showControls()
        }
    }

    LaunchedEffect(pictureInPictureState?.isInPictureInPictureMode) {
        if (pictureInPictureState?.isInPictureInPictureMode == true) {
            controlsVisibilityState.hideControls()
        }
    }
    LaunchedEffect(tapGestureState.isLongPressGestureInAction) {
        if (tapGestureState.isLongPressGestureInAction) controlsVisibilityState.hideControls()
    }
    if (brightnessState != null) {
        LifecycleEventEffect(Lifecycle.Event.ON_START) {
            if (playerPreferences.rememberPlayerBrightness) {
                brightnessState.setBrightness(playerPreferences.playerBrightness)
            }
        }
        LaunchedEffect(brightnessState.currentBrightness) {
            if (playerPreferences.rememberPlayerBrightness) {
                onAction(PlayerAction.UpdatePlayerBrightness(brightnessState.currentBrightness))
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (pictureInPictureState != null) {
            val subtitleConfiguration = SubtitleConfiguration(
                useSystemCaptionStyle = playerPreferences.useSystemCaptionStyle,
                showBackground = playerPreferences.subtitleBackground,
                font = playerPreferences.subtitleFont,
                textSize = playerPreferences.subtitleTextSize
                    .times(state.subtitleScalePercent / 100f)
                    .roundToInt(),
                textBold = playerPreferences.subtitleTextBold,
                applyEmbeddedStyles = playerPreferences.applyEmbeddedStyles,
                useMaterialYouControls = playerPreferences.useMaterialYouControls,
                controlsVisible = controlsVisibilityState.controlsVisible &&
                    !controlsVisibilityState.controlsLocked,
            )
            if (audioOnly) {
                AudioArtworkView(
                    player = player,
                    cuesState = cuesState,
                    subtitlePositionState = subtitlePositionState,
                    isInPictureInPictureMode = pictureInPictureState.isInPictureInPictureMode,
                    subtitleConfiguration = subtitleConfiguration,
                )
            } else {
                PlayerContentFrame(
                    player = player,
                    pictureInPictureState = pictureInPictureState,
                    videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                    videoVisible = api?.videoVisible ?: true,
                    displayAspectRatio = api?.displayAspectRatio,
                    cuesState = cuesState,
                    subtitlePositionState = subtitlePositionState,
                    subtitleConfiguration = subtitleConfiguration,
                )
            }
            if (volumeAndBrightnessGestureState != null) {
                PlayerGestures(
                    controlsVisibilityState = controlsVisibilityState,
                    tapGestureState = tapGestureState,
                    pictureInPictureState = pictureInPictureState,
                    seekGestureState = seekGestureState,
                    videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                    volumeAndBrightnessGestureState = volumeAndBrightnessGestureState,
                    subtitlePositionState = subtitlePositionState,
                    hasSubtitles = cuesState.hasVisibleCues,
                    canRepositionSubtitles = cuesState.canReposition,
                )
            }
        }
        MediaPlayerControls(
            player = player,
            state = state,
            onAction = onAction,
            controlsVisibilityState = controlsVisibilityState,
            tapGestureState = tapGestureState,
            seekGestureState = seekGestureState,
            videoZoomAndContentScaleState = videoZoomAndContentScaleState,
            dpadUpDown = api?.dpadUpDown,
            isPipSupported = !audioOnly && pictureInPictureState?.isPipSupported == true,
            onPictureInPictureClick = {
                pictureInPictureState?.let {
                    if (!it.hasPipPermission) {
                        Toast.makeText(
                            context,
                            R.string.enable_pip_from_settings,
                            Toast.LENGTH_SHORT,
                        ).show()
                        it.openPictureInPictureSettings()
                    } else {
                        it.enterPictureInPictureMode()
                    }
                }
            },
            audioOnly = audioOnly,
            showMinimizeButton = audioOnly && api?.minimizeOnNavigateUp == true,
            onAiSubtitleClick = {
                controlsVisibilityState.hideControls()
                showAiSubtitleSheet = true
            },
        )
        if (volumeAndBrightnessGestureState != null && volumeState != null &&
            brightnessState != null
        ) {
            PlayerVerticalGestureIndicators(
                activeGesture = volumeAndBrightnessGestureState.activeGesture,
                volumePercentage = volumeState.volumePercentage,
                maxVolumePercentage = volumeState.maxVolumePercentage,
                brightnessPercentage = brightnessState.brightnessPercentage,
                useMaterialYouControls = playerPreferences.useMaterialYouControls,
            )
        }
    }

    if (showAiSubtitleSheet) {
        AiLyricsSheet(
            enabled = aiEnabled,
            language = aiLanguage,
            vad = aiVad.id,
            modelId = aiModelId,
            modelState = aiSession.modelState,
            isVideo = true,
            translationEnabled = aiTranslationEnabled,
            recognitionLanguage = aiLanguage,
            translationTarget = aiTranslationTarget,
            translationEngine = aiTranslationEngine,
            displayMode = aiDisplayMode,
            translationModelState = aiSession.translationModelState,
            voxNexusModelState = voxNexusModelState,
            missingTranslationModels = aiSession.translationState.takeIf {
                it.mediaId == aiMediaId && it.targetLanguage == aiTranslationTarget &&
                    it.engineId == aiTranslationEngine
            }?.missingModels.orEmpty(),
            generationMessage = aiSession.generationState?.let { it.error ?: it.message },
            onTranslationEnabledChanged = { onVideoAiTranslationEnabledChanged(aiMediaId, it) },
            onTranslationTargetChanged = { onVideoAiTargetChanged(aiMediaId, it) },
            onTranslationEngineChanged = { onVideoAiEngineChanged(aiMediaId, it) },
            onImportVoxNexusModel = { uri -> voxNexusModelManager?.importModel(uri) },
            onDownloadVoxNexusModel = { sourceId -> voxNexusModelManager?.downloadModel(sourceId) },
            onCancelVoxNexusDownload = { voxNexusModelManager?.cancelOperation() },
            onDeleteVoxNexusModel = { voxNexusModelManager?.deleteModel() },
            onDisplayModeChanged = { onVideoAiDisplayModeChanged(aiMediaId, it) },
            onRefreshTranslationModels = { aiTranslationModelManager?.refresh() },
            onDownloadTranslationModel = { aiTranslationModelManager?.download(it) },
            onDeleteTranslationModel = { aiTranslationModelManager?.delete(it) },
            onRetryTranslation = { aiTranslationCoordinator?.retryFailed() },
            onEnabledChanged = { onVideoAiLyricsEnabledChanged(aiMediaId, it) },
            onLanguageChanged = { onVideoAiLanguageChanged(aiMediaId, it) },
            onVadChanged = { onVideoAiVadChanged(aiMediaId, it) },
            onModelChanged = { onVideoAiModelChanged(aiMediaId, it) },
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
                    val requestMediaId = aiMediaId
                    val path = aiSession.path
                    aiTranslationCoordinator?.stopAndWait(requestMediaId)
                    val cleared = aiGenerator?.clearCurrentCache(requestMediaId, aiLanguage) == true
                    val stillCurrent = currentAiMediaId == requestMediaId
                    val duration = player.duration.takeIf { it > 0L } ?: 0L
                    if (cleared && stillCurrent && currentAiEnabled && path != null && duration > 0L) {
                        if (currentAiTranslationEnabled) {
                            aiTranslationCoordinator?.configure(
                                mediaId = requestMediaId,
                                path = path,
                                durationMs = duration,
                                recognitionLanguage = aiLanguage,
                                vad = aiVad,
                                targetLanguage = aiTranslationTarget,
                                engineId = aiTranslationEngine,
                                enabled = true,
                                positionMs = player.currentPosition,
                            )
                        }
                        aiGenerator?.retry(
                            mediaId = requestMediaId,
                            path = path,
                            durationMs = duration,
                            positionMs = player.currentPosition,
                            language = aiLanguage,
                            vad = aiVad,
                            modelId = aiModelId,
                        )
                    }
                }
            },
            onDeleteOwnedSrt = {
                aiScope.launch { aiGenerator?.deleteOwnedSrt(aiMediaId) }
            },
            onDismiss = { showAiSubtitleSheet = false },
        )
    }

    if (aiSession.generationState?.requiresOverwriteConfirmation == true) {
        AlertDialog(
            onDismissRequest = { aiGenerator?.confirmOverwrite(aiMediaId, confirmed = false) },
            title = { Text(stringResource(R.string.music_ai_overwrite_title)) },
            text = { Text(stringResource(R.string.music_ai_overwrite_message)) },
            confirmButton = {
                TextButton(onClick = {
                    aiGenerator?.confirmOverwrite(aiMediaId, confirmed = true)
                }) {
                    Text(stringResource(R.string.music_ai_overwrite_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    aiGenerator?.confirmOverwrite(aiMediaId, confirmed = false)
                }) {
                    Text(stringResource(R.string.music_ai_overwrite_cancel))
                }
            },
        )
    }

    if (api?.suppressErrorMessage != true) {
        PlayerErrorDialogs(
            decoderRecoveryState = state.decoderServiceState.recoveryState,
            playbackError = errorState.playbackError,
            hasNextMediaItem = player.hasNextMediaItem(),
            onTryDecoderFallback = { onAction(PlayerAction.TryDecoderFallback) },
            onPlayNextVideo = {
                errorState.dismiss()
                player.seekToNext()
                player.play()
            },
            onExit = {
                errorState.dismiss()
                onAction(PlayerAction.NavigateUp)
            },
        )
    }
}

@OptIn(UnstableApi::class)
@Preview(
    name = "Landscape",
    widthDp = 960,
    heightDp = 540,
)
@Preview(
    name = "Portrait",
    widthDp = 540,
    heightDp = 960,
)
@Composable
private fun MediaPlayerContentPreview() {
    NextPlayerTheme(darkTheme = true) {
        MediaPlayerContent(
            player = rememberPreviewPlayer(),
            state = PlayerUiState(),
            onAction = {},
        )
    }
}
