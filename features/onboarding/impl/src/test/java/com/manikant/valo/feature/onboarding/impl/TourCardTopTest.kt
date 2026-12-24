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
}
