package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.DueKind
import com.manikant.valo.feature.alerts.impl.AlertsTestData.CARD
import com.manikant.valo.feature.alerts.impl.AlertsTestData.at
import com.manikant.valo.feature.alerts.impl.AlertsTestData.eur
import com.manikant.valo.feature.alerts.impl.AlertsTestData.ledger
import com.manikant.valo.feature.alerts.impl.AlertsTestData.paceLedger
import com.manikant.valo.feature.alerts.impl.AlertsTestData.scamTrace
import com.manikant.valo.feature.alerts.impl.AlertsTestData.txn
import com.manikant.valo.feature.alerts.impl.engine.AlertsEngine
import com.manikant.valo.feature.alerts.impl.engine.isIn
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsEngineTest {

    private val engine = AlertsEngine()
    private val today = LocalDate(2026, 3, 14)

    @Test
    fun `a category spending faster than its usual pace alerts, a steady one doesn't`() {
        val pace = engine.pace(paceLedger(today).snapshot, today)

        assertEquals(1, pace.size)
        val alert = pace.single()
        assertEquals("pace:food_delivery:2026-03-14", alert.id)
        assertEquals("food_delivery", alert.category)
        assertEquals(eur(200), alert.spent)
        assertEquals(eur(100), alert.usual)
        assertEquals(eur(100), alert.over)
    }

    @Test
    fun `pace waits for two months of history`() {
        val young = ledger(
            listOf(
                txn("old", LocalDate(2026, 2, 3), 10),
                txn("new", today, 500),
            ),
        )
        assertTrue(engine.pace(young.snapshot, today).isEmpty())
    }

    @Test
    fun `pace looks back a week, one alert per category and day`() {
        val inAWeek = LocalDate(2026, 3, 20)
        val ids = engine.pace(paceLedger(today).snapshot, inAWeek).map { it.id }
        assertEquals(listOf("pace:food_delivery:2026-03-14"), ids)
        assertTrue(engine.pace(paceLedger(today).snapshot, LocalDate(2026, 3, 22)).isEmpty())
    }

    @Test
    fun `an unpaid card bill due within three days alerts, a later or paid one doesn't`() {
        val soon = CardCycle(CARD.id, LocalDate(2026, 3, 1), LocalDate(2026, 3, 16), eur(420), eur(40), eur(0))
        val paid = CardCycle(CARD.id, LocalDate(2026, 2, 1), LocalDate(2026, 3, 15), eur(300), eur(30), eur(300))
        val dues = engine.dues(ledger(emptyList(), listOf(soon, paid)).snapshot, today)

        assertEquals(1, dues.size)
        val due = dues.single()
        assertEquals(DueKind.CARD_BILL, due.dueKind)
        assertEquals(2, due.daysLeft)
        assertEquals(eur(420), due.amount)
        assertEquals("Example Card", due.label)

        val later = CardCycle(CARD.id, LocalDate(2026, 3, 1), LocalDate(2026, 3, 25), eur(420), eur(40), eur(0))
        assertTrue(engine.dues(ledger(emptyList(), listOf(later)).snapshot, today).isEmpty())
    }

    @Test
    fun `a due alert read or dismissed under its payee's former id stays read or dismissed`() {
        // A monthly subscription paid on the 16th; printings since joined its merchant with an
        // older one, so its id is now "k-streamly" and was "k-streamlyplus" (#148).
        val payments = listOf(LocalDate(2025, 12, 16), LocalDate(2026, 1, 16), LocalDate(2026, 2, 16)).map { day ->
            txn(
                "s$day",
                day,
                9,
            ).copy(merchantId = "k-streamly", counterparty = "STREAMLY*JPR", categoryId = "subscriptions")
        }
        val ledger = ledger(payments).copy(merchantAliases = mapOf("k-streamlyplus" to "k-streamly"))
        val due = engine.dues(ledger.snapshot, today, ledger.merchantAliases).single()
        assertEquals("due:${due.dueKind}:acct:k-streamly:2026-03-16", due.id)
        assertEquals(listOf("due:${due.dueKind}:acct:k-streamlyplus:2026-03-16"), due.formerIds)
        assertTrue(due.isIn(listOf("due:${due.dueKind}:acct:k-streamlyplus:2026-03-16")))
        assertFalse(due.isIn(listOf("due:${due.dueKind}:acct:k-other:2026-03-16")))
    }

    @Test
    fun `a failed payment alerts once no refund came in more than five days`() {
        val failed = txn("t1", LocalDate(2026, 3, 7), 35, kind = TxnKind.FAILED, category = null)
        val waiting = ledger(listOf(failed))

        val refunds = engine.refunds(waiting, today)
        assertEquals(listOf("refund:t1"), refunds.map { it.id })
        assertEquals(7, refunds.single().daysWaiting)
        assertEquals("Corner Shop", refunds.single().payee)

        assertTrue(engine.refunds(waiting, LocalDate(2026, 3, 12)).isEmpty())
    }

    @Test
    fun `only live scam messages become scam alerts`() {
        val live = scamTrace("m1", at(today))
        val backfilled = scamTrace("m2", at(today), MessageOrigin.BACKFILL)

        val records = AlertsEngine.liveScams(listOf(live, backfilled, live))

        assertEquals(listOf("scam:m1"), records.map { it.id })
        assertEquals("scam-kyc", records.single().rule)
        assertEquals("VK-NOTABANK", records.single().sender)
    }
}
