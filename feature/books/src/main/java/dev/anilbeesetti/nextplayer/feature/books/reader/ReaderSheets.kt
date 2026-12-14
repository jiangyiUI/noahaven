package dev.anilbeesetti.nextplayer.feature.books.reader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.model.Bookmark
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderTocSheet(
    theme: ReaderTheme,
    content: BookContent,
    currentChapter: Int,
    readChapters: Set<Int>,
    bookmarks: List<Bookmark>,
    onSelectChapter: (Int) -> Unit,
    onOpenBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onRechapter: () -> Unit,
    onRemoveChapter: (Int) -> Unit,
    removable: Boolean,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    // 不记忆排序，重新打开目录时回到正序。
    var descending by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = theme.surface,
        contentColor = theme.panelText,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = theme.panelSub) },
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 右侧留窄一点，给滚动条留出更靠边、更好按的位置。
                .padding(start = 20.dp, end = 12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReaderSheetTab(
                        label = stringResource(R.string.reader_toc),
                        selected = tab == 0,
                        theme = theme,
                        onClick = { tab = 0 },
                    )
                    ReaderSheetTab(
                        label = stringResource(R.string.reader_bookmarks),
                        selected = tab == 1,
                        theme = theme,
                        onClick = { tab = 1 },
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(theme.accent.copy(alpha = 0.12f))
                        .clickable { descending = !descending }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (descending) "倒序" else "正序",
                        style = TextStyle(
                            color = theme.accent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(theme.accent.copy(alpha = 0.12f))
                        .clickable(onClick = onRechapter)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = NextIcons.Update,
                        contentDescription = null,
                        tint = theme.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "重新分章",
                        style = TextStyle(
                            color = theme.accent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
            when (tab) {
                0 -> ReaderChapterList(
                    theme = theme,
                    content = content,
                    currentChapter = currentChapter,
                    readChapters = readChapters,
                    descending = descending,
                    removable = removable,
                    onSelect = onSelectChapter,
                    onRemove = onRemoveChapter,
                )
                else -> ReaderBookmarkList(
                    theme = theme,
                    bookmarks = bookmarks,
                    onOpen = onOpenBookmark,
                    onDelete = onDeleteBookmark,
                )
            }
        }
    }
}

@Composable
private fun ReaderSheetTab(
    label: String,
    selected: Boolean,
    theme: ReaderTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 照抄书籍页顶部 BookTabRow：纯文字 tab，无胶囊背景、无点击涟漪；
    // 选中 = 粗体深色（panelText），未选中 = 中灰（panelSub）。tab 间距由父 Row 的 spacedBy 控制。
    Text(
        text = label,
        maxLines = 1,
        style = TextStyle(
            color = if (selected) theme.panelText else theme.panelSub,
            fontSize = if (selected) 18.sp else 16.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        ),
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
    )
}

@Composable
private fun ReaderChapterList(
    theme: ReaderTheme,
    content: BookContent,
    currentChapter: Int,
    readChapters: Set<Int>,
    descending: Boolean,
    removable: Boolean,
    onSelect: (Int) -> Unit,
    onRemove: (Int) -> Unit,
) {
    val canRemove = removable && content.chapters.size > 1
    val total = content.chapters.size
    val displayChapters = if (descending) content.chapters.asReversed() else content.chapters
    val currentDisplayIndex = if (currentChapter in 0 until total) {
        if (descending) total - 1 - currentChapter else currentChapter
    } else {
        -1
    }
    val listState = rememberLazyListState()
    // 只在目录首次打开和切换排序时定位当前章。删除前面的章节后，当前章的下标会前移，
    // 若监听 currentDisplayIndex 会把正在连续删除章节的列表强行拉回阅读位置。
    // 故意用 scrollToItem 而不是 animateScrollToItem：上千章的列表动画滚动会非常慢且卡顿。
    LaunchedEffect(descending) {
        if (currentDisplayIndex >= 0) {
            listState.scrollToItem(currentDisplayIndex)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp),
    ) {
        LazyColumn(
            state = listState,
            // 补回 8dp，让章节行的宽度和左边距保持不变，滚动条独占右侧空出来的窄条。
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(displayChapters) { displayIndex, chapter ->
                // 倒序时列表位置和真实章节索引相反，序号、选中、删除都按真实索引来。
                val index = if (descending) total - 1 - displayIndex else displayIndex
                val selected = index == currentChapter
                // 已读章节照抄视频「已播完」的样式：文字降到 60% 不透明度；当前章保持高亮不受影响。
                val readAlpha = if (index in readChapters && !selected) 0.6f else 1f
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) theme.accent.copy(alpha = 0.10f) else Color.Transparent)
                        .clickable { onSelect(index) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${index + 1}",
                        style = TextStyle(
                            color = if (selected) theme.accent else theme.panelSub.copy(alpha = readAlpha),
                            fontSize = 13.sp,
                        ),
                        modifier = Modifier.width(36.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        val chapterTitle = if (chapter.title.isBlank()) {
                            stringResource(R.string.reader_untitled_chapter)
                        } else {
                            chapter.title
                        }
                        Text(
                            text = chapterTitle,
                            style = TextStyle(
                                color = if (selected) theme.accent else theme.panelText.copy(alpha = readAlpha),
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val percent = if (content.totalChars > 0) {
                            chapter.startChar * 100 / content.totalChars
                        } else {
                            0
                        }
                        Text(
                            text = "$percent%",
                            style = TextStyle(
                                color = theme.panelSub.copy(alpha = readAlpha),
                                fontSize = 11.sp,
                            ),
                        )
                    }
                    if (canRemove) {
                        IconButton(onClick = { onRemove(index) }) {
                            Icon(
                                imageVector = NextIcons.Delete,
                                contentDescription = stringResource(R.string.reader_chapter_delete),
                                tint = theme.panelSub,
                            )
                        }
                    }
                }
            }
        }
        Box(modifier = Modifier.padding(bottom = 24.dp)) {
            ReaderChapterScrollBar(
                listState = listState,
                theme = theme,
                modifier = Modifier.fillMaxSize(),
            )
        }
        ReaderLocateButton(
            listState = listState,
            currentDisplayIndex = currentDisplayIndex,
            theme = theme,
            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 24.dp),
        )
    }
}

/**
 * 左下角的定位按钮：当前章还在屏幕内时不显示，滚走后才出现，点一下立刻回到当前章。
 */
@Composable
private fun ReaderLocateButton(
    listState: LazyListState,
    currentDisplayIndex: Int,
    theme: ReaderTheme,
    modifier: Modifier = Modifier,
) {
    if (currentDisplayIndex < 0) return
    val info = listState.layoutInfo
    // 首帧还没完成布局时先不显示，避免打开目录瞬间闪一下按钮。
    if (info.totalItemsCount == 0) return
    if (info.visibleItemsInfo.any { it.index == currentDisplayIndex }) return
    val scope = rememberCoroutineScope()
    Box(
        modifier = modifier
            .padding(start = 4.dp, bottom = 8.dp)
            .size(40.dp)
            .clip(CircleShape)
            .background(theme.accent.copy(alpha = 0.15f))
            .clickable { scope.launch { listState.scrollToItem(currentDisplayIndex) } },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = NextIcons.MyLocation,
            contentDescription = "定位到当前章节",
            tint = theme.accent,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * 目录右侧的拖动条：只占一条窄边，避免遮挡章节行的内容和删除按钮。
 * 内容不足一屏时不显示；在轨道上拖动会按比例跳到对应章节。
 */
@Composable
private fun ReaderChapterScrollBar(
    listState: LazyListState,
    theme: ReaderTheme,
    modifier: Modifier = Modifier,
) {
    val info = listState.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo
    if (total <= 0 || visible.isEmpty() || total <= visible.size) return

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var trackHeightPx by remember { mutableFloatStateOf(0f) }

    val visibleFraction = (visible.size.toFloat() / total).coerceIn(0.02f, 1f)
    val maxFirst = (total - visible.size).coerceAtLeast(1)
    val progress = (visible.first().index.toFloat() / maxFirst).coerceIn(0f, 1f)
    val thumbHeightPx = (trackHeightPx * visibleFraction)
        .coerceAtLeast(with(density) { 24.dp.toPx() })
    val thumbOffsetPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f) * progress

    fun scrollToFraction(y: Float) {
        if (trackHeightPx <= 0f) return
        val target = ((y / trackHeightPx) * total).toInt().coerceIn(0, total - 1)
        scope.launch { listState.scrollToItem(target) }
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                // 视觉只有几 dp，但触摸区域放宽到 24dp，方便按住拖动。
                .width(24.dp)
                .fillMaxHeight()
                // 底部圆角安全边距，避免 thumb 画到 sheet 圆角弧线之下
                .padding(bottom = 8.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat() }
                .pointerInput(total, trackHeightPx) {
                    // 按下就立刻接管手势并持续消费事件，避免拖到底部后残余的向下滑动
                    // 被 ModalBottomSheet 的关闭手势抢走，导致目录被关掉。
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        scrollToFraction(down.position.y)
                        var change = down
                        while (change.pressed) {
                            change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            scrollToFraction(change.position.y)
                        }
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 2.dp, top = 2.dp, bottom = 2.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(theme.panelSub.copy(alpha = 0.10f)),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 1.dp)
                    .width(5.dp)
                    .height(with(density) { thumbHeightPx.toDp() })
                    .offset(y = with(density) { thumbOffsetPx.toDp() })
                    .clip(CircleShape)
                    .background(theme.panelSub.copy(alpha = 0.38f)),
            )
        }
    }
}

@Composable
private fun ReaderBookmarkList(
    theme: ReaderTheme,
    bookmarks: List<Bookmark>,
    onOpen: (Bookmark) -> Unit,
    onDelete: (Long) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.reader_bookmarks_empty),
                style = TextStyle(color = theme.panelSub, fontSize = 14.sp),
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 8.dp)
            .heightIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(bookmarks) { index, bookmark ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Transparent)
                    .clickable { onOpen(bookmark) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${index + 1}",
                    style = TextStyle(color = theme.panelSub, fontSize = 13.sp),
                    modifier = Modifier.width(36.dp),
                )
                val chapterTitle = bookmark.chapterTitle.ifBlank {
                    stringResource(R.string.reader_untitled_chapter)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bookmark.previewText,
                        style = TextStyle(
                            color = theme.panelText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$chapterTitle · ${(bookmark.percent * 100).toInt()}%",
                        style = TextStyle(color = theme.panelSub, fontSize = 12.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onDelete(bookmark.id) }) {
                    Icon(
                        imageVector = NextIcons.Delete,
                        contentDescription = stringResource(R.string.reader_bookmark_delete),
                        tint = theme.panelSub,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsSheet(
    theme: ReaderTheme,
    settings: ReaderSettings,
    customFonts: List<ReaderCustomFont>,
    customThemes: List<ReaderTheme.Custom>,
    pendingThemeImagePath: String?,
    onSettingsChange: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onImportFont: (Uri) -> Unit,
    onDeleteFont: (String) -> Unit,
    onSaveTheme: (ReaderTheme.Custom) -> Unit,
    onDeleteTheme: (String) -> Unit,
    onPickThemeImage: (Uri) -> Unit,
    onClearPendingImage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val themeImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) onPickThemeImage(uri)
    }
    // 正在编辑的自定义主题（null = 没在编辑）。
    var editingCustom by remember { mutableStateOf<ReaderTheme.Custom?>(null) }
    // 新建主题的归属（null = 没在新建）。
    var creatingDark by remember { mutableStateOf<Boolean?>(null) }
    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportFont(uri)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            // 字号
            SectionLabel(text = stringResource(R.string.reader_font_size), theme = theme)
            Spacer(modifier = Modifier.height(8.dp))
            var fontSize by remember(settings.fontSizeSp) {
                mutableFloatStateOf(settings.fontSizeSp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "A",
                    style = TextStyle(color = theme.panelSub, fontSize = 14.sp),
                    textAlign = TextAlign.Start,
                    modifier = Modifier.width(18.dp),
                )
                Slider(
                    value = fontSize,
                    onValueChange = { fontSize = it },
                    onValueChangeFinished = {
                        onSettingsChange { current -> current.copy(fontSizeSp = fontSize) }
                    },
                    valueRange = settings.fontSizeMin..settings.fontSizeMax,
                    steps = settings.fontSizeSteps,
                    colors = readerSliderColors(theme),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "A",
                    style = TextStyle(color = theme.panelSub, fontSize = 24.sp),
                    maxLines = 1,
                )
            }

            // 行间距
            SectionLabel(
                text = stringResource(R.string.reader_line_spacing),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            var lineSpacing by remember(settings.lineSpacing) {
                mutableFloatStateOf(settings.lineSpacing)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Slider(
                    value = lineSpacing,
                    onValueChange = { lineSpacing = it },
                    onValueChangeFinished = {
                        onSettingsChange { current -> current.copy(lineSpacing = lineSpacing) }
                    },
                    valueRange = settings.lineSpacingMin..settings.lineSpacingMax,
                    steps = settings.lineSpacingSteps,
                    colors = readerSliderColors(theme),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                SliderValueText(
                    text = "%.1f".format(lineSpacing),
                    theme = theme,
                )
            }

            // 段间距
            SectionLabel(
                text = stringResource(R.string.reader_paragraph_spacing),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            var paragraphSpacing by remember(settings.paragraphSpacing) {
                mutableFloatStateOf(settings.paragraphSpacing)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Slider(
                    value = paragraphSpacing,
                    onValueChange = { paragraphSpacing = it },
                    onValueChangeFinished = {
                        onSettingsChange { current ->
                            current.copy(paragraphSpacing = paragraphSpacing)
                        }
                    },
                    valueRange = settings.paragraphSpacingMin..settings.paragraphSpacingMax,
                    steps = settings.paragraphSpacingSteps,
                    colors = readerSliderColors(theme),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                SliderValueText(
                    text = if (paragraphSpacing <= 0.06f) {
                        stringResource(R.string.reader_spacing_none)
                    } else {
                        "${(paragraphSpacing * 100).toInt()}%"
                    },
                    theme = theme,
                )
            }

            // 左右边距
            SectionLabel(
                text = stringResource(R.string.reader_horizontal_padding),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            var horizontalPadding by remember(settings.horizontalPaddingDp) {
                mutableFloatStateOf(settings.horizontalPaddingDp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Slider(
                    value = horizontalPadding,
                    onValueChange = { horizontalPadding = it },
                    onValueChangeFinished = {
                        onSettingsChange { current ->
                            current.copy(horizontalPaddingDp = horizontalPadding)
                        }
                    },
                    valueRange = settings.horizontalPaddingMin..settings.horizontalPaddingMax,
                    steps = settings.horizontalPaddingSteps,
                    colors = readerSliderColors(theme),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                SliderValueText(
                    text = "${horizontalPadding.toInt()}dp",
                    theme = theme,
                )
            }

            // 亮度
            SectionLabel(
                text = stringResource(R.string.reader_brightness),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            var brightness by remember(settings.brightness) {
                mutableFloatStateOf(settings.brightness)
            }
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
                    colors = readerSliderColors(theme),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                SliderValueText(
                    text = if (brightness <= 0.02f) {
                        stringResource(R.string.reader_brightness_follow)
                    } else {
                        "${(brightness * 100).toInt()}%"
                    },
                    theme = theme,
                )
            }

            // 进度条作用范围
            SectionLabel(
                text = stringResource(R.string.reader_progress_scope),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ReaderProgressScope.entries.forEach { item ->
                    OptionChip(
                        text = stringResource(item.labelRes),
                        selected = settings.progressScope == item,
                        theme = theme,
                        onClick = {
                            onSettingsChange { current -> current.copy(progressScope = item) }
                        },
                    )
                }
            }

            // 浅色主题
            SectionLabel(
                text = stringResource(R.string.reader_theme_light),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                (ReaderTheme.builtIns.filterNot { it.isDark } + customThemes.filterNot { it.isDark })
                    .forEach { item ->
                        ThemeSwatch(
                            theme = item,
                            selected = item.storageKey == settings.lightTheme.storageKey,
                            onSelect = {
                                onSettingsChange { current -> current.copy(lightTheme = item) }
                            },
                            onLongClick = if (item is ReaderTheme.Custom) {
                                { editingCustom = item }
                            } else null,
                        )
                    }
                AddThemeSwatch(theme = theme, onClick = { creatingDark = false })
            }

            // 深色主题
            SectionLabel(
                text = stringResource(R.string.reader_theme_dark),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                (ReaderTheme.builtIns.filter { it.isDark } + customThemes.filter { it.isDark })
                    .forEach { item ->
                        ThemeSwatch(
                            theme = item,
                            selected = item.storageKey == settings.darkTheme.storageKey,
                            onSelect = {
                                onSettingsChange { current -> current.copy(darkTheme = item) }
                            },
                            onLongClick = if (item is ReaderTheme.Custom) {
                                { editingCustom = item }
                            } else null,
                        )
                    }
                AddThemeSwatch(theme = theme, onClick = { creatingDark = true })
            }

            // 翻页方式
            SectionLabel(
                text = stringResource(R.string.reader_page_turn),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                ReaderPageTurn.entries.forEach { item ->
                    OptionChip(
                        text = stringResource(item.labelRes),
                        selected = settings.pageTurn == item,
                        theme = theme,
                        onClick = {
                            onSettingsChange { current -> current.copy(pageTurn = item) }
                        },
                    )
                }
            }

            // 字体：默认 + 导入的字体 + 添加按钮
            SectionLabel(
                text = stringResource(R.string.reader_font_family),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OptionChip(
                    text = stringResource(R.string.reader_font_default),
                    selected = settings.customFontPath == null,
                    theme = theme,
                    onClick = {
                        onSettingsChange { current -> current.copy(customFontPath = null) }
                    },
                )
                customFonts.forEach { font ->
                    FontChip(
                        text = font.displayName,
                        selected = settings.customFontPath == font.path,
                        theme = theme,
                        onClick = {
                            onSettingsChange { current ->
                                current.copy(customFontPath = font.path)
                            }
                        },
                        onLongClick = { onDeleteFont(font.path) },
                    )
                }
                AddFontChip(
                    theme = theme,
                    onClick = { fontPicker.launch(arrayOf("*/*")) },
                )
            }

            // 字重：1–9 对应 100–900
            SectionLabel(
                text = stringResource(R.string.reader_font_weight),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            var fontWeight by remember(settings.fontWeight) {
                mutableFloatStateOf(settings.fontWeight.toFloat())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "A",
                    style = TextStyle(
                        color = theme.panelSub,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Thin,
                    ),
                    textAlign = TextAlign.Start,
                    modifier = Modifier.width(18.dp),
                )
                Slider(
                    value = fontWeight,
                    onValueChange = { fontWeight = it },
                    onValueChangeFinished = {
                        onSettingsChange { current ->
                            current.copy(fontWeight = fontWeight.toInt())
                        }
                    },
                    valueRange = settings.fontWeightMin..settings.fontWeightMax,
                    steps = settings.fontWeightSteps,
                    colors = readerSliderColors(theme),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "A",
                    style = TextStyle(
                        color = theme.panelSub,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                    ),
                    maxLines = 1,
                )
            }

            // 操作
            SectionLabel(
                text = stringResource(R.string.reader_operation),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(4.dp))
            SwitchRow(
                label = stringResource(R.string.reader_one_hand_mode),
                description = stringResource(R.string.reader_one_hand_mode_desc),
                checked = settings.oneHandMode,
                theme = theme,
                onCheckedChange = { checked ->
                    onSettingsChange { current -> current.copy(oneHandMode = checked) }
                },
            )

            // 开关组
            SectionLabel(
                text = stringResource(R.string.reader_appearance),
                theme = theme,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(modifier = Modifier.height(4.dp))
            SwitchRow(
                label = stringResource(R.string.reader_first_line_indent),
                checked = settings.firstLineIndent,
                theme = theme,
                onCheckedChange = { checked ->
                    onSettingsChange { current -> current.copy(firstLineIndent = checked) }
                },
            )
            SwitchRow(
                label = stringResource(R.string.reader_show_chapter_title),
                checked = settings.showChapterTitle,
                theme = theme,
                onCheckedChange = { checked ->
                    onSettingsChange { current -> current.copy(showChapterTitle = checked) }
                },
            )
            SwitchRow(
                label = stringResource(R.string.reader_show_time_battery),
                checked = settings.showTimeBattery,
                theme = theme,
                onCheckedChange = { checked ->
                    onSettingsChange { current -> current.copy(showTimeBattery = checked) }
                },
            )
            SwitchRow(
                label = stringResource(R.string.reader_justify_text),
                checked = settings.justifyText,
                theme = theme,
                onCheckedChange = { checked ->
                    onSettingsChange { current -> current.copy(justifyText = checked) }
                },
            )
        }
    }

    editingCustom?.let { custom ->
        ReaderThemeEditorSheet(
            sheetTheme = theme,
            isDark = custom.isDark,
            initial = custom,
            pendingImagePath = pendingThemeImagePath,
            onPickImage = { themeImagePicker.launch("image/*") },
            onImageConsumed = onClearPendingImage,
            onDismiss = { editingCustom = null },
            onSave = { t -> onSaveTheme(t) },
            onDelete = { k -> onDeleteTheme(k) },
        )
    }
    creatingDark?.let { dark ->
        ReaderThemeEditorSheet(
            sheetTheme = theme,
            isDark = dark,
            initial = null,
            pendingImagePath = pendingThemeImagePath,
            onPickImage = { themeImagePicker.launch("image/*") },
            onImageConsumed = onClearPendingImage,
            onDismiss = { creatingDark = null },
            onSave = { t -> onSaveTheme(t) },
            onDelete = {},
        )
    }
}

@Composable
private fun readerSliderColors(theme: ReaderTheme) = SliderDefaults.colors(
    thumbColor = theme.accent,
    activeTrackColor = theme.accent,
    inactiveTrackColor = theme.surfaceVariant,
    activeTickColor = theme.onAccent,
    inactiveTickColor = theme.accent,
)

@Composable
private fun SectionLabel(
    text: String,
    theme: ReaderTheme,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = TextStyle(
            color = theme.panelSub,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
    )
}

/**
 * 滑块行右侧的数值显示：自然宽度、14sp。
 * 前面固定 8dp 空隙，文字右缘贴着内容区右边，滑块则自动吃掉剩余宽度。
 */
@Composable
private fun SliderValueText(
    text: String,
    theme: ReaderTheme,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = TextStyle(color = theme.panelSub, fontSize = 14.sp),
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    theme: ReaderTheme,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = TextStyle(color = theme.panelText, fontSize = 16.sp),
            )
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
private fun ThemeSwatch(
    theme: ReaderTheme,
    selected: Boolean,
    onSelect: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val swatchModifier = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onSelect, onLongClick = onLongClick)
    } else {
        Modifier.clickable(onClick = onSelect)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = swatchModifier
            .padding(horizontal = 2.dp, vertical = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                // 主题预览色块：故意显示阅读页背景/正文色，不走面板色。
                .background(color = theme.background),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(15.dp)
                    .background(color = theme.text.copy(alpha = 0.85f), shape = CircleShape),
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(13.dp))
                        .background(color = theme.accent.copy(alpha = 0.20f)),
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = theme.displayName(),
            style = TextStyle(
                color = if (selected) theme.accent else theme.panelSub,
                fontSize = 10.5.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 主题行末尾的「+」入口，点击新建对应分组的自定义主题。 */
@Composable
private fun AddThemeSwatch(
    theme: ReaderTheme,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(color = theme.surfaceVariant, shape = RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = NextIcons.Add,
                contentDescription = stringResource(R.string.reader_theme_custom),
                tint = theme.panelSub,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = stringResource(R.string.reader_theme_custom),
            style = TextStyle(
                color = theme.panelSub,
                fontSize = 10.5.sp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    theme: ReaderTheme,
    onClick: () -> Unit,
) {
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

/** 已导入的字体：单击选用，长按删除。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FontChip(
    text: String,
    selected: Boolean,
    theme: ReaderTheme,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .background(
                color = if (selected) theme.accentContainer else theme.surfaceVariant,
                shape = CircleShape,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 15.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = if (selected) theme.onAccentContainer else theme.panelSub,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 140.dp),
        )
    }
}

/** 添加字体：圆形加号，点击打开系统文件选择器。 */
@Composable
private fun AddFontChip(
    theme: ReaderTheme,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .background(color = theme.surfaceVariant, shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = NextIcons.Add,
            contentDescription = stringResource(R.string.reader_font_add),
            tint = theme.panelSub,
            modifier = Modifier.size(18.dp),
        )
    }
}
