package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.model.PdfBookmark
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PdfTocSheet(
    theme: ReaderTheme,
    outline: List<PdfOutlineEntry>,
    bookmarks: List<PdfBookmark>,
    currentPage: Int,
    onSelectOutline: (PdfOutlineEntry) -> Unit,
    onSelectBookmark: (PdfBookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = theme.surface,
        contentColor = theme.panelText,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = theme.panelSub) },
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PdfSheetTab(stringResource(R.string.reader_toc), tab == 0, theme) { tab = 0 }
                    PdfSheetTab(stringResource(R.string.reader_bookmarks), tab == 1, theme) { tab = 1 }
                }
            }
            when (tab) {
                0 -> PdfOutlineList(theme, outline, currentPage, onSelectOutline)
                else -> PdfBookmarkList(theme, bookmarks, onSelectBookmark, onDeleteBookmark)
            }
        }
    }
}

@Composable
private fun PdfSheetTab(label: String, selected: Boolean, theme: ReaderTheme, onClick: () -> Unit) {
    Text(
        text = label,
        maxLines = 1,
        style = TextStyle(
            color = if (selected) theme.panelText else theme.panelSub,
            fontSize = if (selected) 18.sp else 16.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        ),
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
    )
}

@Composable
private fun PdfOutlineList(
    theme: ReaderTheme,
    outline: List<PdfOutlineEntry>,
    currentPage: Int,
    onSelect: (PdfOutlineEntry) -> Unit,
) {
    if (outline.isEmpty()) {
        PdfEmptyList(theme)
        return
    }
    val currentIndex = outline.indexOfLast { it.pageIndex <= currentPage }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        if (currentIndex >= 0) listState.scrollToItem(currentIndex)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(outline, key = { index, item -> "$index-${item.pageIndex}-${item.title}" }) { index, entry ->
            val selected = index == currentIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) theme.accent.copy(alpha = 0.10f) else Color.Transparent)
                    .clickable { onSelect(entry) }
                    .padding(start = (14 + entry.level * 14).dp, end = 14.dp)
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${index + 1}",
                    style = TextStyle(
                        color = if (selected) theme.accent else theme.panelSub,
                        fontSize = 13.sp,
                    ),
                    modifier = Modifier.width(36.dp),
                )
                Text(
                    text = entry.title,
                    style = TextStyle(
                        color = if (selected) theme.accent else theme.panelText,
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${entry.pageIndex + 1}",
                    style = TextStyle(color = theme.panelSub, fontSize = 11.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PdfBookmarkList(
    theme: ReaderTheme,
    bookmarks: List<PdfBookmark>,
    onOpen: (PdfBookmark) -> Unit,
    onDelete: (Long) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        PdfEmptyList(theme)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(bookmarks, key = { _, item -> item.id }) { index, bookmark ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpen(bookmark) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${index + 1}",
                    style = TextStyle(color = theme.panelSub, fontSize = 13.sp),
                    modifier = Modifier.width(36.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = bookmark.chapterTitle.ifBlank { stringResource(R.string.reader_untitled_chapter) },
                        style = TextStyle(
                            color = theme.panelText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "第 ${bookmark.pageIndex + 1} 页 · ${(bookmark.percent * 100).toInt()}%",
                        style = TextStyle(color = theme.panelSub, fontSize = 12.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onDelete(bookmark.id) }) {
                    Icon(
                        NextIcons.Delete,
                        contentDescription = stringResource(R.string.reader_bookmark_delete),
                        tint = theme.panelSub,
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfEmptyList(theme: ReaderTheme) {
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.reader_bookmarks_empty),
            style = TextStyle(color = theme.panelSub, fontSize = 14.sp),
        )
    }
}
