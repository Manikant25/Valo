package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.feature.alerts.impl.notify.AlertActionReceiver
import com.manikant.valo.feature.alerts.impl.store.AlertsState
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertActionReceiverTest {

    private val today = LocalDate(2026, 3, 14)

    @Test
    fun `snooze today marks the alert read and quiets pace alerts for the day`() {
        val state = AlertActionReceiver.apply(AlertActionReceiver.ACTION_SNOOZE_TODAY, "pace:a", today, AlertsState())
        assertEquals("2026-03-14", state.paceSnoozedOn)
        assertEquals(listOf("pace:a"), state.read)
    }

    @Test
    fun `remind tomorrow lets a due reminder be considered again from the next day`() {
        val before = AlertsState(seen = listOf("due:a", "due:b"))
        val state = AlertActionReceiver.apply(AlertActionReceiver.ACTION_REMIND_TOMORROW, "due:a", today, before)
        assertEquals(mapOf("due:a" to "2026-03-15"), state.remindOn)
        assertEquals(listOf("due:b"), state.seen)
    }

    @Test
    fun `an unknown action changes nothing`() {
        val before = AlertsState(seen = listOf("due:a"))
        assertEquals(before, AlertActionReceiver.apply("other", "due:a", today, before))
    }
}
