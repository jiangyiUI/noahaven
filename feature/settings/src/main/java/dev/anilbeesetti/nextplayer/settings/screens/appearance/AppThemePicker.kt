package dev.anilbeesetti.nextplayer.settings.screens.appearance

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.anilbeesetti.nextplayer.core.model.AppTheme
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.colorScheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppThemePicker(
    selectedTheme: AppTheme,
    darkTheme: Boolean,
    onThemeSelected: (AppTheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = ListItemDefaults.segmentedColors().containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(AppTheme.entries, key = AppTheme::name) { theme ->
                AppThemePreviewCard(
                    theme = theme,
                    darkTheme = darkTheme,
                    selected = theme == selectedTheme,
                    onClick = { onThemeSelected(theme) },
                )
            }
        }
    }
}

@Composable
private fun AppThemePreviewCard(
    theme: AppTheme,
    darkTheme: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = if (theme.isDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        if (darkTheme) {
            androidx.compose.material3.dynamicDarkColorScheme(context)
        } else {
            androidx.compose.material3.dynamicLightColorScheme(context)
        }
    } else {
        theme.colorScheme(darkTheme)
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        Color.Transparent
    }
    Column(
        modifier = Modifier.width(104.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(154.dp)
                .clip(RoundedCornerShape(20.dp))
                .border(3.dp, borderColor, RoundedCornerShape(20.dp))
                .clickable(onClick = onClick)
                .padding(7.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(scheme.background),
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .zIndex(1f)
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = NextIcons.Check,
                        contentDescription = null,
                        tint = scheme.onSurface,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(13.dp)
                        .clip(CircleShape)
                        .background(scheme.primaryContainer),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceContainer)
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier
                            .width(35.dp)
                            .height(17.dp)
                            .clip(CircleShape)
                            .background(scheme.primary),
                    )
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(scheme.tertiary),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(13.dp)
                        .clip(CircleShape)
                        .background(scheme.secondaryContainer),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurfaceVariant),
                )
            }
        }
        Text(
            text = stringResource(theme.labelRes()),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

private fun AppTheme.labelRes(): Int = when (this) {
    AppTheme.LAVENDER -> R.string.theme_lavender
    AppTheme.DYNAMIC -> R.string.theme_dynamic
    AppTheme.CATPPUCCIN -> R.string.theme_catppuccin
    AppTheme.AURORA -> R.string.theme_aurora
    AppTheme.CLOUDFLARE -> R.string.theme_cloudflare
    AppTheme.COTTON_CANDY -> R.string.theme_cotton_candy
    AppTheme.DOOM -> R.string.theme_doom
    AppTheme.GREEN_APPLE -> R.string.theme_green_apple
    AppTheme.GRUVBOX -> R.string.theme_gruvbox
    AppTheme.KANAGAWA -> R.string.theme_kanagawa
    AppTheme.CLASSIC -> R.string.theme_classic
    AppTheme.MIDNIGHT -> R.string.theme_midnight
    AppTheme.MOCHA -> R.string.theme_mocha
    AppTheme.STRAWBERRY -> R.string.theme_strawberry
    AppTheme.TIDAL -> R.string.theme_tidal
    AppTheme.NORD -> R.string.theme_nord
    AppTheme.ROSE_PINE -> R.string.theme_rose_pine
    AppTheme.TAKO_GREEN -> R.string.theme_tako_green
    AppTheme.TOKYO_NIGHT -> R.string.theme_tokyo_night
    AppTheme.YIN_YANG -> R.string.theme_yin_yang
    AppTheme.YOTSUBA -> R.string.theme_yotsuba
    AppTheme.SAPPHIRE -> R.string.theme_sapphire
    AppTheme.SUNSET -> R.string.theme_sunset
    AppTheme.OCEAN -> R.string.theme_ocean
    AppTheme.FOREST -> R.string.theme_forest
    AppTheme.ROSE_GOLD -> R.string.theme_rose_gold
    AppTheme.VIOLET -> R.string.theme_violet
    AppTheme.AMBER -> R.string.theme_amber
    AppTheme.CORAL -> R.string.theme_coral
    AppTheme.SLATE -> R.string.theme_slate
    AppTheme.DRACULA -> R.string.theme_dracula
    AppTheme.MONOCHROME -> R.string.theme_monochrome
}
