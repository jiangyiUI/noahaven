package dev.anilbeesetti.nextplayer.feature.player.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.anilbeesetti.nextplayer.feature.player.model.VideoDynamicRange
import dev.anilbeesetti.nextplayer.feature.player.model.playbackDynamicRangeLabel

@Composable
internal fun rememberDynamicRangeLabel(
    sourceDynamicRange: VideoDynamicRange?,
    outputDynamicRange: VideoDynamicRange?,
    displayHdrTypes: IntArray,
): Int? =
    remember(
        sourceDynamicRange,
        outputDynamicRange,
        displayHdrTypes.contentHashCode(),
    ) {
        sourceDynamicRange?.playbackDynamicRangeLabel(outputDynamicRange, displayHdrTypes)
    }
