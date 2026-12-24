package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import com.manikant.valo.feature.alerts.impl.store.AlertsState
import com.manikant.valo.feature.alerts.impl.store.InMemoryAlertsStore
import com.manikant.valo.feature.alerts.impl.store.StoreAlertPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Onboarding's alert switches (O-13) are the Alerts settings' switches, in the same store. */
class StoreAlertPreferencesTest {

    @Test
    fun `everything starts off`() = runTest {
        assertTrue(StoreAlertPreferences(InMemoryAlertsStore()).enabled.first().isEmpty())
    }

    @Test
    fun `each switch sets its own kind in the stored settings`() = runTest {
        val store = InMemoryAlertsStore(AlertsState(settings = AlertSettings(amountsOnLockScreen = true)))
        val preferences = StoreAlertPreferences(store)

        preferences.setEnabled(AlertType.SCAMS, on = true)
        preferences.setEnabled(AlertType.DUES, on = true)
        assertEquals(setOf(AlertType.SCAMS, AlertType.DUES), preferences.enabled.first())

        preferences.setEnabled(AlertType.DUES, on = false)
        preferences.setEnabled(AlertType.REFUNDS, on = true)
        val settings = store.state.first().settings
        assertEquals(
            AlertSettings(scams = true, refunds = true, amountsOnLockScreen = true),
            settings,
        )
        assertTrue("the daily check follows refunds", settings.needsDailyCheck)
    }

    @Test
    fun `every type maps to one alert kind`() = runTest {
        val store = InMemoryAlertsStore()
        val preferences = StoreAlertPreferences(store)
        AlertType.entries.forEach { preferences.setEnabled(it, on = true) }
        val settings = store.state.first().settings
        assertTrue(AlertKind.entries.all(settings::notifies))
        assertEquals(AlertType.entries.toSet(), preferences.enabled.first())
    }
}
