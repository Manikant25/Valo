package com.manikant.valo.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.manikant.valo.core.designsystem.util.isReduceMotionEnabled

/**
 * Entry point to Valo's design tokens. Composables never take a theme parameter; they read
 * `ValoTheme.colors`, `.typography`, `.shapes`, `.spacing` and `.motion`.
 *
 * To override part of the theme for a subtree:
 * `CompositionLocalProvider(LocalValoColors provides ValoTheme.colors.copy(…)) { … }`
 */
object ValoTheme {
    val colors: ValoColors
        @Composable @ReadOnlyComposable
        get() = LocalValoColors.current

    val typography: ValoTypography
        @Composable @ReadOnlyComposable
        get() = LocalValoTypography.current

    val shapes: ValoShapes
        @Composable @ReadOnlyComposable
        get() = LocalValoShapes.current

    val spacing: ValoSpacing
        @Composable @ReadOnlyComposable
        get() = LocalValoSpacing.current

    val motion: ValoMotion
        @Composable @ReadOnlyComposable
        get() = LocalValoMotion.current
}

/**
 * Provides Valo's tokens and a matching Material 3 theme, so stock Material components
 * (dialogs, text fields, switches) pick up the brand without extra work.
 */
@Composable
fun ValoTheme(
    mode: ThemeMode = ThemeMode.System,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val colors = if (dark) DarkValoColors else LightValoColors
    val typography = rememberValoTypography()
    val spacing = if (LocalConfiguration.current.smallestScreenWidthDp >= TABLET_MIN_WIDTH_DP) {
        ValoSpacing.Tablet
    } else {
        ValoSpacing.Phone
    }
    val motion = ValoMotion(reduceMotion = rememberReduceMotion())
    val shapes = remember { ValoShapes() }
    val colorScheme = remember(colors) { colors.toMaterialColorScheme() }
    val materialTypography = remember(typography) { typography.toMaterialTypography() }

    CompositionLocalProvider(
        LocalValoColors provides colors,
        LocalValoTypography provides typography,
        LocalValoShapes provides shapes,
        LocalValoSpacing provides spacing,
        LocalValoMotion provides motion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = materialTypography,
            shapes = shapes.toMaterialShapes(),
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.content.primary, content = content)
        }
    }
}

@Composable
private fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.isReduceMotionEnabled() }
}

private const val TABLET_MIN_WIDTH_DP = 600
