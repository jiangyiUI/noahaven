package dev.anilbeesetti.nextplayer.feature.player

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.common.extensions.isTelevision
import dev.anilbeesetti.nextplayer.core.ui.components.requestFocusUntilLanded
import dev.anilbeesetti.nextplayer.core.ui.components.thenIf
import dev.anilbeesetti.nextplayer.feature.player.state.ControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.SeekGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.TapGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.VideoZoomAndContentScaleState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberChaptersState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberMediaPresentationState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberMetadataState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberPlayerKeyInputState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVisiblePlaybackProgress
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderServiceState
import dev.anilbeesetti.nextplayer.feature.player.model.videoDynamicRange
import dev.anilbeesetti.nextplayer.feature.player.state.rememberDynamicRangeLabel
import dev.anilbeesetti.nextplayer.feature.player.state.rememberDisplayHdrTypes
import dev.anilbeesetti.nextplayer.feature.player.ui.OverlayShowView
import dev.anilbeesetti.nextplayer.feature.player.ui.OverlayView
import dev.anilbeesetti.nextplayer.feature.player.ui.PlayerGestureIndicators
import dev.anilbeesetti.nextplayer.feature.player.ui.SeekSideIndicator
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** Controls and overlays shared by live playback and the previewable content. */
@OptIn(UnstableApi::class)
@Composable
internal fun MediaPlayerControls(
    player: Player,
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    controlsVisibilityState: ControlsVisibilityState,
    tapGestureState: TapGestureState,
    seekGestureState: SeekGestureState,
    videoZoomAndContentScaleState: VideoZoomAndContentScaleState,
    isPipSupported: Boolean,
    onPictureInPictureClick: () -> Unit,
    onAiSubtitleClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    dpadUpDown: Int? = null,
    audioOnly: Boolean = false,
    showMinimizeButton: Boolean = false,
) {
    val playerPreferences = state.playerPreferences
    val metadataState = rememberMetadataState(player = player)
    val mediaPresentationState = rememberMediaPresentationState(player = player)
    var overlayView by remember { mutableStateOf<OverlayView?>(value = null) }
    val progressState = rememberVisiblePlaybackProgress(
        player = player,
        visible =
            (controlsVisibilityState.controlsVisible && !controlsVisibilityState.controlsLocked) ||
                overlayView == OverlayView.CHAPTERS,
    )
    val chaptersState = rememberChaptersState(
        player = player,
        progressState = progressState,
    )
    val decoderServiceState: DecoderServiceState = state.decoderServiceState
    val context = LocalContext.current
    val displayHdrTypes = rememberDisplayHdrTypes()
    val dynamicRangeLabelRes =
        rememberDynamicRangeLabel(
            sourceDynamicRange = decoderServiceState.videoDynamicRange,
            outputDynamicRange = decoderServiceState.outputDynamicRange,
            displayHdrTypes = displayHdrTypes,
        )
    val isTv = remember { context.isTelevision }
    // 键盘方向键快进快退的提示：与双击左右侧共用同一套视觉
    var keyboardSeekMillis by remember { mutableLongStateOf(value = 0L) }
    LaunchedEffect(keyboardSeekMillis) {
        if (keyboardSeekMillis != 0L) {
            delay(750)
            keyboardSeekMillis = 0L
        }
    }
    val keyInputState = rememberPlayerKeyInputState(
        player = player,
        controls = controlsVisibilityState,
        seekIncrementMs = playerPreferences.seekIncrement.seconds.inWholeMilliseconds,
        dpadUpDown = dpadUpDown,
        // 键盘/遥控器注入的方向键在非电视设备上也直接快进快退，不依赖电视判断
        seekEvenWhenControlsVisible = !isTv,
        onSeekFeedback = { deltaMs ->
            keyboardSeekMillis = when {
                // 换方向时从 0 重新累计，和双击逻辑一致
                deltaMs > 0 && keyboardSeekMillis < 0 -> deltaMs
                deltaMs < 0 && keyboardSeekMillis > 0 -> deltaMs
                else -> keyboardSeekMillis + deltaMs
            }
        },
    )
    LaunchedEffect(metadataState.mediaId) {
        if (overlayView == OverlayView.CHAPTERS) overlayView = null
    }

    fun showOverlay(overlay: OverlayView) {
        controlsVisibilityState.hideControls()
        overlayView = overlay
    }

    val rootFocusRequester = remember { FocusRequester() }
    val middleControlsFocusRequester = remember { FocusRequester() }
    val unlockFocusRequester = remember { FocusRequester() }
    var isMiddleControlsFocused by remember { mutableStateOf(value = false) }
    var isUnlockFocused by remember { mutableStateOf(value = false) }
    LaunchedEffect(
        controlsVisibilityState.controlsVisible,
        controlsVisibilityState.controlsLocked,
        key3 = overlayView,
    ) {
        if (overlayView != null) return@LaunchedEffect
        if (!isTv || !controlsVisibilityState.controlsVisible) {
            runCatching { rootFocusRequester.requestFocus() }
            return@LaunchedEffect
        }
        val locked = controlsVisibilityState.controlsLocked
        val target = if (locked) unlockFocusRequester else middleControlsFocusRequester
        target.requestFocusUntilLanded(attempts = 20) {
            if (locked) isUnlockFocused else isMiddleControlsFocused
        }
    }

    CompositionLocalProvider(
        LocalControlsVisibilityState provides controlsVisibilityState,
        LocalUseMaterialYouControls provides playerPreferences.useMaterialYouControls,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .focusRequester(focusRequester = rootFocusRequester)
                .focusable()
                .onPreviewKeyEvent { keyEvent ->
                    val isHandledArrowKey = keyEvent.key == Key.DirectionUp ||
                        keyEvent.key == Key.DirectionDown ||
                        keyEvent.key == Key.DirectionLeft ||
                        keyEvent.key == Key.DirectionRight
                    if (overlayView == null && (isTv || isHandledArrowKey)) {
                        keyInputState.onKeyEvent(keyEvent = keyEvent)
                    } else {
                        false
                    }
                },
        ) {
            if (mediaPresentationState.showBufferingIndicator) {
                CircularProgressIndicator(
                    Modifier
                        .align(Alignment.Center)
                        .size(72.dp),
                )
            }
            PlayerGestureIndicators(tapGestureState = tapGestureState)
            SeekSideIndicator(seekMillis = keyboardSeekMillis)

            if (controlsVisibilityState.controlsVisible && controlsVisibilityState.controlsLocked) {
                PlayerLockedControls(
                    onUnlockControls = controlsVisibilityState::unlockControls,
                    unlockButtonModifier = Modifier.thenIf(condition = isTv) {
                        focusRequester(focusRequester = unlockFocusRequester)
                            .onFocusChanged { isUnlockFocused = it.hasFocus }
                    },
                )
            } else {
                PlayerControls(
                    player = player,
                    title = metadataState.title.orEmpty(),
                    playerPreferences = playerPreferences,
                    videoDecoderMode = state.decoderServiceState.videoMode,
                    dynamicRangeLabelRes = dynamicRangeLabelRes,
                    hdrEnabled = decoderServiceState.hdrEnabled,
                    canToggleHdr = decoderServiceState.canToggleHdr,
                    hdrSwitchInProgress = decoderServiceState.hdrSwitchInProgress,
                    controlsVisibilityState = controlsVisibilityState,
                    seekGestureState = seekGestureState,
                    videoZoomAndContentScaleState = videoZoomAndContentScaleState,
                    progressState = progressState,
                    chaptersState = chaptersState,
                    isPipSupported = isPipSupported,
                    onShowOverlay = ::showOverlay,
                    onAiSubtitleClick = onAiSubtitleClick,
                    onBackClick = { onAction(PlayerAction.NavigateUp) },
                    onPlayInBackgroundClick = { onAction(PlayerAction.PlayInBackground) },
                    onToggleTimeDisplay = { onAction(PlayerAction.ToggleTimeDisplay) },
                    onPictureInPictureClick = onPictureInPictureClick,
                    onHdrEnabledChange = { onAction(PlayerAction.SetHdrEnabled(it)) },
                    audioOnly = audioOnly,
                    showMinimizeButton = showMinimizeButton,
                    middleControlsModifier = Modifier.thenIf(condition = isTv) {
                        focusRequester(focusRequester = middleControlsFocusRequester)
                            .onFocusChanged { isMiddleControlsFocused = it.hasFocus }
                    },
                )
            }

            OverlayShowView(
                player = player,
                overlayView = overlayView,
                chapters = chaptersState.chapters,
                currentChapterIndex = chaptersState.currentChapterIndex,
                onChapterSelected = { chapter ->
                    if (player.isCurrentMediaItemSeekable) {
                        player.seekTo(chapter.startTimeMs)
                        overlayView = null
                        controlsVisibilityState.showControls()
                    }
                },
                videoDecoderMode = state.decoderServiceState.videoMode,
                audioDecoderMode = state.decoderServiceState.audioMode,
                dynamicRangeLabelRes = dynamicRangeLabelRes,
                hdrEnabled = decoderServiceState.hdrEnabled,
                canToggleHdr = decoderServiceState.canToggleHdr,
                hdrSwitchInProgress = decoderServiceState.hdrSwitchInProgress,
                videoContentScale = videoZoomAndContentScaleState.videoContentScale,
                onDismiss = { overlayView = null },
                onVideoDecoderModeSelected = {
                    onAction(PlayerAction.SetVideoDecoderMode(mode = it))
                },
                onAudioDecoderModeSelected = {
                    onAction(PlayerAction.SetAudioDecoderMode(mode = it))
                },
                onHdrEnabledChange = { onAction(PlayerAction.SetHdrEnabled(it)) },
                onSelectSubtitleClick = { onAction(PlayerAction.SelectSubtitle) },
                onSelectDualSubtitleClick = { onAction(PlayerAction.SelectDualSubtitle) },
                subtitleScalePercent = state.subtitleScalePercent,
                onSubtitleScaleChanged = {
                    onAction(PlayerAction.SetSubtitleScalePercent(percent = it))
                },
                onSelectAudioClick = { onAction(PlayerAction.SelectAudio) },
                onSubtitleOptionEvent = {
                    onAction(PlayerAction.OnSubtitleOptionEvent(event = it))
                },
                onVideoContentScaleChanged =
                    videoZoomAndContentScaleState::onVideoContentScaleChanged,
            )
        }
    }

    BackHandler {
        when {
            overlayView != null -> overlayView = null

            isTv && controlsVisibilityState.controlsVisible ->
                controlsVisibilityState.hideControls()

            else -> onAction(PlayerAction.NavigateUp)
        }
    }
}
