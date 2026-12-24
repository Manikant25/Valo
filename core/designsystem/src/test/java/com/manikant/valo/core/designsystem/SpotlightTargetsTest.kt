package com.manikant.valo.core.designsystem

import androidx.compose.ui.geometry.Rect
import com.manikant.valo.core.designsystem.spotlight.SpotlightTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotlightTargetsTest {

    @Test
    fun `the latest mark wins and only its owner clears it`() {
        val targets = SpotlightTargets()
        val first = Any()
        val second = Any()
        targets.mark("owed", first, Rect(0f, 0f, 10f, 10f)) {}
        targets.mark("owed", second, Rect(0f, 20f, 10f, 30f)) {}
        targets.clear("owed", first)
        assertEquals(Rect(0f, 20f, 10f, 30f), targets.boundsOf("owed"))
        targets.clear("owed", second)
        assertNull(targets.boundsOf("owed"))
    }

    @Test
    fun `an element scrolled fully out of view has no bounds but can still be revealed`() {
        val targets = SpotlightTargets()
        var revealed = 0
        targets.mark("owed", Any(), Rect.Zero) { revealed++ }
        assertNull(targets.boundsOf("owed"))
        targets.reveal("owed")
        targets.reveal("nothing marked")
        assertEquals(1, revealed)
    }
}
