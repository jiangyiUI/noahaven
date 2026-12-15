package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderPageTurn
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderSettings
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderTheme
import dev.anilbeesetti.nextplayer.feature.books.reader.displayName

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PdfReaderSettingsSheet(
    theme: ReaderTheme,
    settings: ReaderSettings,
    customThemes: List<ReaderTheme.Custom>,
    pendingThemeImagePath: String?,
    onSettingsChange: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onSaveTheme: (ReaderTheme.Custom) -> Unit,
    onDeleteTheme: (String) -> Unit,
    onPickThemeImage: () -> Unit,
    onClearPendingImage: () -> Unit,
    onDismiss: () -> Unit,
    onEditTheme: (ReaderTheme.Custom) -> Unit,
    onCreateTheme: (Boolean) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = theme.surface,
        contentColor = theme.panelText,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = theme.panelSub) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 64.dp),
        ) {
            PdfSectionLabel(stringResource(R.string.reader_brightness), theme)
            Spacer(Modifier.height(8.dp))
            var brightness by remember(settings.brightness) { mutableFloatStateOf(settings.brightness) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Slider(
                    value = brightness,
                    onValueChange = { brightness = it },
                    onValueChangeFinished = {
                        onSettingsChange { current -> current.copy(brightness = brightness) }
                    },
                    valueRange = 0f..1f,
                    steps = settings.brightnessSteps,
                    colors = pdfSliderColors(theme),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (brightness <= 0.02f) {
                        stringResource(R.string.reader_brightness_follow)
                    } else {
                        "${(brightness * 100).toInt()}%"
                    },
                    color = theme.panelSub,
                    fontSize = 14.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            PdfSectionLabel(stringResource(R.string.reader_theme_light), theme, top = 16.dp)
            Spacer(Modifier.height(8.dp))
            PdfThemeRow(
                themes = ReaderTheme.builtIns.filterNot { it.isDark } + customThemes.filterNot { it.isDark },
                selectedKey = settings.lightTheme.storageKey,
                theme = theme,
                onSelect = { selected ->
                    onSettingsChange { it.copy(lightTheme = selected) }
                },
                onEdit = onEditTheme,
                onAdd = { onCreateTheme(false) },
            )
            PdfSectionLabel(stringResource(R.string.reader_theme_dark), theme, top = 16.dp)
            Spacer(Modifier.height(8.dp))
            PdfThemeRow(
                themes = ReaderTheme.builtIns.filter { it.isDark } + customThemes.filter { it.isDark },
                selectedKey = settings.darkTheme.storageKey,
                theme = theme,
                onSelect = { selected ->
                    onSettingsChange { it.copy(darkTheme = selected) }
                },
                onEdit = onEditTheme,
                onAdd = { onCreateTheme(true) },
            )

            PdfSectionLabel(stringResource(R.string.reader_page_turn), theme, top = 16.dp)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                listOf(ReaderPageTurn.VERTICAL, ReaderPageTurn.SLIDE, ReaderPageTurn.NONE).forEach { mode ->
                    // 旧的覆盖/仿真只映射到本阅读器支持的无动画模式；打开 PDF 时不自动改写全局设置。
                    val selected = when (mode) {
                        ReaderPageTurn.NONE -> settings.pageTurn == ReaderPageTurn.NONE ||
                            settings.pageTurn == ReaderPageTurn.COVER ||
                            settings.pageTurn == ReaderPageTurn.CURL
                        else -> settings.pageTurn == mode
                    }
                    PdfOptionChip(
                        text = stringResource(mode.labelRes),
                        selected = selected,
                        theme = theme,
                    ) {
                        if (settings.pageTurn != mode) {
                            onSettingsChange { it.copy(pageTurn = mode) }
                        }
                    }
                }
            }

            PdfSectionLabel(stringResource(R.string.reader_operation), theme, top = 16.dp)
            Spacer(Modifier.height(4.dp))
            PdfSwitchRow(
                label = stringResource(R.string.reader_one_hand_mode),
                description = stringResource(R.string.reader_one_hand_mode_desc),
                checked = settings.oneHandMode,
                theme = theme,
            ) { checked -> onSettingsChange { it.copy(oneHandMode = checked) } }

            PdfSectionLabel(stringResource(R.string.reader_appearance), theme, top = 16.dp)
            Spacer(Modifier.height(4.dp))
            PdfSwitchRow(
                label = stringResource(R.string.reader_show_chapter_title),
                checked = settings.showChapterTitle,
                theme = theme,
            ) { checked -> onSettingsChange { it.copy(showChapterTitle = checked) } }
            PdfSwitchRow(
                label = stringResource(R.string.reader_show_time_battery),
                checked = settings.showTimeBattery,
                theme = theme,
            ) { checked -> onSettingsChange { it.copy(showTimeBattery = checked) } }
        }
    }
}

@Composable
private fun PdfSectionLabel(text: String, theme: ReaderTheme, top: androidx.compose.ui.unit.Dp = 0.dp) {
    Text(
        text = text,
        style = TextStyle(
            color = theme.panelSub,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = top)
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun PdfOptionChip(text: String, selected: Boolean, theme: ReaderTheme, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(
                color = if (selected) theme.accentContainer else theme.surfaceVariant,
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = if (selected) theme.onAccentContainer else theme.panelSub,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
        )
    }
}

@Composable
private fun PdfThemeRow(
    themes: List<ReaderTheme>,
    selectedKey: String,
    theme: ReaderTheme,
    onSelect: (ReaderTheme) -> Unit,
    onEdit: (ReaderTheme.Custom) -> Unit,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        themes.forEach { item ->
            val selected = item.storageKey == selectedKey
            val longClick = (item as? ReaderTheme.Custom)?.let { custom ->
                { onEdit(custom) }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .then(
                        if (longClick != null) {
                            Modifier.combinedClickable(
                                onClick = { onSelect(item) },
                                onLongClick = longClick,
                            )
                        } else {
                            Modifier.clickable { onSelect(item) }
                        },
                    )
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(item.background),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .background(item.text.copy(alpha = 0.85f), CircleShape),
                    )
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(13.dp))
                                .background(item.accent.copy(alpha = 0.20f)),
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = item.displayName(),
                    style = TextStyle(
                        color = if (selected) item.accent else theme.panelSub,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    ),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clickable(onClick = onAdd)
                .padding(horizontal = 2.dp, vertical = 2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(theme.surfaceVariant, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = NextIcons.Add,
                    contentDescription = stringResource(R.string.reader_theme_custom),
                    tint = theme.panelSub,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = stringResource(R.string.reader_theme_custom),
                style = TextStyle(color = theme.panelSub, fontSize = 10.5.sp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PdfSwitchRow(
    label: String,
    checked: Boolean,
    theme: ReaderTheme,
    description: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = TextStyle(color = theme.panelText, fontSize = 16.sp))
            if (description != null) {
                Text(
                    text = description,
                    style = TextStyle(color = theme.panelSub, fontSize = 12.sp),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = theme.onAccent,
                checkedTrackColor = theme.accent,
                checkedBorderColor = theme.accent,
                checkedIconColor = theme.accent,
                uncheckedThumbColor = theme.panelSub,
                uncheckedTrackColor = theme.surfaceVariant,
                uncheckedBorderColor = theme.outline,
                uncheckedIconColor = theme.surfaceVariant,
            ),
        )
    }
}

@Composable
private fun pdfSliderColors(theme: ReaderTheme) = SliderDefaults.colors(
    thumbColor = theme.accent,
    activeTrackColor = theme.accent,
    inactiveTrackColor = theme.surfaceVariant,
)
