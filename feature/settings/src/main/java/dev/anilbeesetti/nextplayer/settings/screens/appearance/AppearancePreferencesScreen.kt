package dev.anilbeesetti.nextplayer.settings.screens.appearance

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.ThemeConfig
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.ClickablePreferenceItem
import dev.anilbeesetti.nextplayer.core.ui.components.DoneButton
import dev.anilbeesetti.nextplayer.core.ui.components.ListSectionTitle
import dev.anilbeesetti.nextplayer.core.ui.components.NextDialog
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.components.PreferenceSwitch
import dev.anilbeesetti.nextplayer.core.ui.components.PreferenceSwitchWithDivider
import dev.anilbeesetti.nextplayer.core.ui.components.RadioTextButton
import dev.anilbeesetti.nextplayer.core.ui.components.rememberTvListFocusRequester
import dev.anilbeesetti.nextplayer.core.ui.components.tvFocusDown
import dev.anilbeesetti.nextplayer.core.ui.components.tvListFocus
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.settings.composables.OptionsDialog
import dev.anilbeesetti.nextplayer.settings.extensions.name
import kotlin.math.roundToInt
import sh.calvin.reorderable.ReorderableColumn

@Composable
fun AppearancePreferencesScreen(viewModel: AppearancePreferencesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    AppearancePreferencesScreenContent(
        state = state,
        onAction = viewModel::onAction,
    )
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun AppearancePreferencesScreenContent(
    state: AppearancePreferencesUiState,
    onAction: (AppearancePreferencesEvent) -> Unit,
) {
    val listFocusRequester = rememberTvListFocusRequester()
    val hapticFeedback = LocalHapticFeedback.current
    BackHandler(enabled = state.showDialog == null) {
        onAction(AppearancePreferencesEvent.NavigateUp)
    }
    Scaffold(
        topBar = {
            NextTopAppBar(
                title = stringResource(id = R.string.appearance_name),
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = {
                            onAction(AppearancePreferencesEvent.NavigateUp)
                        },
                        modifier = Modifier.tvFocusDown(target = listFocusRequester),
                    ) {
                        Icon(
                            imageVector = NextIcons.ArrowBack,
                            contentDescription = stringResource(id = R.string.navigate_up),
                        )
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(state = rememberScrollState())
                .tvListFocus(focusRequester = listFocusRequester)
                .padding(paddingValues = innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            ListSectionTitle(text = stringResource(id = R.string.appearance_name))
            Column(
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                PreferenceSwitchWithDivider(
                    title = stringResource(id = R.string.dark_theme),
                    description = state.preferences.themeConfig.name(),
                    isChecked = state.preferences.themeConfig == ThemeConfig.ON,
                    onChecked = { onAction(AppearancePreferencesEvent.ToggleDarkTheme) },
                    icon = NextIcons.DarkMode,
                    onClick = {
                        onAction(
                            AppearancePreferencesEvent.ShowDialog(
                                value = AppearancePreferenceDialog.Theme,
                            ),
                        )
                    },
                    isFirstItem = true,
                )
                if (state.preferences.showLegacyShelfImport) {
                    PreferenceSwitchWithDivider(
                        title = stringResource(R.string.high_contrast_dark_theme),
                        description = stringResource(R.string.high_contrast_dark_theme_desc),
                        icon = NextIcons.Contrast,
                        isChecked = state.preferences.useHighContrastDarkTheme,
                        onClick = {
                            onAction(AppearancePreferencesEvent.ToggleUseHighContrastDarkTheme)
                        },
                    )
                    ClickablePreferenceItem(
                        title = "调试：唱片光效",
                        description = "调整光斑与投影参数",
                        icon = NextIcons.Sensitivity,
                        onClick = {
                            onAction(
                                AppearancePreferencesEvent.ShowDialog(
                                    AppearancePreferenceDialog.RecordDebug,
                                ),
                            )
                        },
                        isLastItem = true,
                    )
                } else {
                    PreferenceSwitch(
                        title = stringResource(R.string.high_contrast_dark_theme),
                        description = stringResource(R.string.high_contrast_dark_theme_desc),
                        icon = NextIcons.Contrast,
                        isChecked = state.preferences.useHighContrastDarkTheme,
                        onClick = {
                            onAction(AppearancePreferencesEvent.ToggleUseHighContrastDarkTheme)
                        },
                        isLastItem = true,
                    )
                }
            }

            ListSectionTitle(text = stringResource(R.string.app_theme))
            val darkThemePreview = when (state.preferences.themeConfig) {
                ThemeConfig.SYSTEM -> isSystemInDarkTheme()
                ThemeConfig.OFF -> false
                ThemeConfig.ON -> true
            }
            AppThemePicker(
                selectedTheme = state.preferences.appTheme,
                darkTheme = darkThemePreview,
                onThemeSelected = { theme ->
                    onAction(AppearancePreferencesEvent.UpdateAppTheme(theme))
                },
            )

            // 跟随用户在底栏拖好的顺序：遍历已保存的 topLevelDestinationOrder，取出匹配的可切换
            // 按钮（跳过「更多」）；顺序里缺失的兜底补到末尾（sanitize 后理论上不会缺）。
            val navBarToggleByName = navBarToggles.associateBy { it.name }
            val orderedNavBarNames = state.draftTopLevelDestinationOrder
                ?: state.preferences.topLevelDestinationOrder
            val orderedNavBarToggles = buildList {
                orderedNavBarNames.forEach { name ->
                    navBarToggleByName[name]?.let { add(it) }
                }
                navBarToggles.forEach { if (it !in this) add(it) }
            }
            ListSectionTitle(text = stringResource(id = R.string.nav_bar_buttons))
            ReorderableColumn(
                list = orderedNavBarToggles,
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                onSettle = { fromIndex, toIndex ->
                    val reordered = orderedNavBarToggles.toMutableList().apply {
                        add(toIndex, removeAt(fromIndex))
                    }
                    onAction(
                        AppearancePreferencesEvent.UpdateTopLevelDestinationOrder(
                            order = reordered.map { it.name },
                        ),
                    )
                },
                onMove = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                },
            ) { index, toggle, isDragging ->
                val isVisible = toggle.name !in state.preferences.hiddenTopLevelDestinations
                // 底栏至少保留一个内容按钮：当前可见且已是最后一个可见按钮时，禁止再关闭
                val isLastVisible = isVisible &&
                    state.preferences.hiddenTopLevelDestinations.size >= orderedNavBarToggles.size - 1
                // ReorderableColumnScope 只有 .ReorderableItem {}，它的 lambda 接收者才是 ReorderableListItemScope（有 draggableHandle）。
                this.ReorderableItem {
                    val dragHandleModifier = Modifier.draggableHandle(
                        onDragStarted = {
                            hapticFeedback.performHapticFeedback(
                                HapticFeedbackType.GestureThresholdActivate,
                            )
                        },
                        onDragStopped = {
                            hapticFeedback.performHapticFeedback(
                                HapticFeedbackType.GestureEnd,
                            )
                        },
                    )
                    PreferenceSwitch(
                        title = stringResource(id = toggle.labelRes),
                        icon = toggle.icon,
                        isChecked = isVisible,
                        enabled = !isLastVisible,
                        onClick = {
                            onAction(
                                AppearancePreferencesEvent.ToggleTopLevelDestination(
                                    name = toggle.name,
                                ),
                            )
                        },
                        isFirstItem = index == 0,
                        isLastItem = index == orderedNavBarToggles.lastIndex,
                        modifier = Modifier.graphicsLayer {
                            scaleX = if (isDragging) 1.02f else 1f
                            scaleY = if (isDragging) 1.02f else 1f
                        },
                        leadingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .then(dragHandleModifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = NextIcons.DragHandle,
                                        contentDescription = stringResource(
                                            R.string.reorder_nav_bar_item,
                                        ),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = toggle.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        },
                    )
                }
            }

        }

        state.showDialog?.let { showDialog ->
            when (showDialog) {
                AppearancePreferenceDialog.Theme -> {
                    OptionsDialog(
                        text = stringResource(id = R.string.dark_theme),
                        onDismissClick = {
                            onAction(AppearancePreferencesEvent.ShowDialog(value = null))
                        },
                    ) {
                        items(ThemeConfig.entries.toTypedArray()) {
                            RadioTextButton(
                                text = it.name(),
                                selected = (it == state.preferences.themeConfig),
                                onClick = {
                                    onAction(
                                        AppearancePreferencesEvent.UpdateThemeConfig(
                                            themeConfig = it,
                                        ),
                                    )
                                    onAction(AppearancePreferencesEvent.ShowDialog(value = null))
                                },
                            )
                        }
                    }
                }

                AppearancePreferenceDialog.RecordDebug -> {
                    RecordDebugDialog(
                        preferences = state.preferences,
                        onAction = onAction,
                        onDismiss = {
                            onAction(AppearancePreferencesEvent.ShowDialog(value = null))
                        },
                    )
                }
            }
        }
    }
}

/** 底栏可隐藏的 4 个按钮；name 对应 app 模块 TopLevelDestination 的枚举名，「更多」固定不隐藏。 */
private data class NavBarToggle(
    val name: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
)

private val navBarToggles = listOf(
    NavBarToggle(name = "MEDIA", labelRes = R.string.nav_videos, icon = NextIcons.Video),
    NavBarToggle(name = "MUSIC", labelRes = R.string.music, icon = NextIcons.Audio),
    NavBarToggle(name = "IMAGES", labelRes = R.string.images, icon = NextIcons.Image),
    NavBarToggle(name = "BOOKS", labelRes = R.string.books, icon = NextIcons.Books),
)

@Composable
private fun RecordDebugDialog(
    preferences: ApplicationPreferences,
    onAction: (AppearancePreferencesEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    NextDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "调试：唱片光效") },
        content = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                RecordDebugDialogSlider(
                    label = "模糊光斑不透明度（浅色）",
                    value = preferences.debugRecordGlowLightOpacity,
                    unit = "%",
                    valueRange = 0f..100f,
                    field = DebugRecordAppearanceField.GLOW_LIGHT,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "模糊光斑不透明度（深色）",
                    value = preferences.debugRecordGlowDarkOpacity,
                    unit = "%",
                    valueRange = 0f..100f,
                    field = DebugRecordAppearanceField.GLOW_DARK,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "模糊光斑不透明度（高对比深色）",
                    value = preferences.debugRecordGlowHighContrastDarkOpacity,
                    unit = "%",
                    valueRange = 0f..100f,
                    field = DebugRecordAppearanceField.GLOW_HIGH_CONTRAST_DARK,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "唱片底部投影不透明度（浅色）",
                    value = preferences.debugRecordShadowLightOpacity,
                    unit = "%",
                    valueRange = 0f..100f,
                    field = DebugRecordAppearanceField.SHADOW_LIGHT,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "唱片底部投影不透明度（深色）",
                    value = preferences.debugRecordShadowDarkOpacity,
                    unit = "%",
                    valueRange = 0f..100f,
                    field = DebugRecordAppearanceField.SHADOW_DARK,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "唱片底部投影不透明度（高对比深色）",
                    value = preferences.debugRecordShadowHighContrastDarkOpacity,
                    unit = "%",
                    valueRange = 0f..100f,
                    field = DebugRecordAppearanceField.SHADOW_HIGH_CONTRAST_DARK,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "唱片底部投影模糊（浅色）",
                    value = preferences.debugRecordShadowBlurLightDp,
                    unit = " dp",
                    valueRange = 0f..40f,
                    field = DebugRecordAppearanceField.SHADOW_BLUR_LIGHT,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "唱片底部投影模糊（深色）",
                    value = preferences.debugRecordShadowBlurDarkDp,
                    unit = " dp",
                    valueRange = 0f..40f,
                    field = DebugRecordAppearanceField.SHADOW_BLUR_DARK,
                    onAction = onAction,
                )
                RecordDebugDialogSlider(
                    label = "唱片底部投影模糊（高对比深色）",
                    value = preferences.debugRecordShadowBlurHighContrastDarkDp,
                    unit = " dp",
                    valueRange = 0f..40f,
                    field = DebugRecordAppearanceField.SHADOW_BLUR_HIGH_CONTRAST_DARK,
                    onAction = onAction,
                )
                FilledTonalButton(
                    onClick = {
                        onAction(AppearancePreferencesEvent.ResetDebugRecordAppearance)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "重置为默认值")
                }
            }
        },
        confirmButton = {
            DoneButton(onClick = onDismiss)
        },
    )
}

@Composable
private fun RecordDebugDialogSlider(
    label: String,
    value: Int,
    unit: String,
    valueRange: ClosedFloatingPointRange<Float>,
    field: DebugRecordAppearanceField,
    onAction: (AppearancePreferencesEvent) -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
    )
    Slider(
        value = value.toFloat(),
        onValueChange = {
            onAction(
                AppearancePreferencesEvent.UpdateDebugRecordAppearance(
                    field = field,
                    value = it.roundToInt(),
                ),
            )
        },
        valueRange = valueRange,
    )
    Text(
        text = "$value$unit",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
}

@PreviewLightDark
@Composable
private fun AppearancePreferencesScreenPreview() {
    NextPlayerTheme {
        AppearancePreferencesScreenContent(
            state = AppearancePreferencesUiState(),
            onAction = {},
        )
    }
}
