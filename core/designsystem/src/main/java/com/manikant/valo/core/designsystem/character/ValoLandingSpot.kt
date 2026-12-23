package com.manikant.valo.core.designsystem.character

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement

/**
 * Where the splash screen's coin lands (APP_SPEC §3: "Valo slides into the Home header"): the
 * first screen marks its [ValoCharacter] with [valoLandingSpot], and the splash's exit animation
 * flies the coin to [coin] before handing over. The latest marked character wins; a character
 * that leaves the screen clears its mark.
 */
class ValoLandingSpot {
    private var owner: Any? = null

    /** The coin's bounds in window pixels, or `null` when no character on screen is marked. */
    var coin: Rect? = null
        private set

    internal fun mark(by: Any, coin: Rect) {
        owner = by
        this.coin = coin
    }

    internal fun clear(by: Any) {
        if (owner === by) {
            owner = null
            coin = null
        }
    }

    companion object {
        /** The coin's centre and radius in the character's 100-unit grid (see `ValoCoinDrawing.kt`). */
        internal val COIN_CENTRE = Offset(50f, 48f)
        internal const val COIN_RADIUS = 31f
        internal const val GRID = 100f

        /** The coin inside a character drawn in [bounds] (square, as `ValoCharacter` always is). */
        fun coinIn(bounds: Rect): Rect {
            val unit = bounds.minDimension / GRID
            val centre = bounds.topLeft + COIN_CENTRE * unit
            return Rect(centre, COIN_RADIUS * unit)
        }
    }
}

/** The landing spot the app provides for the splash's coin; `null` where nothing listens. */
val LocalValoLandingSpot = staticCompositionLocalOf<ValoLandingSpot?> { null }

/**
 * Marks this [ValoCharacter] as where the splash's coin lands, in [spot] (pass
 * `LocalValoLandingSpot.current`). Does nothing when [spot] is `null`.
 */
fun Modifier.valoLandingSpot(spot: ValoLandingSpot?): Modifier =
    if (spot == null) this else this then LandingSpotElement(spot)

private data class LandingSpotElement(val spot: ValoLandingSpot) : ModifierNodeElement<LandingSpotNode>() {
    override fun create() = LandingSpotNode(spot)

    override fun update(node: LandingSpotNode) {
        if (node.spot !== spot) {
            node.spot.clear(node)
            node.spot = spot
        }
    }
}

private class LandingSpotNode(var spot: ValoLandingSpot) :
    Modifier.Node(),
    GlobalPositionAwareModifierNode {

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        spot.mark(this, ValoLandingSpot.coinIn(coordinates.boundsInWindow()))
    }

    override fun onDetach() {
        spot.clear(this)
    }
}
