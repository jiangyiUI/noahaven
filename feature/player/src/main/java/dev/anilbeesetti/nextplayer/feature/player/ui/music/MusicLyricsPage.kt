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
 * Modified for Noa Haven: NextPlayer top-bar metrics and controls, MaterialTheme colors,
 * click-to-seek, empty state and app-localized strings.
 */

package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import dev.anilbeesetti.nextplayer.core.ui.R as CoreUiR
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.feature.player.ai.AiGenerationState
import dev.anilbeesetti.nextplayer.feature.player.ai.AiTranslationUiState
import dev.anilbeesetti.nextplayer.feature.player.ai.aiTranslationLanguageName

@OptIn(UnstableApi::class)
@Composable
internal fun MusicLyricsPage(
    title: String,
    artist: String,
    artworkPath: String,
    coverSize: Dp,
    lines: List<MusicLyricLine>,
    positionMs: Long,
    textSizeSp: Int,
    onBackClick: () -> Unit,
    backDescription: String,
    showMinimizeButton: Boolean,
    onSpeedClick: () -> Unit,
    onPlaylistClick: () -> Unit,
    onSubtitleClick: () -> Unit,
    onAiLyricsClick: () -> Unit = {},
    onSeekTo: (Long) -> Unit,
    isPlaying: Boolean,
    onPlayPauseClick: () -> Unit,
    player: androidx.media3.common.Player,
    aiState: AiGenerationState? = null,
    aiTranslationStatus: AiTranslationUiState? = null,
    onRetryAi: () -> Unit = {},
    onRetryTranslation: () -> Unit = {},
    onDownloadTranslationLanguage: (String) -> Unit = {},
    aiIntervals: List<Pair<Long, Long>> = emptyList(),
) {
    val listState = rememberLazyListState()
    var playButtonBounds by remember { mutableStateOf<Rect?>(null) }
    val activeIndex = remember(lines, positionMs, aiIntervals) {
        val lastStarted = MusicLyricsParser.activeIndex(lines, positionMs)
        if (lastStarted >= 0 && lines[lastStarted].isAiGenerated &&
            aiIntervals.isNotEmpty() &&
            aiIntervals.none { (start, end) -> positionMs in start..end }
        ) {
            -1
        } else {
            // 最后一句开始后始终保留高亮，直到下一句开始；长停顿不会清空或跳回列表顶部。
            lastStarted
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            MusicTopBar(
                onBackClick = onBackClick,
                backDescription = backDescription,
                showMinimizeButton = showMinimizeButton,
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
                        onClick = onSubtitleClick,
                        description = stringResource(R.string.music_lyrics_settings),
                    ) {
                        Icon(
                            painter = painterResource(CoreUiR.drawable.ic_subtitle_track),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    MusicTopBarButton(
                        onClick = onAiLyricsClick,
                        description = stringResource(R.string.music_ai_title),
                    ) {
                        Icon(
                            imageVector = NextIcons.SmartButton,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MusicCoverArt(
                    pathOrUri = artworkPath,
                    title = title,
                    size = coverSize,
                    corner = 20.dp,
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = artist.ifBlank { stringResource(R.string.music_unknown_artist) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (aiState != null) {
                AiLyricsStatus(
                    state = aiState,
                    onRetry = onRetryAi,
                )
            }
            if (aiTranslationStatus != null) {
                AiTranslationStatus(
                    state = aiTranslationStatus,
                    onRetry = onRetryTranslation,
                    onDownloadLanguage = onDownloadTranslationLanguage,
                )
            }
            if (lines.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.music_no_lyrics),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .lyricsEdgeFade(),
                ) {
                    val halfViewport = maxHeight / 2
                    LaunchedEffect(activeIndex, lines.size) {
                        if (activeIndex >= 0) {
                            // Two leading placeholders keep the active lyric at the third row.
                            listState.animateScrollToItem(activeIndex, 12)
                        } else if (lines.none { it.isAiGenerated }) {
                            listState.scrollToItem(0)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = halfViewport),
                    ) {
                        repeat(2) { index ->
                            item(key = "music-lyrics-top-spacer-$index") {
                                Text(
                                    text = " ",
                                    maxLines = 1,
                                    fontSize = (textSizeSp * 0.82f).sp,
                                    fontWeight = FontWeight.Normal,
                                    color = Color.Transparent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 12.dp),
                                )
                            }
                        }
                        itemsIndexed(lines, key = { index, line -> line.timeMs to index }) { index, line ->
                            val isActive = index == activeIndex
                            val textColor by animateColorAsState(
                                targetValue = if (isActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                animationSpec = tween(220),
                                label = "lyric-color-$index",
                            )
                            val fontScale by animateFloatAsState(
                                targetValue = if (isActive) 1f else 0.82f,
                                animationSpec = tween(220),
                                label = "lyric-font-scale-$index",
                            )
                            val contentAlpha by animateFloatAsState(
                                targetValue = if (isActive) 1f else 0.5f,
                                animationSpec = tween(220),
                                label = "lyric-alpha-$index",
                            )
                            var lineBounds by remember { mutableStateOf<Rect?>(null) }
                            val avoidsPlayButton = lineBounds != null &&
                                playButtonBounds != null &&
                                lineBounds!!.overlaps(playButtonBounds!!)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coordinates ->
                                        val position = coordinates.positionInRoot()
                                        val bounds = Rect(
                                            left = position.x,
                                            top = position.y,
                                            right = position.x + coordinates.size.width,
                                            bottom = position.y + coordinates.size.height,
                                        )
                                        if (lineBounds != bounds) lineBounds = bounds
                                    }
                                    .clickableWithoutRipple { onSeekTo(line.timeMs) }
                                    .padding(
                                        start = 24.dp,
                                        end = if (avoidsPlayButton) 104.dp else 24.dp,
                                        top = 12.dp,
                                        bottom = 12.dp,
                                    ),
                            ) {
                                Text(
                                    text = line.text,
                                    textAlign = TextAlign.Start,
                                    fontSize = (textSizeSp * fontScale).sp,
                                    fontWeight = if (isActive) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                    color = textColor.copy(alpha = contentAlpha),
                                )
                                if (line.secondaryText != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = line.secondaryText,
                                        textAlign = TextAlign.Start,
                                        fontSize = (textSizeSp * fontScale * 0.72f).sp,
                                        fontWeight = FontWeight.Normal,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = contentAlpha * 0.82f,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        FilledIconButton(
            onClick = onPlayPauseClick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 24.dp)
                .onGloballyPositioned { coordinates ->
                    val position = coordinates.positionInRoot()
                    val bounds = Rect(
                        left = position.x,
                        top = position.y,
                        right = position.x + coordinates.size.width,
                        bottom = position.y + coordinates.size.height,
                    )
                    if (playButtonBounds != bounds) playButtonBounds = bounds
                }
                .size(56.dp),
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
                    .padding(13.dp),
            )
        }
    }
}

@Composable
private fun AiTranslationStatus(
    state: AiTranslationUiState,
    onRetry: () -> Unit,
    onDownloadLanguage: (String) -> Unit,
) {
    val targetMissing = state.targetLanguage in state.missingModels
    val missingNames = (if (targetMissing) setOf(state.targetLanguage) else state.missingModels)
        .sorted()
        .joinToString("、") { aiTranslationLanguageName(it) }
    val sourceMissing = state.missingModels - state.targetLanguage
    val sourceNames = sourceMissing.sorted()
        .joinToString("、") { aiTranslationLanguageName(it) }
    val message = when {
        state.waitingForModel -> stringResource(
            R.string.music_ai_translation_waiting_model,
            missingNames,
        )
        state.running -> stringResource(
            R.string.music_ai_translation_progress,
            state.completed,
            state.total,
        )
        sourceMissing.isNotEmpty() -> stringResource(
            R.string.music_ai_translation_missing_sources,
            sourceNames,
        )
        state.error != null -> state.error
        else -> null
    } ?: return
    val downloadLanguage = when {
        state.waitingForModel && targetMissing -> state.targetLanguage
        sourceMissing.size == 1 -> sourceMissing.first()
        else -> null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = if (state.error != null && !state.waitingForModel) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
        )
        when {
            downloadLanguage != null -> TextButton(
                onClick = { onDownloadLanguage(downloadLanguage) },
            ) {
                Text(stringResource(R.string.music_ai_translation_download))
            }

            state.waitingForModel || sourceMissing.isNotEmpty() -> Unit
            state.error != null -> TextButton(onClick = onRetry) {
                Text(stringResource(R.string.music_ai_retry))
            }
        }
    }
}

@Composable
private fun AiLyricsStatus(
    state: AiGenerationState,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
    ) {
        val fraction = if (state.durationMs > 0L) {
            (state.processedMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
        } else {
            0f
        }
        if (state.running) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
            Spacer(Modifier.height(4.dp))
        }
        val text = state.error ?: state.message ?: return
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (state.error != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            if (state.error != null) {
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.music_ai_retry))
                }
            }
        }
        if (state.srtWritten) {
            Text(
                text = stringResource(R.string.music_ai_srt_saved),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun Modifier.lyricsEdgeFade(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val topFade = 56.dp.toPx()
        val bottomFade = 72.dp.toPx()
        val topEnd = (topFade / size.height).coerceIn(0.001f, 0.45f)
        val bottomStart = (1f - bottomFade / size.height).coerceIn(0.55f, 0.999f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                topEnd to Color.Black,
                bottomStart to Color.Black,
                1f to Color.Transparent,
                startY = 0f,
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private fun Modifier.clickableWithoutRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
        indication = null,
        onClick = onClick,
    )
