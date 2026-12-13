package dev.anilbeesetti.nextplayer.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.anilbeesetti.nextplayer.core.model.AppTheme

/**
 * mpvRx AppTheme 的 Material 3 配色派生规则。
 * 来源：https://github.com/Riteshp2001/mpvRx（AGPL-3.0-or-later）。
 */
fun AppTheme.colorScheme(darkTheme: Boolean): ColorScheme =
    if (darkTheme) darkScheme() else lightScheme()

internal fun ColorScheme.withPureBlackSurfaces(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = surfaceBrightPureBlack,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = surfaceContainerLowPureBlack,
    surfaceContainer = surfaceContainerPureBlack,
    surfaceContainerHigh = surfaceContainerHighPureBlack,
    surfaceContainerHighest = surfaceContainerHighestPureBlack,
)

private fun AppTheme.lightScheme(): ColorScheme {
    val background = Color(backgroundLight)
    val primarySource = Color(primaryLight)
    val secondarySource = Color(secondaryLight)
    val tertiarySource = Color(tertiaryLight)
    val primaryContainer = primarySource.copy(alpha = 0.22f).compositeOver(background)
    val secondaryContainer = secondarySource.copy(alpha = 0.22f).compositeOver(background)
    val tertiaryContainer = tertiarySource.copy(alpha = 0.22f).compositeOver(background)
    val surfaceVariant = primarySource.copy(alpha = 0.10f)
        .compositeOver(background.darken(0.035f))
    val surfaceDim = background.darken(0.075f)
    val surfaceBright = background.lighten(0.012f)
    val surfaceContainerLowest = background.lighten(0.018f)
    val surfaceContainerLow = primarySource.copy(alpha = 0.030f).compositeOver(background)
    val surfaceContainer = primarySource.copy(alpha = 0.050f).compositeOver(background)
    val surfaceContainerHigh = primarySource.copy(alpha = 0.075f).compositeOver(background)
    val surfaceContainerHighest = primarySource.copy(alpha = 0.105f).compositeOver(background)
    val accentSurfaces = listOf(
        background,
        surfaceVariant,
        surfaceDim,
        surfaceBright,
        surfaceContainerLowest,
        surfaceContainerLow,
        surfaceContainer,
        surfaceContainerHigh,
        surfaceContainerHighest,
    )
    val primary = primarySource.withMinimumContrastAgainst(accentSurfaces)
    val secondary = secondarySource.withMinimumContrastAgainst(accentSurfaces)
    val tertiary = tertiarySource.withMinimumContrastAgainst(accentSurfaces)
    val onBackground = Color(0xFF1C1B1F).withMinimumContrastAgainst(background)

    return lightColorScheme(
        primary = primary,
        surfaceTint = primary,
        onPrimary = primary.accessibleContentColor(),
        primaryContainer = primaryContainer,
        onPrimaryContainer = primaryContainer.accessibleContentColor(),
        secondary = secondary,
        onSecondary = secondary.accessibleContentColor(),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = secondaryContainer.accessibleContentColor(),
        tertiary = tertiary,
        onTertiary = tertiary.accessibleContentColor(),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = tertiaryContainer.accessibleContentColor(),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFF9FC),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF93000A),
        background = background,
        onBackground = onBackground,
        surface = background,
        onSurface = onBackground,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = Color(0xFF49454F).withMinimumContrastAgainst(surfaceVariant),
        outline = secondarySource.copy(alpha = 0.6f).compositeOver(Color(0xFF79747E)),
        outlineVariant = primarySource.copy(alpha = 0.20f).compositeOver(Color(0xFFCAC4D0)),
        inverseSurface = Color(backgroundDark),
        inverseOnSurface = Color(0xFFF4EFF4),
        inversePrimary = Color(primaryDark).withMinimumContrastAgainst(Color(backgroundDark)),
        surfaceDim = surfaceDim,
        surfaceBright = surfaceBright,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
    )
}

private fun AppTheme.darkScheme(): ColorScheme {
    val background = Color(backgroundDark)
    val primarySource = Color(primaryDark)
    val secondarySource = Color(secondaryDark)
    val tertiarySource = Color(tertiaryDark)
    val primaryContainer = Color(primaryLight).darken(0.2f)
    val secondaryContainer = Color(secondaryLight).darken(0.2f)
    val tertiaryContainer = Color(tertiaryLight).darken(0.2f)
    val surfaceVariant = primarySource.copy(alpha = 0.18f)
        .compositeOver(Color(0xFF2A2A2A))
    val surfaceContainerLowest = background.darken(0.2f)
    val surfaceContainerLow = primarySource.copy(alpha = 0.08f).compositeOver(background)
    val surfaceContainer = primarySource.copy(alpha = 0.08f).compositeOver(background)
    val surfaceContainerHigh = primarySource.copy(alpha = 0.12f).compositeOver(background)
    val surfaceContainerHighest = primarySource.copy(alpha = 0.16f).compositeOver(background)
    val accentSurfaces = listOf(
        background,
        surfaceVariant,
        surfaceContainerLowest,
        surfaceContainerLow,
        surfaceContainer,
        surfaceContainerHigh,
        surfaceContainerHighest,
    )
    val primary = primarySource.withMinimumContrastAgainst(accentSurfaces)
    val secondary = secondarySource.withMinimumContrastAgainst(accentSurfaces)
    val tertiary = tertiarySource.withMinimumContrastAgainst(accentSurfaces)
    val onBackground = Color(0xFFE6E1E5).withMinimumContrastAgainst(background)

    return darkColorScheme(
        primary = primary,
        surfaceTint = primary,
        onPrimary = primary.accessibleContentColor(),
        primaryContainer = primaryContainer,
        onPrimaryContainer = primaryContainer.accessibleContentColor(),
        secondary = secondary,
        onSecondary = secondary.accessibleContentColor(),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = secondaryContainer.accessibleContentColor(),
        tertiary = tertiary,
        onTertiary = tertiary.accessibleContentColor(),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = tertiaryContainer.accessibleContentColor(),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        background = background,
        onBackground = onBackground,
        surface = background,
        onSurface = onBackground,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = Color(0xFFCAC4D0).withMinimumContrastAgainst(surfaceVariant),
        outline = secondarySource.copy(alpha = 0.5f).compositeOver(Color(0xFF938F99)),
        outlineVariant = primarySource.copy(alpha = 0.22f).compositeOver(Color(0xFF49454F)),
        inverseSurface = Color(backgroundLight),
        inverseOnSurface = Color(0xFF313033),
        inversePrimary = Color(primaryLight).withMinimumContrastAgainst(Color(backgroundLight)),
        surfaceDim = background,
        surfaceBright = primarySource.copy(alpha = 0.20f).compositeOver(background),
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
    )
}

private const val MINIMUM_TEXT_CONTRAST = 4.5f

private fun Color.accessibleContentColor(): Color =
    if (Color.Black.contrastRatio(this) >= Color.White.contrastRatio(this)) {
        Color.Black
    } else {
        Color.White
    }

private fun Color.withMinimumContrastAgainst(background: Color): Color =
    withMinimumContrastAgainst(listOf(background))

private fun Color.withMinimumContrastAgainst(backgrounds: List<Color>): Color {
    if (backgrounds.minOf { contrastRatio(it) } >= MINIMUM_TEXT_CONTRAST) return this
    val target = if (backgrounds.minOf { Color.Black.contrastRatio(it) } >=
        backgrounds.minOf { Color.White.contrastRatio(it) }
    ) {
        Color.Black
    } else {
        Color.White
    }
    var insufficientFraction = 0f
    var sufficientFraction = 1f
    repeat(12) {
        val fraction = (insufficientFraction + sufficientFraction) / 2f
        val candidate = blendToward(target, fraction)
        if (backgrounds.minOf { candidate.contrastRatio(it) } >= MINIMUM_TEXT_CONTRAST) {
            sufficientFraction = fraction
        } else {
            insufficientFraction = fraction
        }
    }
    return blendToward(target, sufficientFraction)
}

private fun Color.contrastRatio(other: Color): Float {
    val luminance = luminance()
    val otherLuminance = other.luminance()
    val lighter = maxOf(luminance, otherLuminance)
    val darker = minOf(luminance, otherLuminance)
    return (lighter + 0.05f) / (darker + 0.05f)
}

private fun Color.blendToward(target: Color, fraction: Float): Color = Color(
    red = red + (target.red - red) * fraction,
    green = green + (target.green - green) * fraction,
    blue = blue + (target.blue - blue) * fraction,
    alpha = alpha + (target.alpha - alpha) * fraction,
)

private fun Color.darken(factor: Float): Color = Color(
    red = red * (1 - factor),
    green = green * (1 - factor),
    blue = blue * (1 - factor),
    alpha = alpha,
)

private fun Color.lighten(factor: Float): Color = Color(
    red = red + (1 - red) * factor,
    green = green + (1 - green) * factor,
    blue = blue + (1 - blue) * factor,
    alpha = alpha,
)

private fun Color.compositeOver(background: Color): Color {
    val foregroundAlpha = alpha
    val backgroundAlpha = background.alpha * (1f - foregroundAlpha)
    val resultAlpha = foregroundAlpha + backgroundAlpha
    return if (resultAlpha == 0f) {
        Color.Transparent
    } else {
        Color(
            red = (red * foregroundAlpha + background.red * backgroundAlpha) / resultAlpha,
            green = (green * foregroundAlpha + background.green * backgroundAlpha) / resultAlpha,
            blue = (blue * foregroundAlpha + background.blue * backgroundAlpha) / resultAlpha,
            alpha = resultAlpha,
        )
    }
}
