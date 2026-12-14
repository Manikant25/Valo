package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyWaitingEngineTest {

    private val failed =
        txn("fail", "2026-12-29", ACCOUNT, TxnKind.FAILED, 3_318_00, counterparty = "BAZAARLY", merchant = "k-bazaarly")
    private val reversal = txn("rev", "2027-01-03", ACCOUNT, TxnKind.REVERSAL, 3_318_00)
    private val reversed = TxnLink("rev", "fail", LinkType.REVERSAL_OF)

    @Test
    fun `a failed debit with no reversal is money waiting, with the days it has waited`() {
        val view = MoneyWaitingEngine(snapshot(listOf(failed))).pendingRefunds(date("2026-12-31"))
        val pending = view.items.single()
        assertEquals("fail", pending.transactionId)
        assertEquals(inr(3_318_00), pending.amount)
        assertEquals(date("2026-12-29"), pending.failedOn)
        assertEquals(2, pending.daysWaiting)
        assertEquals("k-bazaarly", pending.payeeId)
        assertEquals("Bazaarly", pending.payeeName)
        assertEquals(inr(3_318_00), view.total)
    }

    @Test
    fun `a reversal or refund settles it from its own date on`() {
        val engine = MoneyWaitingEngine(snapshot(listOf(failed, reversal), listOf(reversed)))
        assertEquals(1, engine.pendingRefunds(date("2027-01-02")).items.size)
        assertTrue(engine.pendingRefunds(date("2027-01-03")).items.isEmpty())
        val refund = txn("refund", "2027-01-01", ACCOUNT, TxnKind.REFUND, 3_318_00)
        val refunded =
            MoneyWaitingEngine(snapshot(listOf(failed, refund), listOf(TxnLink("refund", "fail", LinkType.REFUND_OF))))
        assertTrue(refunded.pendingRefunds(date("2027-01-01")).items.isEmpty())
    }

    @Test
    fun `a failure after the as-of day is not seen, and purchases are never pending`() {
        val purchase = txn("buy", "2026-12-29", ACCOUNT, TxnKind.PURCHASE, 3_318_00)
        val engine = MoneyWaitingEngine(snapshot(listOf(failed, purchase)))
        assertTrue(engine.pendingRefunds(date("2026-12-28")).items.isEmpty())
        assertEquals(listOf("fail"), engine.pendingRefunds(date("2026-12-29")).items.map { it.transactionId })
    }

    @Test
    fun `fees and interest charged are avoidable costs, by type`() {
        val txns = listOf(
            txn("sms", "2026-03-31", ACCOUNT, TxnKind.FEE, 17_70, counterparty = "SMS ALERT CHARGES"),
            txn("annual", "2026-04-18", CARD, TxnKind.FEE, 708_00, counterparty = "Annual Fee incl GST"),
            txn("finance", "2026-02-22", CARD, TxnKind.INTEREST, 1_028_70, counterparty = "FINANCE CHARGES"),
            txn("late", "2026-02-22", CARD, TxnKind.FEE, 1_000_00, counterparty = "LATE PAYMENT FEE"),
            txn("fx", "2026-05-02", CARD, TxnKind.FEE, 88_40, counterparty = "FX MARKUP FEE"),
            txn("conv", "2026-05-03", ACCOUNT, TxnKind.FEE, 20_00, counterparty = "Convenience fee"),
            txn("earned", "2026-03-31", ACCOUNT, TxnKind.INTEREST, 1_602_45, direction = Direction.CREDIT),
            txn("next-year", "2027-01-02", ACCOUNT, TxnKind.FEE, 17_70),
        )
        val view = MoneyWaitingEngine(snapshot(txns)).avoidableCosts(DateRange(date("2026-01-01"), date("2026-12-31")))
        assertEquals(
            mapOf(
                "finance" to CostType.INTEREST,
                "late" to CostType.LATE_FEE,
                "sms" to CostType.BANK_FEE,
                "annual" to CostType.CARD_FEE,
                "fx" to CostType.FX_MARKUP,
                "conv" to CostType.CONVENIENCE_FEE,
            ),
            view.items.associate { it.transactionId to it.type },
        )
        assertEquals(inr(17_70 + 708_00 + 1_028_70 + 1_000_00 + 88_40 + 20_00), view.total)
        assertEquals(inr(1_028_70), view.byType[CostType.INTEREST])
        assertEquals("Annual Fee incl GST", view.items.single { it.transactionId == "annual" }.label)
    }

    @Test
    fun `no fees means no avoidable costs`() {
        val view = MoneyWaitingEngine(snapshot(listOf(failed))).avoidableCosts(JANUARY)
        assertTrue(view.items.isEmpty())
        assertEquals(inr(0), view.total)
    }
}
