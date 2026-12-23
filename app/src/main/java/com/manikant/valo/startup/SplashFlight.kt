package com.manikant.valo.startup

import androidx.compose.ui.geometry.Rect

/** How the splash icon moves so its coin lands on a coin on screen: a translation and a scale. */
internal data class SplashFlight(val dx: Float, val dy: Float, val scale: Float)

/**
 * The move that puts the splash icon's coin onto [target] (window pixels). The icon view at
 * ([left], [top]), [width] × [height] draws `ic_valo_mark_splash`, whose 108-unit canvas puts the
 * coin's face at (54, 52.5) with a radius of 30. Views scale about their centre, so the coin's
 * offset from the centre shrinks with the scale.
 */
internal fun splashFlight(left: Float, top: Float, width: Float, height: Float, target: Rect): SplashFlight {
    val coinDiameter = width * ICON_COIN_RADIUS * 2 / ICON_CANVAS
    val scale = target.width / coinDiameter
    val centreX = left + width / 2
    val centreY = top + height / 2
    val coinOffsetY = height * (ICON_COIN_Y - ICON_CANVAS / 2) / ICON_CANVAS
    return SplashFlight(
        dx = target.center.x - centreX,
        dy = target.center.y - (centreY + coinOffsetY * scale),
        scale = scale,
    )
}

private const val ICON_CANVAS = 108f
private const val ICON_COIN_Y = 52.5f
private const val ICON_COIN_RADIUS = 30f
