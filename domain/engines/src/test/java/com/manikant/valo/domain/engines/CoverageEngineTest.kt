package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverageEngineTest {

    private val transactions = listOf(
        txn("groceries", "2026-01-03", ACCOUNT, TxnKind.PURCHASE, 8_000_00, category = "groceries"),
        // ₹2,000 of cash, of which the user logged ₹300.
        txn("atm", "2026-01-05", ACCOUNT, TxnKind.ATM_WITHDRAWAL, 2_000_00),
        txn("cash-tea", "2026-01-06", CASH, TxnKind.PURCHASE, 300_00, category = "dining_out"),
        // UPI Lite loaded with both legs seen, and a wallet load seen only from the account.
        txn("lite-debit", "2026-01-07", ACCOUNT, TxnKind.TOPUP, 500_00, counterparty = "upilite@paykite"),
        txn("lite-credit", "2026-01-07", LITE, TxnKind.TOPUP, 500_00, direction = Direction.CREDIT),
        txn("lite-snack", "2026-01-08", LITE, TxnKind.PURCHASE, 120_00, category = "dining_out"),
        txn("wallet-load", "2026-01-09", ACCOUNT, TxnKind.TOPUP, 300_00, counterparty = "addmoney@pocketly"),
    )
    private val engine = CoverageEngine(snapshot(transactions, links = listOf(pair("lite-debit", "lite-credit"))))

    @Test
    fun `without balances, money put in and not logged is all unexplained, as an estimate`() {
        val report = engine.coverage(JANUARY)
        val byInstrument = report.outflows.associateBy { it.instrumentId }
        assertEquals(inr(1_700_00), byInstrument.getValue("cash").unexplained)
        assertEquals(inr(380_00), byInstrument.getValue("lite").unexplained)
        assertEquals(inr(300_00), byInstrument.getValue("wallet").loaded)
        assertEquals(inr(1_700_00 + 380_00 + 300_00), report.unexplained)
        assertFalse(report.exact)
        assertEquals(inr(8_420_00), report.spent)
        assertEquals(77, report.percent)
    }

    @Test
    fun `known balances at both ends make it exact`() {
        val balances = listOf(
            BalanceAnchor("cash", JANUARY.start, inr(500_00)),
            BalanceAnchor("cash", JANUARY.dayAfter, inr(1_200_00)),
            BalanceAnchor("lite", JANUARY.start, inr(0)),
            BalanceAnchor("lite", JANUARY.dayAfter, inr(380_00)),
            BalanceAnchor("wallet", JANUARY.start, inr(100_00)),
            BalanceAnchor("wallet", JANUARY.dayAfter, inr(100_00)),
        )
        val report = engine.coverage(JANUARY, balances)
        val cash = report.outflows.single { it.instrumentId == "cash" }
        assertEquals(inr(700_00), cash.balanceChange)
        assertEquals(inr(1_000_00), cash.unexplained)
        assertEquals(inr(0), report.outflows.single { it.instrumentId == "lite" }.unexplained)
        assertEquals(inr(1_300_00), report.unexplained)
        assertTrue(report.exact)
        assertEquals(86, report.percent)
    }

    @Test
    fun `cash withdrawn before the ledger knows a cash instrument is still followed`() {
        val snapshot = LedgerSnapshot(
            listOf(ACCOUNT),
            listOf(txn("atm", "2026-01-05", ACCOUNT, TxnKind.ATM_WITHDRAWAL, 2_000_00)),
            emptyList(),
            homeCurrency = Currency.INR,
        )
        val outflow = CoverageEngine(snapshot).coverage(JANUARY).outflows.single()
        assertEquals(CoverageEngine.CASH, outflow.instrumentId)
        assertEquals(InstrumentType.CASH, outflow.type)
        assertEquals(inr(2_000_00), outflow.unexplained)
    }

    @Test
    fun `nothing to explain is full coverage`() {
        assertEquals(100, CoverageEngine(snapshot(emptyList())).coverage(JANUARY).percent)
    }
}
