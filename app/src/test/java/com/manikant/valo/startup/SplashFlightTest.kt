package com.manikant.valo.startup

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class SplashFlightTest {

    /** Where the icon's coin ends up after the flight, scaling about the view's centre. */
    private fun landed(left: Float, top: Float, size: Float, flight: SplashFlight): Rect {
        val centre = Offset(left + size / 2 + flight.dx, top + size / 2 + flight.dy)
        val unit = size / 108f * flight.scale
        return Rect(centre + Offset(0f, -1.5f * unit), 30f * unit)
    }

    @Test
    fun `the splash coin lands exactly on the target coin`() {
        val target = Rect(Offset(80f, 240f), 34.72f)
        val flight = splashFlight(left = 300f, top = 900f, width = 480f, height = 480f, target = target)
        val coin = landed(300f, 900f, 480f, flight)
        assertEquals(target.center.x, coin.center.x, 0.01f)
        assertEquals(target.center.y, coin.center.y, 0.01f)
        assertEquals(target.width, coin.width, 0.01f)
    }

    @Test
    fun `a target the same size and place as the icon's coin means no move`() {
        val unit = 480f / 108f
        val target = Rect(Offset(300f + 54f * unit, 900f + 52.5f * unit), 30f * unit)
        val flight = splashFlight(300f, 900f, 480f, 480f, target)
        assertEquals(0f, flight.dx, 0.01f)
        assertEquals(0f, flight.dy, 0.01f)
        assertEquals(1f, flight.scale, 0.001f)
    }
}
