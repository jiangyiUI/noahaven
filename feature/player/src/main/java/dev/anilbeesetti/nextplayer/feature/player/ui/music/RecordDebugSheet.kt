package dev.anilbeesetti.nextplayer.feature.player.ui.music

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import kotlin.math.roundToInt

/** 临时调试：唱片光效参数项。 */
internal enum class RecordDebugField {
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

@Composable
internal fun RecordDebugSheet(
    preferences: ApplicationPreferences,
    onValueChange: (RecordDebugField, Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    MusicModalBottomSheet(
        title = "唱片光效调试",
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp),
        ) {
            RecordDebugSlider(
                label = "模糊光斑不透明度（浅色）",
                value = preferences.debugRecordGlowLightOpacity,
                unit = "%",
                valueRange = 0f..100f,
                onValueChange = { onValueChange(RecordDebugField.GLOW_LIGHT, it) },
            )
            RecordDebugSlider(
                label = "模糊光斑不透明度（深色）",
                value = preferences.debugRecordGlowDarkOpacity,
                unit = "%",
                valueRange = 0f..100f,
                onValueChange = { onValueChange(RecordDebugField.GLOW_DARK, it) },
            )
            RecordDebugSlider(
                label = "模糊光斑不透明度（高对比深色）",
                value = preferences.debugRecordGlowHighContrastDarkOpacity,
                unit = "%",
                valueRange = 0f..100f,
                onValueChange = {
                    onValueChange(RecordDebugField.GLOW_HIGH_CONTRAST_DARK, it)
                },
            )
            RecordDebugSlider(
                label = "唱片底部投影不透明度（浅色）",
                value = preferences.debugRecordShadowLightOpacity,
                unit = "%",
                valueRange = 0f..100f,
                onValueChange = { onValueChange(RecordDebugField.SHADOW_LIGHT, it) },
            )
            RecordDebugSlider(
                label = "唱片底部投影不透明度（深色）",
                value = preferences.debugRecordShadowDarkOpacity,
                unit = "%",
                valueRange = 0f..100f,
                onValueChange = { onValueChange(RecordDebugField.SHADOW_DARK, it) },
            )
            RecordDebugSlider(
                label = "唱片底部投影不透明度（高对比深色）",
                value = preferences.debugRecordShadowHighContrastDarkOpacity,
                unit = "%",
                valueRange = 0f..100f,
                onValueChange = {
                    onValueChange(RecordDebugField.SHADOW_HIGH_CONTRAST_DARK, it)
                },
            )
            RecordDebugSlider(
                label = "唱片底部投影模糊（浅色）",
                value = preferences.debugRecordShadowBlurLightDp,
                unit = " dp",
                valueRange = 0f..40f,
                onValueChange = { onValueChange(RecordDebugField.SHADOW_BLUR_LIGHT, it) },
            )
            RecordDebugSlider(
                label = "唱片底部投影模糊（深色）",
                value = preferences.debugRecordShadowBlurDarkDp,
                unit = " dp",
                valueRange = 0f..40f,
                onValueChange = { onValueChange(RecordDebugField.SHADOW_BLUR_DARK, it) },
            )
            RecordDebugSlider(
                label = "唱片底部投影模糊（高对比深色）",
                value = preferences.debugRecordShadowBlurHighContrastDarkDp,
                unit = " dp",
                valueRange = 0f..40f,
                onValueChange = {
                    onValueChange(RecordDebugField.SHADOW_BLUR_HIGH_CONTRAST_DARK, it)
                },
            )
            FilledTonalButton(
                onClick = onReset,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = "重置为默认值")
            }
        }
    }
}

@Composable
private fun RecordDebugSlider(
    label: String,
    value: Int,
    unit: String,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Int) -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
    )
    Slider(
        value = value.toFloat(),
        onValueChange = { onValueChange(it.roundToInt()) },
        valueRange = valueRange,
    )
    Text(
        text = "$value$unit",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
}
