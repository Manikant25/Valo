package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Test

class SpendEngineTest {

    private val month = listOf(
        txn("salary", "2026-01-31", ACCOUNT, TxnKind.INCOME, 1_00_000_00),
        txn("groceries", "2026-01-03", ACCOUNT, TxnKind.PURCHASE, 2_000_00, category = "groceries"),
        txn("fuel", "2026-01-04", DEBIT_CARD, TxnKind.PURCHASE, 1_500_00, category = "fuel"),
        txn("shoes", "2026-01-10", CARD, TxnKind.PURCHASE, 5_000_00, category = "shopping"),
        txn("shoes-back", "2026-02-02", CARD, TxnKind.REFUND, 5_000_00, category = "shopping"),
        txn("emi", "2026-01-12", CARD, TxnKind.EMI, 2_450_00, category = "emi_loans"),
        txn("fee", "2026-01-25", ACCOUNT, TxnKind.FEE, 17_70, category = "fees_interest"),
        txn("interest", "2026-01-31", ACCOUNT, TxnKind.INTEREST, 120_00, direction = Direction.CREDIT),
        txn("to-savings", "2026-01-02", ACCOUNT, TxnKind.INTERNAL_TRANSFER, 10_000_00),
        txn("card-bill", "2026-01-20", ACCOUNT, TxnKind.CARD_BILL_PAYMENT, 6_210_00),
        txn("card-paid", "2026-01-20", CARD, TxnKind.CARD_BILL_PAYMENT, 6_210_00, direction = Direction.CREDIT),
        txn("lite-load", "2026-01-05", ACCOUNT, TxnKind.TOPUP, 500_00),
        txn("lite-tea", "2026-01-06", LITE, TxnKind.PURCHASE, 20_00, category = "dining_out"),
        txn("atm", "2026-01-07", ACCOUNT, TxnKind.ATM_WITHDRAWAL, 2_000_00),
        txn("failed", "2026-01-08", ACCOUNT, TxnKind.FAILED, 999_00, category = "groceries"),
        txn("reversal", "2026-01-09", ACCOUNT, TxnKind.REVERSAL, 999_00, category = "groceries"),
        txn("partial-refund", "2026-01-15", ACCOUNT, TxnKind.REFUND, 500_00, category = "other"),
    )
    private val links = listOf(
        refundOf("shoes-back", "shoes"),
        refundOf("partial-refund", "groceries"),
        pair("card-bill", "card-paid"),
    )
    private val engine = SpendEngine(snapshot(month, links))

    @Test
    fun `Spent counts spending on the day it happens, card spends included, never own moves or failed debits`() {
        val spent = engine.spent(JANUARY)
        val expected = 2_000_00 + 1_500_00 + 5_000_00 + 2_450_00 + 17_70 + 20_00 - 500_00L
        assertEquals(inr(expected), spent.total)
        assertEquals(7, spent.transactionCount)
    }

    @Test
    fun `a refund subtracts from the refunded purchase's category, in the refund's month`() {
        val january = engine.spent(JANUARY).byCategory
        assertEquals(inr(1_500_00), january["groceries"])
        assertEquals(inr(5_000_00), january["shopping"])
        assertEquals(null, january["other"])
        assertEquals(mapOf("shopping" to inr(-5_000_00)), engine.spent(FEBRUARY).byCategory)
    }

    @Test
    fun `Spent splits by instrument and channel`() {
        val spent = engine.spent(JANUARY)
        assertEquals(inr(7_450_00), spent.byInstrument["card"])
        assertEquals(inr(7_450_00), spent.byChannel[SpendChannel.CREDIT_CARD])
        assertEquals(inr(1_500_00), spent.byChannel[SpendChannel.DEBIT_CARD])
        assertEquals(inr(20_00), spent.byChannel[SpendChannel.UPI_LITE_WALLET])
        assertEquals(inr(2_000_00 + 17_70 - 500_00), spent.byChannel[SpendChannel.ACCOUNT])
    }

    @Test
    fun `Cash flow shows card spending on the bill payment day`() {
        val flow = engine.cashFlow(JANUARY)
        assertEquals(inr(1_00_000_00 + 120_00), flow.moneyIn)
        val out = 2_000_00 + 1_500_00 + 17_70 + 6_210_00 + 20_00 - 500_00L
        assertEquals(inr(out), flow.moneyOut)
        assertEquals(inr(1_00_120_00 - out), flow.net)
    }

    @Test
    fun `a card refund is Spent but not Cash flow`() {
        val flow = engine.cashFlow(FEBRUARY)
        assertEquals(inr(0), flow.moneyIn)
        assertEquals(inr(0), flow.moneyOut)
    }

    @Test
    fun `money into investments and to the user's own accounts is not spending or money out (#294)`() {
        val engine = SpendEngine(
            snapshot(
                listOf(
                    txn("salary", "2026-01-01", ACCOUNT, TxnKind.INCOME, 50_000_00),
                    txn("fund", "2026-01-05", ACCOUNT, TxnKind.INVESTMENT, 10_000_00),
                    txn("self", "2026-01-06", ACCOUNT, TxnKind.INTERNAL_TRANSFER, 20_000_00),
                    txn("shop", "2026-01-07", ACCOUNT, TxnKind.PURCHASE, 1_000_00),
                ),
            ),
        )

        assertEquals(inr(1_000_00), engine.spent(JANUARY).total)
        val flow = engine.cashFlow(JANUARY)
        assertEquals(inr(1_000_00), flow.moneyOut)
        assertEquals("what is invested stays in savings", inr(49_000_00), flow.net)
    }

    @Test
    fun `invested and moved to other accounts are shown beside Spent, a move within the map is not (#294)`() {
        val engine = SpendEngine(
            snapshot(
                listOf(
                    txn("fund", "2026-01-05", ACCOUNT, TxnKind.INVESTMENT, 10_000_00),
                    txn("redeemed", "2026-01-09", ACCOUNT, TxnKind.INVESTMENT, 3_000_00, Direction.CREDIT),
                    txn("away", "2026-01-06", ACCOUNT, TxnKind.INTERNAL_TRANSFER, 20_000_00),
                    txn("out", "2026-01-07", ACCOUNT, TxnKind.INTERNAL_TRANSFER, 500_00),
                    txn("in", "2026-01-07", LITE, TxnKind.INTERNAL_TRANSFER, 500_00, Direction.CREDIT),
                    txn("shop", "2026-01-08", ACCOUNT, TxnKind.PURCHASE, 1_000_00),
                ),
                links = listOf(pair("out", "in")),
            ),
        )

        val notSpent = engine.notSpent(JANUARY)

        assertEquals(inr(10_000_00), notSpent.invested)
        assertEquals(inr(20_000_00), notSpent.movedOut)
        assertEquals(inr(1_000_00), engine.spent(JANUARY).total)
    }

    @Test
    fun `uncategorised spends are other`() {
        val engine = SpendEngine(snapshot(listOf(txn("x", "2026-01-03", ACCOUNT, TxnKind.PURCHASE, 100_00))))
        assertEquals(mapOf(SpendEngine.UNCATEGORIZED to inr(100_00)), engine.spent(JANUARY).byCategory)
    }

    @Test
    fun `a day is read in the user's time zone`() {
        val lateNight = txn("late", "2026-01-31 23:59", ACCOUNT, TxnKind.PURCHASE, 100_00, category = "dining_out")
        val engine = SpendEngine(snapshot(listOf(lateNight)))
        assertEquals(inr(100_00), engine.spent(JANUARY).total)
        assertEquals(inr(0), engine.spent(FEBRUARY).total)
    }
}
