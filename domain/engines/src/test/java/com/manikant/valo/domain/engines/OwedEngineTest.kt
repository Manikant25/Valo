package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwedEngineTest {

    private val transactions = listOf(
        txn("dec-spend", "2025-12-28", CARD, TxnKind.PURCHASE, 1_000_00),
        txn("jan-spend", "2026-01-10", CARD, TxnKind.PURCHASE, 5_000_00),
        txn("jan-emi", "2026-01-12", CARD, TxnKind.EMI, 2_450_00),
        txn("jan-refund", "2026-01-15", CARD, TxnKind.REFUND, 700_00),
        txn("jan-paid", "2026-01-20", CARD, TxnKind.CARD_BILL_PAYMENT, 3_000_00, direction = Direction.CREDIT),
        txn("jan-failed", "2026-01-21", CARD, TxnKind.FAILED, 9_999_00),
        txn("jan-reversal", "2026-01-22", CARD, TxnKind.REVERSAL, 9_999_00),
        txn("feb-spend", "2026-02-03", CARD, TxnKind.PURCHASE, 400_00),
        txn("bnpl-spend", "2026-01-17", BNPL, TxnKind.PURCHASE, 438_00),
        txn("bnpl-refund", "2026-01-27", BNPL, TxnKind.REFUND, 1_000_00),
        txn("account-spend", "2026-01-10", ACCOUNT, TxnKind.PURCHASE, 50_00),
    )
    private val cycle =
        CardCycle("card", date("2026-01-18"), date("2026-02-07"), inr(9_000_00), inr(450_00), inr(3_000_00))
    private val engine = OwedEngine(snapshot(transactions, cycles = listOf(cycle)))
    private val anchors = listOf(BalanceAnchor("card", date("2026-01-01"), inr(4_000_00)))

    @Test
    fun `owed is the anchor plus charges less payments and refunds, until paid`() {
        val line = engine.owed(JANUARY, anchors).lines.single { it.instrumentId == "card" }
        assertEquals(inr(4_000_00), line.opening)
        assertEquals(inr(7_450_00), line.charged)
        assertEquals(inr(3_000_00), line.repaid)
        assertEquals(inr(700_00), line.refunded)
        assertEquals(inr(0), line.otherCredits)
        assertEquals(inr(4_000_00 + 7_450_00 - 3_000_00 - 700_00), line.outstanding)
        assertTrue(line.anchored)
        assertEquals(cycle, line.latestCycle)
        assertEquals(inr(6_000_00), line.billedUnpaid)
    }

    @Test
    fun `an anchor after the range is walked back`() {
        val later = listOf(BalanceAnchor("card", date("2026-02-01"), inr(7_750_00)))
        val line = engine.owed(JANUARY, later).lines.single { it.instrumentId == "card" }
        assertEquals(inr(4_000_00), line.opening)
        assertEquals(inr(7_750_00), line.outstanding)
        assertEquals(inr(8_150_00), engine.owed(FEBRUARY, later).lines.single { it.instrumentId == "card" }.outstanding)
    }

    @Test
    fun `a credit balance is negative, and without an anchor the opening counts from zero`() {
        val line = engine.owed(JANUARY).lines.single { it.instrumentId == "bnpl" }
        assertFalse(line.anchored)
        assertEquals(inr(-562_00), line.outstanding)
        assertEquals(inr(1_000_00), engine.owed(JANUARY).lines.single { it.instrumentId == "card" }.opening)
    }

    @Test
    fun `only cards and BNPL accounts are owed`() {
        val view = engine.owed(JANUARY, anchors)
        assertEquals(listOf("card", "bnpl"), view.lines.map { it.instrumentId })
        assertEquals(inr(7_750_00 - 562_00), view.total)
    }
}
