package com.manikant.valo.core.designsystem.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.NoOpValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.core.designsystem.haptics.ViewValoHaptics
import com.manikant.valo.core.designsystem.util.ANIMATOR_DURATION_SCALE_URI
import com.manikant.valo.core.designsystem.util.isReduceMotionEnabled
import kotlinx.coroutines.flow.StateFlow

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

    /** How rich effects may be on this phone right now; see [ValoVisualTier]. */
    val visualTier: ValoVisualTier
        @Composable @ReadOnlyComposable
        get() = LocalValoVisualTier.current
}

/**
 * Provides Valo's tokens and a matching Material 3 theme, so stock Material components
 * (dialogs, text fields, switches) pick up the brand without extra work. Also provides the
 * [ValoVisualTier] and [LocalValoHaptics]: the view's haptic feedback, or none in previews and
 * when [hapticsEnabled] is off. The system "Touch feedback" setting applies either way.
 */
@Composable
fun ValoTheme(mode: ThemeMode = ThemeMode.System, hapticsEnabled: Boolean = true, content: @Composable () -> Unit) {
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
    val reduceMotion = rememberReduceMotion()
    val motion = remember(reduceMotion) { ValoMotion(reduceMotion = reduceMotion) }
    val visualTier = rememberValoVisualTier(reduceMotion)
    val haptics = rememberValoHaptics(hapticsEnabled)
    val shapes = remember { ValoShapes() }
    val colorScheme = remember(colors) { colors.toMaterialColorScheme() }
    val materialTypography = remember(typography) { typography.toMaterialTypography() }

    CompositionLocalProvider(
        LocalValoColors provides colors,
        LocalValoTypography provides typography,
        LocalValoShapes provides shapes,
        LocalValoSpacing provides spacing,
        LocalValoMotion provides motion,
        LocalValoVisualTier provides visualTier,
        LocalValoHaptics provides haptics,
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

/**
 * [ValoTheme] driven by the stored theme mode (APP_SPEC §10.1). Collecting here means a change in
 * Settings recolours every screen on the next frame, with no activity restart. The flow's current
 * value is used for the first frame, so recreating the activity never flashes the default theme.
 */
@Composable
fun ValoTheme(themeMode: StateFlow<ThemeMode>, content: @Composable () -> Unit) {
    val mode by themeMode.collectAsState()
    ValoTheme(mode = mode, content = content)
}

/**
 * Tracks the system animator duration scale. A content observer updates the value when the user
 * changes it while the app is open, so character loops stop without recreating the activity.
 */
@Composable
private fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    var reduceMotion by remember(context) { mutableStateOf(context.isReduceMotionEnabled()) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduceMotion = context.isReduceMotionEnabled()
            }
        }
        resolver.registerContentObserver(ANIMATOR_DURATION_SCALE_URI, false, observer)
        // Re-read in case the setting changed between composition and registration.
        reduceMotion = context.isReduceMotionEnabled()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduceMotion
}

/** The view's haptics, reading the latest [enabled] on each event; none in previews. */
@Composable
private fun rememberValoHaptics(enabled: Boolean): ValoHaptics {
    val view = LocalView.current
    val inspection = LocalInspectionMode.current
    val currentEnabled by rememberUpdatedState(enabled)
    return remember(view, inspection) {
        if (inspection) NoOpValoHaptics else ViewValoHaptics(view) { currentEnabled }
    }
}

private const val TABLET_MIN_WIDTH_DP = 600
