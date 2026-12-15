package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import android.content.Context
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.books.reader.ReaderTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
internal fun BoxScope.PdfReaderTopBar(
    visible: Boolean,
    theme: ReaderTheme,
    bookTitle: String,
    chapterTitle: String,
    bookmarked: Boolean,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(tween200()) { -it } + fadeIn(tween200()),
        exit = slideOutVertically(tween200()) { -it } + fadeOut(tween200()),
        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.background.copy(alpha = 0.97f))
                .statusBarsPadding()
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(NextIcons.ArrowBack, null, tint = theme.text)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    bookTitle,
                    style = TextStyle(color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    chapterTitle,
                    style = TextStyle(color = theme.secondaryText, fontSize = 12.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    if (bookmarked) NextIcons.Bookmark else NextIcons.BookmarkBorder,
                    contentDescription = stringResource(
                        if (bookmarked) R.string.reader_bookmark_remove else R.string.reader_bookmark_add,
                    ),
                    tint = if (bookmarked) theme.accent else theme.text,
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.PdfReaderBottomBar(
    visible: Boolean,
    theme: ReaderTheme,
    pageIndex: Int,
    pageCount: Int,
    hasPrevious: Boolean,
    hasNext: Boolean,
    bottomInset: Dp,
    onSeek: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToc: () -> Unit,
    onSettings: () -> Unit,
) {
    var slider by remember(pageIndex, pageCount) {
        mutableFloatStateOf(if (pageCount <= 1) 0f else pageIndex.toFloat() / (pageCount - 1))
    }
    var dragging by remember { mutableStateOf(false) }
    var bubbleHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(tween200()) { it } + fadeIn(tween200()),
        exit = slideOutVertically(tween200()) { it } + fadeOut(tween200()),
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.background.copy(alpha = 0.97f))
                .padding(bottom = bottomInset)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        ) {
            Box {
                if (dragging) {
                    val targetPage = if (pageCount <= 1) 1 else (slider * (pageCount - 1)).roundToInt() + 1
                    Text(
                        text = "$targetPage / $pageCount",
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset {
                                IntOffset(
                                    0,
                                    -bubbleHeight - with(density) { 20.dp.roundToPx() },
                                )
                            }
                            .onSizeChanged { bubbleHeight = it.height }
                            .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    )
                }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious, enabled = hasPrevious, modifier = Modifier.offset(x = (-8).dp)) {
                    Icon(
                        NextIcons.ChevronLeft,
                        contentDescription = stringResource(R.string.reader_previous_chapter),
                        tint = theme.text.copy(alpha = if (hasPrevious) 1f else 0.35f),
                    )
                }
                Box(
                    modifier = Modifier.weight(1f).height(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Slider(
                        value = slider,
                        onValueChange = {
                            dragging = true
                            slider = it
                        },
                        onValueChangeFinished = {
                            val target = if (pageCount <= 1) 0 else (slider * (pageCount - 1)).roundToInt()
                            dragging = false
                            onSeek(target)
                        },
                        valueRange = 0f..1f,
                        steps = 0,
                        colors = SliderDefaults.colors(
                            thumbColor = theme.accent,
                            activeTrackColor = theme.accent,
                            inactiveTrackColor = theme.secondaryText.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                IconButton(onClick = onNext, enabled = hasNext, modifier = Modifier.offset(x = 8.dp)) {
                    Icon(
                        NextIcons.ChevronRight,
                        contentDescription = stringResource(R.string.reader_next_chapter),
                        tint = theme.text.copy(alpha = if (hasNext) 1f else 0.35f),
                    )
                }
            }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val functionButtonColors = ButtonDefaults.textButtonColors(
                    contentColor = IconButtonDefaults.iconButtonColors().contentColor,
                )
                TextButton(
                    onClick = onToc,
                    modifier = Modifier.weight(1f),
                    colors = functionButtonColors,
                ) {
                    Icon(
                        NextIcons.Toc,
                        contentDescription = null,
                        tint = theme.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.reader_toc), color = theme.text)
                }
                TextButton(
                    onClick = onSettings,
                    modifier = Modifier.weight(1f),
                    colors = functionButtonColors,
                ) {
                    Icon(
                        NextIcons.Settings,
                        contentDescription = null,
                        tint = theme.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.reader_settings), color = theme.text)
                }
            }
        }
    }
}

@Composable
internal fun PdfReaderSystemStatus(
    enabled: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    var battery by remember { mutableIntStateOf(-1) }
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    LaunchedEffect(Unit) {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        while (true) {
            time = formatter.format(Date())
            battery = runCatching {
                manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrNull() ?: -1
            delay(30_000)
        }
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(time, style = TextStyle(color = color, fontSize = 11.sp), maxLines = 1)
        Spacer(Modifier.width(4.dp))
        if (battery >= 0) {
            Canvas(Modifier.size(width = 15.dp, height = 9.dp)) {
                val bodyRight = size.width * 0.86f
                val stroke = size.height * 0.12f
                drawRoundRect(
                    color = color,
                    topLeft = Offset.Zero,
                    size = Size(bodyRight, size.height),
                    cornerRadius = CornerRadius(size.height * 0.22f),
                    style = Stroke(stroke),
                )
                val inset = size.height * 0.22f
                val fill = (bodyRight - inset * 2) * battery / 100f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(inset, inset),
                    size = Size(fill, size.height - inset * 2),
                    cornerRadius = CornerRadius(size.height * 0.1f),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(bodyRight, size.height * 0.29f),
                    size = Size(size.width - bodyRight, size.height * 0.42f),
                    cornerRadius = CornerRadius(size.height * 0.1f),
                )
            }
            Spacer(Modifier.width(3.dp))
            Text(
                "$battery%",
                style = TextStyle(color = color, fontSize = 11.sp),
                maxLines = 1,
            )
        }
    }
}

private fun <T> tween200() = androidx.compose.animation.core.tween<T>(200)
