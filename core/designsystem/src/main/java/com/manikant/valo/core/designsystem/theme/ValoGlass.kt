package com.manikant.valo.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Glass tokens for the top and bottom bars (#211). They are read from colour roles rather than
 * fixed values, so a palette change recolours the glass with everything else.
 */

/**
 * The tint over the blurred content under a bar: the canvas in dark, a card step in light (the
 * chosen look draws light bars a shade off the white canvas), [GLASS_TINT_ALPHA] opaque.
 */
val ValoColors.glassTint: Color
    get() = glassBase.copy(alpha = GLASS_TINT_ALPHA)

/**
 * The tint where there is no blur (Android 10 and 11, or no glass state): nearly solid, so text
 * under a bar never shows through sharp.
 */
val ValoColors.glassFallbackTint: Color
    get() = glassBase.copy(alpha = GLASS_FALLBACK_ALPHA)

/** The hairline between a bar and the content it floats over. */
val ValoColors.glassHairline: Color
    get() = border.subtle

private val ValoColors.glassBase: Color
    get() = if (isDark) background.canvas else surface.card

/** How strongly the content under a bar is blurred. */
val GlassBlurRadius: Dp = 20.dp

/** The blurred content's saturation, a little above 1 so colour under the bar doesn't go grey. */
const val GLASS_SATURATION: Float = 1.4f

private const val GLASS_TINT_ALPHA = 0.9f
private const val GLASS_FALLBACK_ALPHA = 0.97f
