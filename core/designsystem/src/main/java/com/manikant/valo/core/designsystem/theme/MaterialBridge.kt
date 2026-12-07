package com.manikant.valo.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

/** Maps Valo's semantic roles onto a Material 3 [ColorScheme] for stock components. */
internal fun ValoColors.toMaterialColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent.primary,
        onPrimary = content.onAccent,
        primaryContainer = accent.container,
        onPrimaryContainer = accent.onContainer,
        // Drawn on inverseSurface (snackbar actions), so it must contrast with content.primary.
        inversePrimary = accent.onInverse,
        secondary = brand.ink,
        onSecondary = content.inverse,
        secondaryContainer = surface.quiet,
        onSecondaryContainer = content.primary,
        tertiary = status.info,
        onTertiary = content.inverse,
        tertiaryContainer = status.infoContainer,
        onTertiaryContainer = content.primary,
        background = background.canvas,
        onBackground = content.primary,
        surface = background.canvas,
        onSurface = content.primary,
        surfaceVariant = surface.quiet,
        onSurfaceVariant = content.secondary,
        surfaceTint = accent.primary,
        inverseSurface = content.primary,
        inverseOnSurface = content.inverse,
        error = status.critical,
        onError = content.inverse,
        errorContainer = status.criticalContainer,
        onErrorContainer = content.primary,
        outline = border.strong,
        outlineVariant = border.subtle,
        scrim = scrim,
        surfaceBright = surface.raised,
        surfaceDim = background.sunken,
        surfaceContainerLowest = background.sunken,
        surfaceContainerLow = surface.card,
        surfaceContainer = surface.card,
        surfaceContainerHigh = surface.raised,
        surfaceContainerHighest = surface.sheet,
    )
}

/** Maps Valo's type scale onto Material 3 [Typography] slots. */
internal fun ValoTypography.toMaterialTypography(): Typography = Typography(
    displayLarge = displayAmount,
    displayMedium = displayAmount,
    displaySmall = displayAmount,
    headlineLarge = headlineLg,
    headlineMedium = headlineLg,
    headlineSmall = headlineSm,
    titleLarge = headlineSm,
    titleMedium = titleMd,
    titleSmall = titleSm,
    bodyLarge = bodyLg,
    bodyMedium = bodyMd,
    bodySmall = caption,
    labelLarge = labelLg,
    labelMedium = labelSm,
    labelSmall = labelSm,
)

internal fun ValoShapes.toMaterialShapes(): Shapes = Shapes(
    extraSmall = xs,
    small = sm,
    medium = md,
    large = lg,
    extraLarge = xl,
)
