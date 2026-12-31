package com.manikant.valo.feature.alerts.impl.store

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #243 QA-63: the alerts' settings travel in a backup; the phone's own history doesn't. */
class AlertsArchiveSectionTest {

    private val chosen = AlertSettings(
        pace = true,
        dues = true,
        scams = true,
        amountsOnLockScreen = true,
        quietFrom = 23 * 60,
        quietUntil = 7 * 60,
        monthlyReview = true,
        answersReady = false,
    )

    @Test
    fun theSettingsGoToTheNewPhoneAndItsOwnHistoryStays() = runTest {
        val oldPhone = InMemoryAlertsStore(AlertsState(settings = chosen, read = listOf("old-read")))
        val newPhone = InMemoryAlertsStore(AlertsState(dismissed = listOf("new-dismissed")))

        AlertsArchiveSection(newPhone).restore(AlertsArchiveSection(oldPhone).export())

        val restored = newPhone.state.first()
        assertEquals(chosen, restored.settings)
        assertEquals(listOf("new-dismissed"), restored.dismissed)
        assertTrue(restored.read.isEmpty())
    }

    @Test
    fun theArchiveNamesAreFixedAndMissingOnesTakeTheDefaults() = runTest {
        val json = AlertsArchiveSection(InMemoryAlertsStore(AlertsState(settings = chosen))).export()
        assertTrue(json.contains("\"amounts_on_lock_screen\":true"))
        assertTrue(json.contains("\"quiet_from\":1380"))

        val store = InMemoryAlertsStore()
        AlertsArchiveSection(store).restore("""{"dues":true,"a_later_switch":true}""")

        val settings = store.state.first().settings
        assertTrue(settings.dues)
        assertFalse(settings.pace)
        assertEquals(AlertSettings().quietFrom, settings.quietFrom)
        assertTrue(settings.backgroundReading)
    }
}
