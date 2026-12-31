package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateTable
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #243 QA-31, decision D5: when the user changes the home currency in Settings, the same stored
 * payments are totalled in the new currency with the stored rates, each payment keeps its own
 * amount, and one with no rate is shown in its own currency (W2, #245), never as zero or hidden.
 * Amounts and rates are made up.
 */
class HomeCurrencyChangeTest {

    private val eur = Currency.EUR
    private val usd = Currency.USD

    private val payments = listOf(
        txn("groceries", "2026-01-05", ACCOUNT, TxnKind.PURCHASE, 1_800_00, category = "groceries"),
        txn(
            "dinner",
            "2026-01-05",
            CARD,
            TxnKind.PURCHASE,
            1,
            category = "dining_out",
        ).copy(amount = Money(20_00, eur)),
        txn(
            "app",
            "2026-01-06",
            CARD,
            TxnKind.PURCHASE,
            1,
            category = "subscriptions",
        ).copy(amount = Money(10_00, usd)),
    )

    /** One stored rate: a euro was 90 rupees that day. None for dollars. */
    private val rates = FxRateTable(listOf(FxRate.of(eur, Currency.INR, date("2026-01-05"), 90)))

    private fun ledger(home: Currency) = LedgerSnapshot(
        ALL_INSTRUMENTS,
        payments,
        emptyList(),
        homeCurrency = home,
        zone = IST,
        rates = rates,
    )

    @Test
    fun `rupees as home currency convert the euro dinner`() {
        val spent = SpendEngine(ledger(Currency.INR)).spent(JANUARY)
        // ₹1,800 + €20 × 90.
        assertEquals(inr(3_600_00), spent.total)
        assertEquals(listOf(Money(10_00, usd)), spent.notConverted)
    }

    @Test
    fun `switching to euros converts the past rupee payments with the same stored rate`() {
        val before = ledger(Currency.INR)
        val after = ledger(eur)

        val spent = SpendEngine(after).spent(JANUARY)

        // €20 + ₹1,800 ÷ 90, the stored rate read the other way round.
        assertEquals(Money(40_00, eur), spent.total)
        assertEquals(Money(20_00, eur), spent.byCategory["groceries"])
        // The originals are kept: every payment still has its own amount and currency.
        assertEquals(before.transactions, after.transactions)
        assertEquals(inr(1_800_00), after.transactions.first { it.id == "groceries" }.amount)
    }

    @Test
    fun `a payment with no rate stays in its own currency, never zero or hidden`() {
        val spent = SpendEngine(ledger(eur)).spent(JANUARY)
        assertEquals(listOf("app"), spent.unconverted)
        assertEquals(listOf(Money(10_00, usd)), spent.notConverted)
        // Two of the three payments are counted; the dollar one is listed instead.
        assertEquals(2, spent.transactionCount)
    }
}
