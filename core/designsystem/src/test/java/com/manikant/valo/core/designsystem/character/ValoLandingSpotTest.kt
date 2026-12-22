package com.manikant.valo.core.designsystem.character

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ValoLandingSpotTest {

    @Test
    fun `the coin sits at the grid's coin, scaled to the character's size`() {
        val coin = ValoLandingSpot.coinIn(Rect(Offset(100f, 200f), Size(200f, 200f)))
        assertEquals(Offset(200f, 296f), coin.center)
        assertEquals(124f, coin.width, 0.001f)
    }

    @Test
    fun `only the character that marked the spot can clear it`() {
        val spot = ValoLandingSpot()
        val home = Any()
        val lock = Any()
        spot.mark(home, Rect(0f, 0f, 1f, 1f))
        spot.mark(lock, Rect(0f, 0f, 2f, 2f))
        spot.clear(home)
        assertEquals(Rect(0f, 0f, 2f, 2f), spot.coin)
        spot.clear(lock)
        assertNull(spot.coin)
    }
}
