package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuesEngineTest {

    private val december = DateRange(date("2026-12-11"), date("2026-12-31"))

    private fun cycle(statement: String, due: String, total: Long?, min: Long?, paid: Long, card: String = "card") =
        CardCycle(card, date(statement), date(due), total?.let(::inr), min?.let(::inr), inr(paid))

    private fun dues(cycles: List<CardCycle> = emptyList(), txns: List<Transaction> = emptyList()) =
        DuesEngine(snapshot(txns, cycles = cycles)).upcoming(december)

    @Test
    fun `a card bill due in the range is what is left of its total`() {
        val view = dues(listOf(cycle("2026-12-05", "2026-12-23", 5_172_00, 258_60, 1_000_00)))
        val bill = view.dues.single()
        assertEquals(DueKind.CARD_BILL, bill.kind)
        assertEquals(date("2026-12-23"), bill.date)
        assertEquals(inr(4_172_00), bill.amount)
        assertEquals(inr(5_172_00), bill.totalDue)
        assertEquals(inr(258_60), bill.minDue)
        assertEquals(inr(1_000_00), bill.paid)
        assertEquals(DueStatus.PARTLY_PAID, bill.status)
        assertFalse(bill.overdue)
        assertTrue(bill.fromMoneyHeld)
        assertEquals("card", bill.label)
        assertEquals(inr(4_172_00), view.total)
    }

    @Test
    fun `paid, unpaid and BNPL bills`() {
        val view = dues(
            listOf(
                cycle("2026-11-18", "2026-12-12", 45_404_13, 2_270_20, 45_404_13),
                cycle("2026-12-01", "2026-12-21", 2_328_00, 2_328_00, 0, card = "bnpl"),
            ),
        )
        assertEquals(listOf(DueStatus.PAID, DueStatus.UNPAID), view.dues.map { it.status })
        assertEquals(listOf(DueKind.CARD_BILL, DueKind.BNPL_BILL), view.dues.map { it.kind })
        assertEquals(inr(0), view.dues.first().amount)
        assertEquals(inr(2_328_00), view.total)
        assertEquals(1, view.open.size)
    }

    @Test
    fun `a bill not yet stated by the as-of day, or due outside the range, is not listed`() {
        val view = dues(
            listOf(
                cycle("2026-12-18", "2027-01-07", 17_559_85, 877_99, 0),
                cycle("2026-10-18", "2026-11-07", 1_000_00, 50_00, 1_000_00),
            ),
        )
        assertTrue(view.dues.isEmpty())
    }

    @Test
    fun `the latest bill left unpaid after its due date is overdue`() {
        val view = dues(
            listOf(
                cycle("2026-10-22", "2026-11-09", 9_000_00, 450_00, 9_000_00),
                cycle("2026-11-22", "2026-12-10", 20_611_82, 1_030_59, 5_000_00),
            ),
        )
        val overdue = view.dues.single()
        assertTrue(overdue.overdue)
        assertEquals(date("2026-12-10"), overdue.date)
        assertEquals(inr(15_611_82), overdue.amount)
    }

    @Test
    fun `without a total the minimum due is owed, and without either the bill is left out`() {
        val view = dues(
            listOf(
                cycle("2026-12-01", "2026-12-20", null, 500_00, 100_00),
                cycle("2026-12-02", "2026-12-21", null, null, 0, card = "bnpl"),
            ),
        )
        val bill = view.dues.single()
        assertEquals(inr(400_00), bill.amount)
        assertNull(bill.totalDue)
    }

    @Test
    fun `recurring payments are expected on their next dates`() {
        val mandate = listOf("2026-09-20", "2026-10-20", "2026-11-20").mapIndexed { i, on ->
            txn("t$i", on, ACCOUNT, TxnKind.PURCHASE, 119_00, category = "subscriptions", merchant = "k-tunebox")
        }
        val cardPlan = listOf("2026-09-12", "2026-10-12", "2026-11-12").mapIndexed { i, on ->
            txn("s$i", on, CARD, TxnKind.PURCHASE, 649_00, category = "subscriptions", merchant = "k-streamly")
        }
        val view = dues(txns = mandate + cardPlan)
        assertEquals(listOf(date("2026-12-12"), date("2026-12-20")), view.dues.map { it.date })
        val (streamly, tunebox) = view.dues
        assertEquals(DueKind.SUBSCRIPTION, tunebox.kind)
        assertEquals(DueStatus.EXPECTED, tunebox.status)
        assertEquals(inr(119_00), tunebox.amount)
        assertEquals("k-tunebox", tunebox.payeeId)
        assertTrue(tunebox.fromMoneyHeld)
        assertFalse(streamly.fromMoneyHeld)
        assertFalse(tunebox.estimated)
        assertEquals(inr(768_00), view.total)
    }

    @Test
    fun `a weekly payment is due every week of the range, and a stopped one never`() {
        val weekly = listOf("2026-11-13", "2026-11-20", "2026-11-27", "2026-12-04").mapIndexed { i, on ->
            txn("w$i", on, ACCOUNT, TxnKind.PURCHASE, 300_00, merchant = "k-class")
        }
        val stopped = (1..3).map { txn("e$it", "2026-0$it-03", CARD, TxnKind.EMI, 4_165_00, merchant = "k-shop") }
        val view = dues(txns = weekly + stopped)
        assertEquals(
            listOf("2026-12-11", "2026-12-18", "2026-12-25").map(::date),
            view.dues.map { it.date },
        )
        assertTrue(view.dues.all { it.kind == DueKind.BILL })
    }

    @Test
    fun `a payment expected before the as-of day and not seen yet is overdue`() {
        val mandate = listOf("2026-09-08", "2026-10-08", "2026-11-08").mapIndexed { i, on ->
            txn("t$i", on, ACCOUNT, TxnKind.PURCHASE, 999_00, merchant = "k-netnova")
        }
        val view = DuesEngine(
            snapshot(mandate),
        ).upcoming(DateRange(date("2026-12-01"), date("2026-12-31")), date("2026-12-11"))
        val due = view.dues.single()
        assertEquals(date("2026-12-08"), due.date)
        assertTrue(due.overdue)
    }
}
