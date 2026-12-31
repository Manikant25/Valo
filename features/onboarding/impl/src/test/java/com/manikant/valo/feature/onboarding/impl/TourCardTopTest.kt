package com.manikant.valo.feature.onboarding.impl

import androidx.compose.ui.geometry.Rect
import com.manikant.valo.feature.onboarding.impl.ui.tourCardTop
import org.junit.Assert.assertEquals
import org.junit.Test

class TourCardTopTest {

    @Test
    fun `with no target the hint sits at the bottom`() {
        assertEquals(800, tourCardTop(hole = null, cardHeight = 200, areaHeight = 1000))
    }

    @Test
    fun `the hint sits right under its target when it fits`() {
        assertEquals(400, tourCardTop(Rect(0f, 100f, 360f, 400f), cardHeight = 200, areaHeight = 1000))
    }

    @Test
    fun `the hint sits right above a target near the bottom`() {
        // The Valo button in the bottom bar.
        assertEquals(700, tourCardTop(Rect(150f, 900f, 210f, 980f), cardHeight = 200, areaHeight = 1000))
    }

    @Test
    fun `a target too tall for either side keeps the hint on the roomier side, inside the area`() {
        assertEquals(600, tourCardTop(Rect(0f, 50f, 360f, 700f), cardHeight = 400, areaHeight = 1000))
        assertEquals(0, tourCardTop(Rect(0f, 350f, 360f, 990f), cardHeight = 400, areaHeight = 1000))
    }

    /** #243 QA-49: the bottom bar starts at 900 px; the hint never reaches into it. */
    @Test
    fun `with no target the hint sits above the bottom bar`() {
        assertEquals(700, tourCardTop(hole = null, cardHeight = 200, areaHeight = 1000, keepClearTop = 900))
    }

    @Test
    fun `a hint that would run into the bottom bar goes above its target`() {
        // On main it went below (750), over the bar.
        // Below the card would end at 950, inside the bar (850): above instead.
        assertEquals(
            300,
            tourCardTop(Rect(0f, 500f, 360f, 750f), cardHeight = 200, areaHeight = 1000, keepClearTop = 850),
        )
    }

    @Test
    fun `the Valo button's hint ends above the button and the bar`() {
        // The raised button (870) pokes above the bar's top edge (880): the hint ends at the button.
        assertEquals(
            670,
            tourCardTop(Rect(150f, 870f, 210f, 980f), cardHeight = 200, areaHeight = 1000, keepClearTop = 880),
        )
    }
}
