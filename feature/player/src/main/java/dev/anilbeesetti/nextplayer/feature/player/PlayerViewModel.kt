package dev.anilbeesetti.nextplayer.feature.player

import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.data.repository.MediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.domain.GetSortedPlaylistUseCase
import dev.anilbeesetti.nextplayer.core.model.AI_TRANSLATION_ENGINE_IDS
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.LoopMode
import dev.anilbeesetti.nextplayer.core.model.MEDIA_AI_KIND_MUSIC
import dev.anilbeesetti.nextplayer.core.model.MEDIA_AI_KIND_VIDEO
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.Video
import dev.anilbeesetti.nextplayer.core.model.VideoContentScale
import dev.anilbeesetti.nextplayer.core.model.mediaAiSubtitleConfig
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import dev.anilbeesetti.nextplayer.feature.player.ai.AI_TRANSLATION_LANGUAGE_CODES
import dev.anilbeesetti.nextplayer.feature.player.ai.aiTranslationTargetLanguages
import dev.anilbeesetti.nextplayer.feature.player.ai.withSupportedTranslationTarget
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderMode
import dev.anilbeesetti.nextplayer.feature.player.model.DecoderServiceState
import dev.anilbeesetti.nextplayer.feature.player.state.SubtitleOptionsEvent
import dev.anilbeesetti.nextplayer.feature.player.state.VideoZoomEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel

@KoinViewModel
class PlayerViewModel(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val getSortedPlaylistUseCase: GetSortedPlaylistUseCase,
    @InjectedParam internal var output: Output,
) : MviViewModel<PlayerUiState, PlayerAction>() {

    data class Output(
        val navigateUp: () -> Unit,
        val selectSubtitle: () -> Unit,
        val selectDualSubtitle: () -> Unit,
        val selectAudio: () -> Unit,
        val playInBackground: () -> Unit,
        val setVideoDecoderMode: (DecoderMode) -> Unit,
        val setAudioDecoderMode: (DecoderMode) -> Unit,
        val setHdrEnabled: (Boolean) -> Unit,
        val tryDecoderFallback: () -> Unit,
    )

    private val stateInternal = MutableStateFlow(
        value = PlayerUiState(
            playerPreferences = preferencesRepository.playerPreferences.value,
        ),
    )
    override val state: StateFlow<PlayerUiState> = stateInternal.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.playerPreferences.collect { prefs ->
                stateInternal.update { it.copy(playerPreferences = prefs) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.applicationPreferences.collect { prefs ->
                stateInternal.update { it.copy(applicationPreferences = prefs) }
            }
        }
    }

    fun toggleMusicFavorite(path: String) {
        if (path.isBlank()) return
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                val favorites = preferences.musicFavorites.toMutableMap()
                if (path in favorites) {
                    favorites.remove(path)
                } else {
                    favorites.putIfAbsent(path, System.currentTimeMillis())
                }
                preferences.copy(musicFavorites = favorites)
            }
        }
    }

    fun setMusicLyricsTextSize(sizeSp: Int) {
        val coerced = sizeSp.coerceIn(MIN_MUSIC_LYRICS_TEXT_SIZE_SP, MAX_MUSIC_LYRICS_TEXT_SIZE_SP)
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                if (preferences.musicLyricsTextSizeSp == coerced) {
                    preferences
                } else {
                    preferences.copy(musicLyricsTextSizeSp = coerced)
                }
            }
        }
    }

    /** 临时调试：直接更新应用偏好（唱片光效调试弹窗使用）。 */
    fun updateApplicationPreferences(
        transform: (ApplicationPreferences) -> ApplicationPreferences,
    ) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                transform(preferences)
            }
        }
    }

    fun setMusicLyricsDelay(songKey: String, delayMs: Long) {
        if (songKey.isBlank()) return
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                val delays = preferences.musicLyricsDelayMs.toMutableMap()
                if (delayMs == 0L) delays.remove(songKey) else delays[songKey] = delayMs
                preferences.copy(musicLyricsDelayMs = delays)
            }
        }
    }

    fun setMusicAiLyricsEnabled(mediaId: String, enabled: Boolean) {
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) { it.copy(enabled = enabled) }
    }

    fun setMusicAiLyricsLanguage(mediaId: String, language: String) {
        if (language !in setOf("auto", "zh", "en", "ja", "ko", "yue")) return
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) { it.copy(language = language) }
    }

    fun setMusicAiLyricsVad(mediaId: String, vad: String) {
        if (dev.anilbeesetti.nextplayer.feature.player.ai.AiVadKind.entries.none { it.id == vad }) {
            return
        }
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) { it.copy(vad = vad) }
    }

    fun setMusicAiLyricsModel(mediaId: String, modelId: String) {
        if (dev.anilbeesetti.nextplayer.feature.player.ai.AiModelCatalog.find(modelId) == null) {
            return
        }
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) { it.copy(model = modelId) }
    }

    fun setVideoAiLyricsEnabled(mediaId: String, enabled: Boolean) {
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) { it.copy(enabled = enabled) }
    }

    fun setVideoAiTranslationEnabled(mediaId: String, enabled: Boolean) {
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) {
            it.copy(translationEnabled = enabled)
        }
    }

    fun setMusicAiTranslationEnabled(mediaId: String, enabled: Boolean) {
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) {
            it.copy(translationEnabled = enabled)
        }
    }

    fun setMusicAiTranslationTargetLanguage(mediaId: String, language: String) {
        if (language !in AI_TRANSLATION_LANGUAGE_CODES && language !in
            dev.anilbeesetti.nextplayer.feature.player.ai.AI_VOXNEXUS_LANGUAGE_CODES
        ) {
            return
        }
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) { it.copy(targetLanguage = language) }
    }

    fun setMusicAiTranslationEngine(mediaId: String, engineId: String) {
        if (engineId !in AI_TRANSLATION_ENGINE_IDS) return
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) { current ->
            val supported = aiTranslationTargetLanguages(engineId)
            current.copy(
                translationEngine = engineId,
                targetLanguage = current.targetLanguage.takeIf { it in supported } ?: "zh",
            )
        }
    }

    fun setMusicAiLyricsDisplayMode(mediaId: String, mode: String) {
        if (mode !in setOf("bilingual", "translation_only", "original_only")) return
        updateMediaAiConfig(MEDIA_AI_KIND_MUSIC, mediaId) { it.copy(displayMode = mode) }
    }

    fun setVideoAiTranslationTargetLanguage(mediaId: String, language: String) {
        if (language !in AI_TRANSLATION_LANGUAGE_CODES && language !in
            dev.anilbeesetti.nextplayer.feature.player.ai.AI_VOXNEXUS_LANGUAGE_CODES
        ) {
            return
        }
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) { it.copy(targetLanguage = language) }
    }

    fun setVideoAiTranslationEngine(mediaId: String, engineId: String) {
        if (engineId !in AI_TRANSLATION_ENGINE_IDS) return
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) { current ->
            val supported = aiTranslationTargetLanguages(engineId)
            current.copy(
                translationEngine = engineId,
                targetLanguage = current.targetLanguage.takeIf { it in supported } ?: "zh",
            )
        }
    }

    fun setVideoAiLyricsLanguage(mediaId: String, language: String) {
        if (language !in setOf("auto", "zh", "en", "ja", "ko", "yue")) return
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) { it.copy(language = language) }
    }

    fun setVideoAiLyricsVad(mediaId: String, vad: String) {
        if (dev.anilbeesetti.nextplayer.feature.player.ai.AiVadKind.entries.none { it.id == vad }) {
            return
        }
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) { it.copy(vad = vad) }
    }

    fun setVideoAiLyricsModel(mediaId: String, modelId: String) {
        if (dev.anilbeesetti.nextplayer.feature.player.ai.AiModelCatalog.find(modelId) == null) {
            return
        }
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) { it.copy(model = modelId) }
    }

    fun setVideoAiLyricsDisplayMode(mediaId: String, mode: String) {
        if (mode !in setOf("bilingual", "translation_only", "original_only")) return
        updateMediaAiConfig(MEDIA_AI_KIND_VIDEO, mediaId) { it.copy(displayMode = mode) }
    }

    private fun updateMediaAiConfig(
        kind: String,
        mediaId: String,
        transform: (dev.anilbeesetti.nextplayer.core.model.MediaAiSubtitleConfig) ->
            dev.anilbeesetti.nextplayer.core.model.MediaAiSubtitleConfig,
    ) {
        if (mediaId.isBlank()) return
        val key = dev.anilbeesetti.nextplayer.core.model.mediaAiSubtitleKey(kind, mediaId)
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                val current = (
                    preferences.mediaAiSubtitleConfigs[key]
                        ?: preferences.mediaAiSubtitleConfig(kind, mediaId)
                    ).withSupportedTranslationTarget()
                preferences.copy(
                    mediaAiSubtitleConfigs = preferences.mediaAiSubtitleConfigs +
                        (key to transform(current)),
                )
            }
        }
    }

    suspend fun findMediaPath(uri: String): String? = runCatching {
        mediaRepository.getVideoByUri(uri)?.path?.takeIf { it.isNotBlank() }
    }.getOrNull()

    suspend fun getSongMediaInfo(uri: String) = mediaRepository.getMediaInfo(uri)

    override fun onAction(action: PlayerAction) {
        when (action) {
            is PlayerAction.NavigateUp -> output.navigateUp()

            is PlayerAction.SelectSubtitle -> output.selectSubtitle()

            is PlayerAction.SelectDualSubtitle -> output.selectDualSubtitle()

            is PlayerAction.SelectAudio -> output.selectAudio()

            is PlayerAction.PlayInBackground -> output.playInBackground()

            is PlayerAction.SetVideoDecoderMode -> output.setVideoDecoderMode(action.mode)

            is PlayerAction.SetAudioDecoderMode -> output.setAudioDecoderMode(action.mode)

            is PlayerAction.SetHdrEnabled -> output.setHdrEnabled(action.enabled)

            is PlayerAction.TryDecoderFallback -> output.tryDecoderFallback()

            is PlayerAction.UpdateDecoderServiceState -> stateInternal.update {
                it.copy(decoderServiceState = action.state)
            }

            is PlayerAction.UpdatePlayWhenReady -> stateInternal.update {
                it.copy(playWhenReady = action.playWhenReady)
            }

            is PlayerAction.UpdatePlayerBrightness -> updatePlayerBrightness(action.value)

            is PlayerAction.UpdateSubtitleOffset -> updateSubtitleOffset(action.y)

            is PlayerAction.SetSubtitleScalePercent -> stateInternal.update { current ->
                current.copy(
                    subtitleScalePercent = action.percent.coerceIn(
                        MIN_SESSION_SUBTITLE_SCALE_PERCENT,
                        MAX_SESSION_SUBTITLE_SCALE_PERCENT,
                    ),
                )
            }

            is PlayerAction.SetLoopMode -> setLoopMode(action.loopMode)

            is PlayerAction.ToggleTimeDisplay -> toggleTimeDisplay()

            is PlayerAction.OnVideoZoomEvent -> onVideoZoomEvent(action.event)

            is PlayerAction.OnSubtitleOptionEvent -> onSubtitleOptionEvent(action.event)
        }
    }

    suspend fun getPlaylistFromUri(uri: Uri): List<Video> = getSortedPlaylistUseCase.invoke(uri)

    private fun updateVideoZoom(uri: String, zoom: Float) {
        viewModelScope.launch {
            mediaRepository.updateMediumZoom(
                uri = uri,
                zoom = zoom,
            )
        }
    }

    private fun updatePlayerBrightness(value: Float) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(playerBrightness = value) }
        }
    }

    private fun updateSubtitleOffset(y: Float) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(subtitleOffsetY = y) }
        }
    }

    private fun updateVideoContentScale(contentScale: VideoContentScale) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(playerVideoZoom = contentScale)
            }
        }
    }

    private fun setLoopMode(loopMode: LoopMode) {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences { it.copy(loopMode = loopMode) }
        }
    }

    private fun toggleTimeDisplay() {
        viewModelScope.launch {
            preferencesRepository.updatePlayerPreferences {
                it.copy(showRemainingTime = !it.showRemainingTime)
            }
        }
    }

    private fun onVideoZoomEvent(event: VideoZoomEvent) {
        when (event) {
            is VideoZoomEvent.ContentScaleChanged -> {
                updateVideoContentScale(event.contentScale)
            }

            is VideoZoomEvent.ZoomChanged -> {
                updateVideoZoom(
                    event.mediaItem.mediaId,
                    event.zoom,
                )
            }
        }
    }

    private fun onSubtitleOptionEvent(event: SubtitleOptionsEvent) {
        when (event) {
            is SubtitleOptionsEvent.DelayChanged -> {
                updateSubtitleDelay(
                    event.mediaItem.mediaId,
                    event.delay,
                )
            }

            is SubtitleOptionsEvent.SpeedChanged -> {
                updateSubtitleSpeed(
                    event.mediaItem.mediaId,
                    event.speed,
                )
            }
        }
    }

    private fun updateSubtitleDelay(uri: String, delay: Long) {
        viewModelScope.launch {
            mediaRepository.updateSubtitleDelay(
                uri = uri,
                delay = delay,
            )
        }
    }

    private fun updateSubtitleSpeed(uri: String, speed: Float) {
        viewModelScope.launch {
            mediaRepository.updateSubtitleSpeed(
                uri = uri,
                speed = speed,
            )
        }
    }
}

@Stable
data class PlayerUiState(
    val playerPreferences: PlayerPreferences = PlayerPreferences(),
    val applicationPreferences: dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences =
        dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences(),
    /** 仅当前 PlayerViewModel 生命周期有效；重新进入播放器恢复 100%，不写入偏好或备份。 */
    val subtitleScalePercent: Int = DEFAULT_SESSION_SUBTITLE_SCALE_PERCENT,
    val playWhenReady: Boolean = true,
    val decoderServiceState: DecoderServiceState = DecoderServiceState(),
)

const val DEFAULT_SESSION_SUBTITLE_SCALE_PERCENT = 100
const val MIN_SESSION_SUBTITLE_SCALE_PERCENT = 50
const val MAX_SESSION_SUBTITLE_SCALE_PERCENT = 300
const val MIN_MUSIC_LYRICS_TEXT_SIZE_SP = 14
const val MAX_MUSIC_LYRICS_TEXT_SIZE_SP = 32

sealed interface PlayerAction {
    data object NavigateUp : PlayerAction
    data object SelectSubtitle : PlayerAction
    data object SelectDualSubtitle : PlayerAction
    data object SelectAudio : PlayerAction
    data object PlayInBackground : PlayerAction
    data class SetVideoDecoderMode(val mode: DecoderMode) : PlayerAction
    data class SetAudioDecoderMode(val mode: DecoderMode) : PlayerAction
    data class SetHdrEnabled(val enabled: Boolean) : PlayerAction
    data object TryDecoderFallback : PlayerAction
    data class UpdateDecoderServiceState(val state: DecoderServiceState) : PlayerAction
    data class UpdatePlayWhenReady(val playWhenReady: Boolean) : PlayerAction
    data class UpdatePlayerBrightness(val value: Float) : PlayerAction
    data class UpdateSubtitleOffset(val y: Float) : PlayerAction
    data class SetSubtitleScalePercent(val percent: Int) : PlayerAction
    data class SetLoopMode(val loopMode: LoopMode) : PlayerAction
    data object ToggleTimeDisplay : PlayerAction
    data class OnVideoZoomEvent(val event: VideoZoomEvent) : PlayerAction
    data class OnSubtitleOptionEvent(val event: SubtitleOptionsEvent) : PlayerAction
}
