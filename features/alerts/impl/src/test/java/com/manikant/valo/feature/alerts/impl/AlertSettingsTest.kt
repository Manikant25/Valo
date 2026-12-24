package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertSettingsTest {

    @Test
    fun `quiet hours are 10 pm to 8 am by default, across midnight`() {
        val settings = AlertSettings()
        assertTrue(settings.isQuiet(22 * 60))
        assertTrue(settings.isQuiet(2 * 60))
        assertTrue(settings.isQuiet(8 * 60 - 1))
        assertFalse(settings.isQuiet(8 * 60))
        assertFalse(settings.isQuiet(21 * 60 + 59))
    }

    @Test
    fun `a window inside one day, an empty window and quiet hours off`() {
        val afternoon = AlertSettings(quietFrom = 13 * 60, quietUntil = 17 * 60)
        assertTrue(afternoon.isQuiet(15 * 60))
        assertFalse(afternoon.isQuiet(17 * 60))
        assertFalse(afternoon.isQuiet(23 * 60))
        assertFalse(AlertSettings(quietFrom = 9 * 60, quietUntil = 9 * 60).isQuiet(9 * 60))
        assertFalse(AlertSettings(quietHours = false).isQuiet(23 * 60))
    }
}
