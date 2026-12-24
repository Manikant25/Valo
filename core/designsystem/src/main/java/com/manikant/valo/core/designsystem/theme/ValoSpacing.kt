package com.manikant.valo.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 4-point spacing grid (APP_SPEC §10.5). Read through `ValoTheme.spacing`. */
@Immutable
data class ValoSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val xxxl: Dp = 32.dp,
    val huge: Dp = 48.dp,
    /** Horizontal screen padding: 16 dp on phones, 24 dp on tablets. */
    val gutter: Dp = 16.dp,
    /** Minimum touch target. */
    val minTouchTarget: Dp = 48.dp,
    /** Dividers and outlines: the flat look's hairline. */
    val hairline: Dp = 1.dp,
) {
    companion object {
        val Phone = ValoSpacing()
        val Tablet = ValoSpacing(gutter = 24.dp)
    }
}

val LocalValoSpacing = staticCompositionLocalOf { ValoSpacing.Phone }
