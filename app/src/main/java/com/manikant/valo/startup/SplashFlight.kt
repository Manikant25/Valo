package com.manikant.valo.startup

import androidx.compose.ui.geometry.Rect

/** How the splash icon moves so its coin lands on a coin on screen: a translation and a scale. */
internal data class SplashFlight(val dx: Float, val dy: Float, val scale: Float)

/**
 * The move that puts the splash icon's coin onto [target] (window pixels). The icon view at
 * ([left], [top]), [width] × [height] draws `ic_valo_mark_splash`, whose 108-unit canvas puts the
 * coin's face at (54, 52.5) with a radius of 30. Views scale about their centre, so the coin's
 * offset from the centre shrinks with the scale.
 *
 * Null when there is no move to make: an icon or target with no size, or any position that is not
 * finite. A deep link or `am start` can show the splash with a zero-size icon view, and a scale of
 * 0 / 0 = NaN crashes the animator (#167).
 */
internal fun splashFlight(left: Float, top: Float, width: Float, height: Float, target: Rect): SplashFlight? {
    if (!(width > 0f && height > 0f)) return null
    val coinDiameter = width * ICON_COIN_RADIUS * 2 / ICON_CANVAS
    val scale = target.width / coinDiameter
    val centreX = left + width / 2
    val centreY = top + height / 2
    val coinOffsetY = height * (ICON_COIN_Y - ICON_CANVAS / 2) / ICON_CANVAS
    val flight = SplashFlight(
        dx = target.center.x - centreX,
        dy = target.center.y - (centreY + coinOffsetY * scale),
        scale = scale,
    )
    return flight.takeIf { it.dx.isFinite() && it.dy.isFinite() && it.scale.isFinite() && it.scale > 0f }
}

private const val ICON_CANVAS = 108f
private const val ICON_COIN_Y = 52.5f
private const val ICON_COIN_RADIUS = 30f
