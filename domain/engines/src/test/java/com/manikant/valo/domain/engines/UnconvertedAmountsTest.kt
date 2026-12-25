package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.core.model.fx.FxRateTable
import com.manikant.valo.core.model.fx.ReferenceRates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Amounts with no exchange rate (#243 QA-06, QA-29): every view leaves them out of its
 * home-currency totals, says what it left out in its own currency, and never reads as if the
 * money weren't there. All amounts are made up.
 */
class UnconvertedAmountsTest {

    private val eur = Currency.EUR
    private val usd = Currency.USD
    private val aed = Currency.of("AED")
    private val payday = Payday("acme", PaydayRule.LastDayOfMonth, inr(90_000_00), listOf(date("2025-12-31")))
    private val today = date("2026-01-10")

    // A euro home currency with a rupee money map and no rates at all: the QA-06 phone.
    private val rupees = listOf(
        txn("salary", "2026-01-01", ACCOUNT, TxnKind.INCOME, 90_000_00).copy(balanceAfter = inr(1_20_000_00)),
        txn("groceries", "2026-01-05", ACCOUNT, TxnKind.PURCHASE, 2_400_00, category = "groceries"),
        txn("dinner", "2026-01-06", CARD, TxnKind.PURCHASE, 1_800_00, category = "dining_out"),
        txn("atm", "2026-01-07", ACCOUNT, TxnKind.ATM_WITHDRAWAL, 2_000_00),
        txn("dinner-refund", "2026-01-08", CARD, TxnKind.REFUND, 300_00),
    )

    private fun euroHome(rates: FxRateSource = FxRateSource.NONE) = LedgerSnapshot(
        ALL_INSTRUMENTS,
        rupees,
        listOf(refundOf("dinner-refund", "dinner")),
        homeCurrency = eur,
        zone = IST,
        rates = rates,
    )

    @Test
    fun `with no rate, spent counts nothing and says how much it left out in rupees`() {
        val spent = SpendEngine(euroHome()).spent(JANUARY)
        assertEquals(Money.zero(eur), spent.total)
        assertEquals(0, spent.transactionCount)
        assertEquals(listOf("groceries", "dinner", "dinner-refund"), spent.unconverted)
        // ₹2,400 + ₹1,800 − ₹300 refunded.
        assertEquals(listOf(inr(3_900_00)), spent.notConverted)
    }

    @Test
    fun `with no rate, cash flow says what came in and went out in rupees`() {
        val flow = SpendEngine(euroHome()).cashFlow(JANUARY)
        assertEquals(Money.zero(eur), flow.moneyIn)
        assertEquals(listOf(inr(90_000_00)), flow.notConvertedIn)
        // The card's spends wait for its bill; the ATM withdrawal moves money between own places.
        assertEquals(listOf(inr(2_400_00)), flow.notConvertedOut)
    }

    @Test
    fun `with no rate, coverage reads zero, never 100`() {
        val coverage = CoverageEngine(euroHome()).coverage(JANUARY)
        assertEquals(0, coverage.percent)
        assertFalse(coverage.converted)
        assertEquals(listOf(inr(3_900_00)), coverage.notConverted)
        assertEquals(2, coverage.unconvertedSpends)
    }

    @Test
    fun `with no rate, safe to spend is incomplete instead of zero`() {
        val safe = SafeToSpendEngine(euroHome()).today(today, payday) as SafeToSpend.Available
        assertTrue(safe.incomplete)
        assertEquals(Money.zero(eur), safe.held)
        // ₹1,20,000 − ₹2,400 − ₹2,000.
        assertEquals(listOf(inr(1_15_600_00)), safe.notConvertedBalances)
    }

    @Test
    fun `with no rate, owed lists the card's rupees`() {
        val line = OwedEngine(euroHome()).owed(JANUARY).lines.single { it.instrumentId == CARD.id }
        assertEquals(Money.zero(eur), line.outstanding)
        assertEquals(listOf(inr(1_500_00)), line.notConverted)
    }

    @Test
    fun `with no rate, a statement balance still anchors the card, in rupees`() {
        // ₹10,000 owed at the start of January, then ₹1,800 spent and ₹300 refunded.
        val anchor = BalanceAnchor(CARD.id, date("2026-01-01"), inr(10_000_00))
        val line = OwedEngine(euroHome()).owed(JANUARY, listOf(anchor)).lines.single { it.instrumentId == CARD.id }
        assertTrue(line.anchored)
        assertEquals(Money.zero(eur), line.outstanding)
        assertEquals(listOf(inr(11_500_00)), line.notConverted)
    }

    @Test
    fun `with a rate, nothing is left out and only the cash gap lowers coverage`() {
        val rate = FxRateTable(listOf(FxRate.parse(eur, Currency.INR, date("2026-01-01"), "100")), maxAgeDays = 31)
        val ledger = euroHome(rate)
        val spent = SpendEngine(ledger).spent(JANUARY)
        // ₹3,900 at ₹100 to the euro.
        assertEquals(Money(39_00, eur), spent.total)
        assertTrue(spent.notConverted.isEmpty())
        // Only the ₹2,000 cash withdrawn and never logged is a gap now: €39 ÷ (€39 + €20).
        val coverage = CoverageEngine(ledger).coverage(JANUARY)
        assertTrue(coverage.converted)
        assertEquals(66, coverage.percent)
        val safe = SafeToSpendEngine(ledger).today(today, payday) as SafeToSpend.Available
        assertFalse(safe.incomplete)
        assertTrue(safe.converted)
    }

    @Test
    fun `with some rates, coverage weighs each unconverted spend like an average converted one`() {
        val rate = FxRateTable(listOf(FxRate.parse(usd, Currency.INR, date("2026-01-05"), "85")))
        val ledger = snapshot(
            listOf(
                txn("a", "2026-01-02", ACCOUNT, TxnKind.PURCHASE, 1_000_00),
                txn("b", "2026-01-03", ACCOUNT, TxnKind.PURCHASE, 1_000_00),
                // $10 at 85 is ₹850.
                dollars(txn("c", "2026-01-06", CARD, TxnKind.PURCHASE, 0), 10_00),
                // Fifteen days after the only dollar rate: too old to use.
                dollars(txn("d", "2026-01-20", CARD, TxnKind.PURCHASE, 0), 40_00),
            ),
        ).copy(rates = rate)
        val spent = SpendEngine(ledger).spent(JANUARY)
        assertEquals(inr(2_850_00), spent.total)
        assertEquals(listOf(Money(40_00, usd)), spent.notConverted)
        // ₹2,850 over 3 spends: the dollar one stands in at ₹950. 2,850 ÷ 3,800 = 75%.
        assertEquals(75, CoverageEngine(ledger).coverage(JANUARY).percent)
    }

    @Test
    fun `a currency the reference file lacks stays unconverted beside one it has`() {
        // An ECB-style file: dollars and rupees, no dirhams (the ECB doesn't publish them).
        val ecb = """
            <Cube time="2026-01-05"><Cube currency="USD" rate="1.25"/><Cube currency="INR" rate="105"/></Cube>
        """.trimIndent()
        val ledger = snapshot(
            listOf(
                dollars(txn("usd", "2026-01-06", CARD, TxnKind.PURCHASE, 0), 10_00),
                txn("aed", "2026-01-07", CARD, TxnKind.PURCHASE, 0).copy(amount = Money(50_00, aed)),
            ),
        ).copy(rates = ReferenceRates(ReferenceRates.parseEcb(ecb)))
        val spent = SpendEngine(ledger).spent(JANUARY)
        // $10 × 105 ÷ 1.25 = ₹840.
        assertEquals(inr(840_00), spent.total)
        assertEquals(listOf("aed"), spent.unconverted)
        assertEquals(listOf(Money(50_00, aed)), spent.notConverted)
    }

    @Test
    fun `a foreign balance with no rate beside a counted one leaves safe to spend complete but lower`() {
        val dollarAccount = instrument("usd-acct", InstrumentType.BANK_ACCOUNT)
        val ledger = LedgerSnapshot(
            ALL_INSTRUMENTS + dollarAccount,
            listOf(
                txn("salary", "2026-01-01", ACCOUNT, TxnKind.INCOME, 50_000_00).copy(balanceAfter = inr(60_000_00)),
                dollars(txn("usd-in", "2026-01-02", dollarAccount, TxnKind.INCOME, 0), 500_00)
                    .copy(balanceAfter = Money(700_00, usd)),
            ),
            emptyList(),
            homeCurrency = Currency.INR,
            zone = IST,
        )
        val safe = SafeToSpendEngine(ledger).today(today, payday) as SafeToSpend.Available
        assertFalse(safe.incomplete)
        assertEquals(inr(60_000_00), safe.held)
        assertEquals(listOf(Money(700_00, usd)), safe.notConvertedBalances)
    }

    @Test
    fun `a due with no rate makes safe to spend incomplete`() {
        val bill = CardCycle(
            CARD.id,
            date("2026-01-03"),
            date("2026-01-25"),
            Money(100_00, usd),
            Money(10_00, usd),
            Money.zero(usd),
        )
        val ledger = LedgerSnapshot(
            ALL_INSTRUMENTS,
            listOf(txn("salary", "2026-01-01", ACCOUNT, TxnKind.INCOME, 50_000_00).copy(balanceAfter = inr(60_000_00))),
            emptyList(),
            listOf(bill),
            homeCurrency = Currency.INR,
            zone = IST,
        )
        val safe = SafeToSpendEngine(ledger).today(today, payday) as SafeToSpend.Available
        assertTrue(safe.incomplete)
        assertEquals(listOf(Money(100_00, usd)), safe.notConvertedDues)
    }

    @Test
    fun `amounts left out are added up per currency and never across currencies`() {
        val added = perCurrency(listOf(Money(5_00, usd), inr(100_00), Money(-5_00, usd), Money(1_00, aed), inr(1_00)))
        assertEquals(listOf(Money(1_00, aed), inr(101_00)), added)
    }

    private fun dollars(txn: Transaction, cents: Long) = txn.copy(amount = Money(cents, usd))
}
