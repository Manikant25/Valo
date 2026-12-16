package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.core.model.fx.FxRateTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One ledger in rupees, dollars, euros and pounds, home currency INR. Rates: $1 = ₹83.50 and
 * €1 = ₹90.00, published on 1 and 8 January; no pound rate at all. Every expected number is
 * worked out by hand in the comments.
 */
class MultiCurrencyEnginesTest {

    private val usd = Currency.USD
    private val eur = Currency.EUR
    private val gbp = Currency.GBP

    private val eurAccount = instrument("eur-acct", InstrumentType.BANK_ACCOUNT)
    private val usdCard = instrument("usd-card", InstrumentType.CREDIT_CARD)
    private val gbpWallet = instrument("gbp-wallet", InstrumentType.WALLET)
    private val instruments = listOf(ACCOUNT, DEBIT_CARD, eurAccount, usdCard, gbpWallet)

    private val rates = FxRateTable(
        listOf("2026-01-01", "2026-01-08").flatMap { day ->
            listOf(
                FxRate.parse(usd, Currency.INR, date(day), "83.50"),
                FxRate.parse(eur, Currency.INR, date(day), "90"),
            )
        },
    )

    private val transactions = listOf(
        // ₹50,000 in the rupee account after the salary.
        txn("salary", "2026-01-01", ACCOUNT, TxnKind.INCOME, 1_18_500_00).copy(balanceAfter = inr(50_000_00)),
        // €1,000 in the euro account.
        moved("eur-pay", "2026-01-02", eurAccount, TxnKind.INCOME, Money(1_000_00, eur))
            .copy(balanceAfter = Money(1_000_00, eur)),
        txn("groceries", "2026-01-05", ACCOUNT, TxnKind.PURCHASE, 1_000_00, category = "food"),
        // $12.34 × 83.50 = ₹1,030.39 exactly.
        moved("hotel", "2026-01-06", usdCard, TxnKind.PURCHASE, Money(12_34, usd), category = "travel"),
        // A dollar spend on the rupee account's debit card: $10 = ₹835, taken from the rupee balance.
        moved("app", "2026-01-06", DEBIT_CARD, TxnKind.PURCHASE, Money(10_00, usd), category = "shopping"),
        // €10.01 × 90 = ₹900.90, then €2 back = −₹180.
        moved("cafe", "2026-01-07", eurAccount, TxnKind.PURCHASE, Money(10_01, eur), category = "food"),
        moved("cafe-refund", "2026-01-08", eurAccount, TxnKind.REFUND, Money(2_00, eur)),
        // No pound rate at all.
        moved("tube", "2026-01-09", gbpWallet, TxnKind.PURCHASE, Money(5_00, gbp), category = "travel")
            .copy(balanceAfter = Money(15_00, gbp)),
        // The latest dollar rate is 12 days old by now: too old to use.
        moved("late", "2026-01-20", usdCard, TxnKind.PURCHASE, Money(20_00, usd), category = "travel"),
    )

    private val cardBill = CardCycle(
        "usd-card",
        date("2026-01-03"),
        date("2026-01-25"),
        Money(100_00, usd),
        Money(10_00, usd),
        Money.zero(usd),
    )

    private fun ledger(rates: FxRateSource = this.rates, home: Currency = Currency.INR) = LedgerSnapshot(
        instruments,
        transactions,
        listOf(refundOf("cafe-refund", "cafe")),
        listOf(cardBill),
        homeCurrency = home,
        zone = IST,
        rates = rates,
    )

    @Test
    fun `spent converts each amount at its own day's rate and lists what it couldn't`() {
        val spent = SpendEngine(ledger()).spent(JANUARY)
        // ₹1,000 + ₹1,030.39 + ₹835 + ₹900.90 − ₹180 = ₹3,586.29
        assertEquals(inr(3_586_29), spent.total)
        assertEquals(
            mapOf("food" to inr(1_720_90), "travel" to inr(1_030_39), "shopping" to inr(835_00)),
            spent.byCategory,
        )
        assertEquals(5, spent.transactionCount)
        assertEquals(listOf("tube", "late"), spent.unconverted)
    }

    @Test
    fun `cash flow follows money held in every currency`() {
        val flow = SpendEngine(ledger()).cashFlow(JANUARY)
        // ₹1,18,500 + €1,000 × 90
        assertEquals(inr(2_08_500_00), flow.moneyIn)
        // ₹1,000 + ₹835 + ₹900.90 − ₹180; the card's spends wait for its bill.
        assertEquals(inr(2_555_90), flow.moneyOut)
        assertEquals(listOf("tube"), flow.unconverted)
    }

    @Test
    fun `safe to spend adds balances and dues in the home currency`() {
        val today = date("2026-01-10")
        val payday = Payday("acme", PaydayRule.LastDayOfMonth, inr(1_18_500_00), listOf(date("2025-12-31")))
        val result = SafeToSpendEngine(ledger()).today(today, payday) as SafeToSpend.Available

        val balances = result.balances.associateBy { it.instrumentId }
        // ₹50,000 − ₹1,000 − ₹835: the dollar spend converted into the rupee balance on its day.
        assertEquals(inr(48_165_00), balances.getValue("acct").balance)
        // €1,000 − €10.01 + €2 = €991.99, worth ₹89,279.10 at today's (8 January) rate.
        assertEquals(Money(991_99, eur), balances.getValue("eur-acct").balance)
        assertEquals(inr(89_279_10), balances.getValue("eur-acct").homeBalance)
        assertEquals(inr(1_37_444_10), result.held)
        // The $100 bill is ₹8,350.
        assertEquals(Money(100_00, usd), result.cardBills.single().amount)
        assertEquals(inr(8_350_00), result.cardBillsTotal)
        // ₹1,29,094.10 over 21 days is ₹6,147.338…, rounded down to whole rupees.
        assertEquals(inr(1_29_094_10), result.available)
        assertEquals(21, result.daysLeft)
        assertEquals(inr(6_147_00), result.perDay)
        // The £15 wallet has no rate: left out, and said so.
        assertEquals(listOf("gbp-wallet"), result.unconvertedBalances.map { it.instrumentId })
        assertFalse(result.converted)
    }

    @Test
    fun `a due with no rate is left out of the total and listed`() {
        val view = DuesEngine(
            ledger(rates = FxRateSource.NONE),
        ).upcoming(DateRange(date("2026-01-10"), date("2026-01-31")))
        assertEquals(inr(0), view.total)
        assertEquals(listOf("usd-card"), view.unconverted.map { it.instrumentId })
    }

    @Test
    fun `owed converts card spends and lists the one without a rate`() {
        val owed = OwedEngine(ledger()).owed(JANUARY)
        val line = owed.lines.single()
        assertEquals(inr(1_030_39), line.charged)
        assertEquals(inr(1_030_39), line.outstanding)
        assertEquals(listOf("late"), line.unconverted)
        assertEquals(inr(1_030_39), owed.total)
    }

    @Test
    fun `without rates foreign amounts are left out, never counted one to one`() {
        val spent = SpendEngine(ledger(rates = FxRateSource.NONE)).spent(JANUARY)
        assertEquals(inr(1_000_00), spent.total)
        assertEquals(listOf("hotel", "app", "cafe", "cafe-refund", "tube", "late"), spent.unconverted)

        // With dollars as the home currency and no rates, only the dollar spends count.
        val inDollars = SpendEngine(ledger(rates = FxRateSource.NONE, home = usd)).spent(JANUARY)
        assertEquals(Money(42_34, usd), inDollars.total)
        assertEquals(listOf("groceries", "cafe", "cafe-refund", "tube"), inDollars.unconverted)
    }

    @Test
    fun `a rupee ledger gives the same views with or without rates`() {
        val rupeesOnly = transactions.filter { it.amount.currency == Currency.INR }
        val plain = LedgerSnapshot(instruments, rupeesOnly, emptyList(), homeCurrency = Currency.INR, zone = IST)
        val withRates = plain.copy(rates = rates)
        assertEquals(SpendEngine(plain).spent(JANUARY), SpendEngine(withRates).spent(JANUARY))
        assertEquals(SpendEngine(plain).cashFlow(JANUARY), SpendEngine(withRates).cashFlow(JANUARY))
        assertTrue(SpendEngine(plain).spent(JANUARY).unconverted.isEmpty())
    }

    private fun moved(
        id: String,
        on: String,
        instrument: Instrument,
        kind: TxnKind,
        amount: Money,
        category: String? = null,
    ): Transaction = txn(id, on, instrument, kind, 0, category = category).copy(amount = amount)
}
