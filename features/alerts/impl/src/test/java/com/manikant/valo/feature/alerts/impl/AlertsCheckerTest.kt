package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.data.fixture.FixtureTruth
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.feature.alerts.impl.AlertsTestData.CARD
import com.manikant.valo.feature.alerts.impl.AlertsTestData.at
import com.manikant.valo.feature.alerts.impl.AlertsTestData.eur
import com.manikant.valo.feature.alerts.impl.AlertsTestData.ledger
import com.manikant.valo.feature.alerts.impl.AlertsTestData.paceLedger
import com.manikant.valo.feature.alerts.impl.AlertsTestData.scamTrace
import com.manikant.valo.feature.alerts.impl.engine.Alert
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.notify.AlertNotifier
import com.manikant.valo.feature.alerts.impl.notify.AlertsChecker
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import com.manikant.valo.feature.alerts.impl.store.AlertsState
import com.manikant.valo.feature.alerts.impl.store.InMemoryAlertsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

class AlertsCheckerTest {

    private val today = LocalDate(2026, 3, 14)
    private var now = at(today, hour = 15)
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private val notifier = RecordingNotifier()
    private val all = AlertKind.entries.toSet()

    private fun checker(settings: AlertSettings, state: AlertsState = AlertsState()) =
        InMemoryAlertsStore(state.copy(settings = settings)).let { it to AlertsChecker(it, notifier, clock) }

    @Test
    fun `a live scam notifies when scam warnings are on, and only once`() = runTest {
        val (store, checker) = checker(AlertSettings(scams = true))
        val state = PipelineState(messages = listOf(scamTrace("m1", at(today, hour = 14))))

        checker.check(state, all)
        checker.check(state, all)

        assertEquals(listOf("scam:m1"), notifier.posted.map { it.id })
        assertEquals(listOf("scam:m1"), store.state.first().scams.map { it.id })
    }

    @Test
    fun `alerts whose kind is off are kept for the inbox but never notify, even when turned on later`() = runTest {
        val (store, checker) = checker(AlertSettings())
        val state = PipelineState(messages = listOf(scamTrace("m1", at(today, hour = 14))))

        checker.check(state, all)
        store.update { it.copy(settings = AlertSettings(scams = true)) }
        checker.check(state, all)

        assertTrue(notifier.posted.isEmpty())
        assertEquals(listOf("scam:m1"), store.state.first().scams.map { it.id })
    }

    @Test
    fun `only the kinds a caller checks are considered`() = runTest {
        val due = CardCycle(CARD.id, LocalDate(2026, 3, 1), LocalDate(2026, 3, 16), eur(420), eur(40), eur(0))
        val (_, checker) = checker(AlertSettings(dues = true))
        val state = PipelineState(ledger = ledger(emptyList(), listOf(due)))

        checker.check(state, setOf(AlertKind.SCAM, AlertKind.PACE))
        assertTrue(notifier.posted.isEmpty())

        checker.check(state, setOf(AlertKind.DUE))
        assertEquals(listOf(AlertKind.DUE), notifier.posted.map { it.kind })
    }

    @Test
    fun `at most three non-urgent notifications a day, scams beyond the cap`() = runTest {
        val (_, checker) = checker(
            AlertSettings(pace = true, scams = true),
            AlertsState(sentOn = today.toString(), sentToday = 3),
        )
        val state = PipelineState(
            ledger = paceLedger(today),
            messages = listOf(scamTrace("m1", at(today, hour = 14))),
        )

        checker.check(state, all)

        assertEquals(listOf(AlertKind.SCAM), notifier.posted.map { it.kind })
    }

    @Test
    fun `a pace alert notifies on its day, the count starts again each day`() = runTest {
        val (store, checker) = checker(
            AlertSettings(pace = true),
            AlertsState(sentOn = "2026-03-13", sentToday = 3),
        )

        checker.check(PipelineState(ledger = paceLedger(today)), all)

        assertEquals(listOf("pace:food_delivery:2026-03-14"), notifier.posted.map { it.id })
        assertEquals(1, store.state.first().sentToday)
    }

    @Test
    fun `old scams and dismissed alerts don't notify`() = runTest {
        val (_, checker) = checker(AlertSettings(scams = true), AlertsState(dismissed = listOf("scam:m2")))
        val state = PipelineState(
            messages = listOf(
                scamTrace("m1", at(LocalDate(2026, 3, 12))),
                scamTrace("m2", at(today, hour = 14)),
            ),
        )

        checker.check(state, all)

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun `nothing is checked while restoring or with a generator persona loaded`() = runTest {
        val (store, checker) = checker(AlertSettings(scams = true))
        val messages = listOf(scamTrace("m1", at(today, hour = 14)))

        checker.check(PipelineState(messages = messages, activity = Activity(ActivityKind.RESTORING)), all)
        checker.check(PipelineState(messages = messages, fixture = PERSONA), all)

        assertTrue(notifier.posted.isEmpty())
        assertTrue(store.state.first().scams.isEmpty())
    }

    @Test
    fun `no notification when the system refuses them, and they aren't saved up for later`() = runTest {
        notifier.allowed = false
        val (store, checker) = checker(AlertSettings(scams = true))

        checker.check(PipelineState(messages = listOf(scamTrace("m1", at(today, hour = 14)))), all)

        assertTrue(notifier.posted.isEmpty())
        assertEquals(listOf("scam:m1"), store.state.first().seen)
    }

    @Test
    fun `quiet hours hold every alert but a scam warning until they end`() = runTest {
        val (store, checker) = checker(AlertSettings(pace = true, scams = true))
        val state = PipelineState(
            ledger = paceLedger(today),
            messages = listOf(scamTrace("m1", at(today, hour = 22))),
        )

        now = at(today, hour = 23)
        checker.check(state, all)
        assertEquals(listOf(AlertKind.SCAM), notifier.posted.map { it.kind })
        assertEquals(listOf("scam:m1"), store.state.first().seen)

        now = at(today.plus(1, DateTimeUnit.DAY), hour = 9)
        checker.check(
            PipelineState(ledger = paceLedger(today.plus(1, DateTimeUnit.DAY)), messages = state.messages),
            all,
        )
        assertEquals(listOf(AlertKind.SCAM, AlertKind.PACE), notifier.posted.map { it.kind })
    }

    @Test
    fun `quiet hours off, nothing is held`() = runTest {
        val (_, checker) = checker(AlertSettings(pace = true, quietHours = false))
        now = at(today, hour = 23)

        checker.check(PipelineState(ledger = paceLedger(today)), all)

        assertEquals(listOf(AlertKind.PACE), notifier.posted.map { it.kind })
    }

    @Test
    fun `remind tomorrow leaves a due reminder out until the next day`() = runTest {
        val due = CardCycle(CARD.id, LocalDate(2026, 3, 1), LocalDate(2026, 3, 16), eur(420), eur(40), eur(0))
        val (store, checker) = checker(AlertSettings(dues = true))
        val state = PipelineState(ledger = ledger(emptyList(), listOf(due)))
        checker.check(state, all)
        val id = notifier.posted.single().id

        store.update { it.copy(remindOn = it.remindOn + (id to "2026-03-15"), seen = it.seen - id) }
        checker.check(state, all)
        assertEquals(1, notifier.posted.size)

        now = at(LocalDate(2026, 3, 15), hour = 9)
        checker.check(state, all)
        assertEquals(listOf(id, id), notifier.posted.map { it.id })
        assertTrue(store.state.first().remindOn.isEmpty())
    }

    @Test
    fun `snooze today keeps pace alerts in the inbox for the rest of the day`() = runTest {
        val (store, checker) = checker(AlertSettings(pace = true), AlertsState(paceSnoozedOn = today.toString()))

        checker.check(PipelineState(ledger = paceLedger(today)), all)

        assertTrue(notifier.posted.isEmpty())
        assertEquals(listOf("pace:food_delivery:2026-03-14"), store.state.first().seen)
    }

    private companion object {
        val PERSONA = FixtureTruth("synthetic", 0, emptyMap(), 0, emptyList(), 0, 0, emptyList())
    }

    private class RecordingNotifier : AlertNotifier {
        var allowed = true
        val posted = mutableListOf<Alert>()

        override fun canNotify() = allowed

        override suspend fun post(alert: Alert, settings: AlertSettings) {
            posted += alert
        }
    }
}
