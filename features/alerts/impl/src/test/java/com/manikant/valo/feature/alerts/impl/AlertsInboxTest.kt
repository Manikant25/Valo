package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.feature.alerts.impl.AlertsTestData.at
import com.manikant.valo.feature.alerts.impl.AlertsTestData.paceLedger
import com.manikant.valo.feature.alerts.impl.AlertsTestData.scamTrace
import com.manikant.valo.feature.alerts.impl.store.InMemoryAlertsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

class AlertsInboxTest {

    private val today = LocalDate(2026, 3, 14)
    private val clock = object : Clock {
        override fun now(): Instant = at(today, hour = 15)
    }

    @Test
    fun `the inbox lists the ledger's alerts and live scams, newest first, and counts the unread`() = runTest {
        val pipeline = FakePipelineRepository(
            PipelineState(ledger = paceLedger(today), messages = listOf(scamTrace("m1", at(today, hour = 14)))),
        )
        val store = InMemoryAlertsStore()
        val inbox = AlertsInbox(pipeline, store, clock, StandardTestDispatcher(testScheduler))

        assertEquals(listOf("scam:m1", "pace:food_delivery:2026-03-14"), inbox.alerts.first()!!.map { it.alert.id })
        assertEquals(2, inbox.count.first())

        inbox.markRead("scam:m1")
        assertEquals(1, inbox.count.first())

        inbox.dismiss("pace:food_delivery:2026-03-14")
        assertEquals(listOf("scam:m1"), inbox.alerts.first()!!.map { it.alert.id })
        assertEquals(0, inbox.count.first())
    }

    @Test
    fun `nothing is listed while the ledger is restored`() = runTest {
        val pipeline = FakePipelineRepository(PipelineState(activity = Activity(ActivityKind.RESTORING)))
        val inbox = AlertsInbox(pipeline, InMemoryAlertsStore(), clock, StandardTestDispatcher(testScheduler))

        assertNull(inbox.alerts.first())
        assertEquals(0, inbox.count.first())
    }
}
