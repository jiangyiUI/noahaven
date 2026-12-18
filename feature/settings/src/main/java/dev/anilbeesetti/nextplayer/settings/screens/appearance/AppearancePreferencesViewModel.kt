package dev.anilbeesetti.nextplayer.settings.screens.appearance

import androidx.compose.runtime.Stable
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.AppTheme
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.ThemeConfig
import dev.anilbeesetti.nextplayer.core.model.withDefaultRecordDebugValues
import dev.anilbeesetti.nextplayer.core.ui.base.MviViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel

/** 底栏可排序、可隐藏的按钮（视频/音乐/图片/书籍），「更多」固定在最后。 */
private val DEFAULT_TOGLABLE_DESTINATION_ORDER = listOf("MEDIA", "MUSIC", "IMAGES", "BOOKS")
private val TOGGLABLE_DESTINATION_NAMES = DEFAULT_TOGLABLE_DESTINATION_ORDER.toSet()

@KoinViewModel
class AppearancePreferencesViewModel(
    private val preferencesRepository: PreferencesRepository,
    @InjectedParam internal var output: Output,
) : MviViewModel<AppearancePreferencesUiState, AppearancePreferencesEvent>() {

    data class Output(val navigateUp: () -> Unit)

    private val stateInternal = MutableStateFlow(
        value = AppearancePreferencesUiState(
            preferences = preferencesRepository.applicationPreferences.value,
        ),
    )
    override val state: StateFlow<AppearancePreferencesUiState> = stateInternal.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.applicationPreferences.collect { preferences ->
                stateInternal.update { it.copy(preferences = preferences) }
            }
        }
    }

    private var navigateUpInProgress = false

    override fun onAction(action: AppearancePreferencesEvent) {
        when (action) {
            is AppearancePreferencesEvent.NavigateUp -> navigateUp()

            is AppearancePreferencesEvent.ShowDialog -> showDialog(action.value)

            is AppearancePreferencesEvent.ToggleDarkTheme -> toggleDarkTheme()

            is AppearancePreferencesEvent.UpdateThemeConfig -> updateThemeConfig(action.themeConfig)

            is AppearancePreferencesEvent.UpdateAppTheme -> updateAppTheme(action.theme)

            is AppearancePreferencesEvent.ToggleUseHighContrastDarkTheme ->
                toggleUseHighContrastDarkTheme()

            is AppearancePreferencesEvent.ToggleTopLevelDestination ->
                toggleTopLevelDestination(action.name)

            is AppearancePreferencesEvent.UpdateTopLevelDestinationOrder ->
                updateTopLevelDestinationOrder(action.order)

            is AppearancePreferencesEvent.UpdateDebugRecordAppearance ->
                updateDebugRecordAppearance(action.field, action.value)

            is AppearancePreferencesEvent.ResetDebugRecordAppearance ->
                resetDebugRecordAppearance()
        }
    }

    private fun resetDebugRecordAppearance() {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                preferences.withDefaultRecordDebugValues()
            }
        }
    }

    private fun updateDebugRecordAppearance(
        field: DebugRecordAppearanceField,
        value: Int,
    ) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                when (field) {
                    DebugRecordAppearanceField.GLOW_LIGHT ->
                        if (preferences.debugRecordGlowLightOpacity == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordGlowLightOpacity = value)
                        }

                    DebugRecordAppearanceField.GLOW_DARK ->
                        if (preferences.debugRecordGlowDarkOpacity == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordGlowDarkOpacity = value)
                        }

                    DebugRecordAppearanceField.GLOW_HIGH_CONTRAST_DARK ->
                        if (preferences.debugRecordGlowHighContrastDarkOpacity == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordGlowHighContrastDarkOpacity = value)
                        }

                    DebugRecordAppearanceField.SHADOW_LIGHT ->
                        if (preferences.debugRecordShadowLightOpacity == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordShadowLightOpacity = value)
                        }

                    DebugRecordAppearanceField.SHADOW_DARK ->
                        if (preferences.debugRecordShadowDarkOpacity == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordShadowDarkOpacity = value)
                        }

                    DebugRecordAppearanceField.SHADOW_HIGH_CONTRAST_DARK ->
                        if (preferences.debugRecordShadowHighContrastDarkOpacity == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordShadowHighContrastDarkOpacity = value)
                        }

                    DebugRecordAppearanceField.SHADOW_BLUR_LIGHT ->
                        if (preferences.debugRecordShadowBlurLightDp == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordShadowBlurLightDp = value)
                        }

                    DebugRecordAppearanceField.SHADOW_BLUR_DARK ->
                        if (preferences.debugRecordShadowBlurDarkDp == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordShadowBlurDarkDp = value)
                        }

                    DebugRecordAppearanceField.SHADOW_BLUR_HIGH_CONTRAST_DARK ->
                        if (preferences.debugRecordShadowBlurHighContrastDarkDp == value) {
                            preferences
                        } else {
                            preferences.copy(debugRecordShadowBlurHighContrastDarkDp = value)
                        }
                }
            }
        }
    }

    private fun showDialog(value: AppearancePreferenceDialog?) {
        stateInternal.update { it.copy(showDialog = value) }
    }

    private fun toggleDarkTheme() {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(
                    themeConfig = if (it.themeConfig == ThemeConfig.ON) {
                        ThemeConfig.OFF
                    } else {
                        ThemeConfig.ON
                    },
                )
            }
        }
    }

    private fun updateThemeConfig(themeConfig: ThemeConfig) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(themeConfig = themeConfig)
            }
        }
    }

    private fun updateAppTheme(theme: AppTheme) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(
                    appTheme = theme,
                    useDynamicColors = theme == AppTheme.DYNAMIC,
                )
            }
        }
    }

    private fun toggleUseHighContrastDarkTheme() {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences {
                it.copy(useHighContrastDarkTheme = !it.useHighContrastDarkTheme)
            }
        }
    }

    private fun toggleTopLevelDestination(name: String) {
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                val hidden = preferences.hiddenTopLevelDestinations
                when {
                    // 已隐藏 -> 重新显示该按钮
                    name in hidden -> preferences.copy(
                        hiddenTopLevelDestinations = hidden - name,
                    )
                    // 底栏至少保留一个内容按钮：只剩最后一个可见时拒绝再隐藏
                    hidden.size >= TOGGLABLE_DESTINATION_NAMES.size - 1 -> preferences
                    else -> preferences.copy(
                        hiddenTopLevelDestinations = hidden + name,
                    )
                }
            }
        }
    }

    private fun updateTopLevelDestinationOrder(order: List<String>) {
        val sanitized = order.filter { it in TOGGLABLE_DESTINATION_NAMES }.distinct()
            .let { requested ->
                requested + DEFAULT_TOGLABLE_DESTINATION_ORDER.filterNot { it in requested }
            }
        // 只更新当前页面的草稿。连续拖动时不能写全局偏好，否则首页底栏会立刻重组，
        // 甚至在设置页仍处于深层导航时改变起始 tab 和返回栈。
        stateInternal.update { it.copy(draftTopLevelDestinationOrder = sanitized) }
    }

    private fun navigateUp() {
        if (navigateUpInProgress) return
        navigateUpInProgress = true
        viewModelScope.launch {
            val sanitized = stateInternal.value.draftTopLevelDestinationOrder
            val currentContentOrder = preferencesRepository.applicationPreferences.value
                .topLevelDestinationOrder
                .filter { it in TOGGLABLE_DESTINATION_NAMES }
            if (sanitized != null && sanitized != currentContentOrder) {
                preferencesRepository.updateApplicationPreferences { preferences ->
                    // 保留旧数据里可能存在的未知项，正常情况下只有四个内容按钮。
                    val others = preferences.topLevelDestinationOrder.filterNot {
                        it in TOGGLABLE_DESTINATION_NAMES
                    }
                    preferences.copy(
                        topLevelDestinationOrder = sanitized + others,
                    )
                }
            }
            output.navigateUp()
        }
    }
}

@Stable
data class AppearancePreferencesUiState(
    val showDialog: AppearancePreferenceDialog? = null,
    val preferences: ApplicationPreferences = ApplicationPreferences(),
    val draftTopLevelDestinationOrder: List<String>? = null,
)

sealed interface AppearancePreferencesEvent {
    data object NavigateUp : AppearancePreferencesEvent

    data class ShowDialog(val value: AppearancePreferenceDialog?) : AppearancePreferencesEvent
    data object ToggleDarkTheme : AppearancePreferencesEvent
    data class UpdateThemeConfig(val themeConfig: ThemeConfig) : AppearancePreferencesEvent
    data class UpdateAppTheme(val theme: AppTheme) : AppearancePreferencesEvent
    data object ToggleUseHighContrastDarkTheme : AppearancePreferencesEvent
    data class ToggleTopLevelDestination(val name: String) : AppearancePreferencesEvent
    data class UpdateTopLevelDestinationOrder(val order: List<String>) : AppearancePreferencesEvent
    data class UpdateDebugRecordAppearance(
        val field: DebugRecordAppearanceField,
        val value: Int,
    ) : AppearancePreferencesEvent

    data object ResetDebugRecordAppearance : AppearancePreferencesEvent
}

/** 临时调试：唱片光效参数项。 */
enum class DebugRecordAppearanceField {
    GLOW_LIGHT,
    GLOW_DARK,
    GLOW_HIGH_CONTRAST_DARK,
    SHADOW_LIGHT,
    SHADOW_DARK,
    SHADOW_HIGH_CONTRAST_DARK,
    SHADOW_BLUR_LIGHT,
    SHADOW_BLUR_DARK,
    SHADOW_BLUR_HIGH_CONTRAST_DARK,
}

sealed interface AppearancePreferenceDialog {
    data object Theme : AppearancePreferenceDialog
    data object RecordDebug : AppearancePreferenceDialog
}
