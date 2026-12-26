package com.manikant.valo.core.data.pipeline

import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.csv.CsvStatementParser
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/**
 * QA-09: a statement's lines are in its account's currency, else the home currency, never a fixed
 * one. Fictional banks (Kestrel, Zenora) and made-up amounts.
 */
class StatementCurrencyTest {

    private val pounds = instrument("i-kestrel-gb", InstrumentType.BANK_ACCOUNT, "4417")
    private val card = instrument("i-zenora-card", InstrumentType.CREDIT_CARD, "9021")
    private val empty = instrument("i-zenora-new", InstrumentType.BANK_ACCOUNT, "3300")

    private val ledger = LedgerView(
        instruments = listOf(pounds, card, empty),
        transactions = listOf(
            txn("t1", pounds, Money(12_50, Currency.GBP), balance = Money(1_200_00, Currency.GBP)),
            // A card in rupees, mostly spent abroad in dollars: its printed limit is in rupees.
            txn("t2", card, Money(450_00, Currency.INR), balance = Money(48_000_00, Currency.INR)),
            txn("t3", card, Money(42_10, Currency.USD)),
            txn("t4", card, Money(19_99, Currency.USD)),
        ),
        sources = emptyList(),
        links = emptyList(),
        cycles = emptyList(),
        homeCurrency = Currency.EUR,
        zone = TimeZone.UTC,
    )

    @Test
    fun `an account the user picked reads in its own currency`() {
        val target = StatementTarget.Existing(pounds.id, InstrumentType.BANK_ACCOUNT)
        assertEquals(Currency.GBP, statementCurrency(target, target.last4OrNull(), ledger, home = Currency.EUR))
    }

    @Test
    fun `a card's own currency is its limit's, not the currency it was spent in`() {
        val target = StatementTarget.Existing(card.id, InstrumentType.CREDIT_CARD)
        assertEquals(Currency.INR, statementCurrency(target, target.last4OrNull(), ledger, home = Currency.EUR))
    }

    @Test
    fun `an account named by its last 4 digits reads in its own currency`() {
        val target = StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, "4417")
        assertEquals(Currency.GBP, statementCurrency(target, target.last4OrNull(), ledger, home = Currency.EUR))
    }

    @Test
    fun `a new or added account, an unknown number or one without amounts reads in the home currency`() {
        assertEquals(
            Currency.EUR,
            statementCurrency(StatementTarget.New(InstrumentType.BNPL, "Zenora"), null, ledger, Currency.EUR),
        )
        assertEquals(
            Currency.USD,
            statementCurrency(
                StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, "0000"),
                "0000",
                ledger,
                Currency.USD,
            ),
        )
        assertEquals(
            Currency.USD,
            statementCurrency(StatementTarget.ByNumber(InstrumentType.BANK_ACCOUNT, null), null, ledger, Currency.USD),
        )
        assertEquals(
            Currency.GBP,
            statementCurrency(
                StatementTarget.Existing(empty.id, InstrumentType.BANK_ACCOUNT),
                "3300",
                ledger,
                Currency.GBP,
            ),
        )
        assertEquals(
            Currency.EUR,
            statementCurrency(
                StatementTarget.Added(InstrumentType.BANK_ACCOUNT, "Zenora Savings", "7781"),
                "7781",
                ledger,
                Currency.EUR,
            ),
        )
    }

    @Test
    fun `a UK statement's lines come out in pounds, not rupees`() {
        val csv = """
            Date,Description,Debit,Credit,Balance
            03/12/26,Corner Cafe,12.50,,"1,187.50"
            05/12/26,Salary Kestrel Labs,,"2,000.00","3,187.50"
        """.trimIndent()
        val currency = statementCurrency(
            StatementTarget.Existing(pounds.id, InstrumentType.BANK_ACCOUNT),
            "4417",
            ledger,
            home = Currency.EUR,
        )
        val result = CsvStatementParser.parse(
            csv,
            options = StatementImportOptions(currency = currency, openingBalance = Money(1_200_00, currency)),
        )
        val lines = (result as StatementImportResult.Imported).statement.lines
        assertEquals(listOf(Money(12_50, Currency.GBP), Money(2_000_00, Currency.GBP)), lines.map { it.amount })
    }

    private fun StatementTarget.last4OrNull(): String? = when (this) {
        is StatementTarget.ByNumber -> last4
        is StatementTarget.Existing -> ledger.instrument(instrumentId)?.last4
        else -> null
    }

    private fun instrument(id: String, type: InstrumentType, last4: String) =
        Instrument(id, type, "Kestrel", last4, "Kestrel ••$last4", null, null, null, confirmedByUser = false)

    private fun txn(id: String, on: Instrument, amount: Money, balance: Money? = null) = Transaction(
        id = id,
        instrumentId = on.id,
        kind = TxnKind.PURCHASE,
        amount = amount,
        direction = Direction.DEBIT,
        occurredAt = Instant.parse("2026-12-0${id.last()}T10:00:00Z"),
        merchantId = null,
        counterparty = "Corner Cafe",
        categoryId = null,
        refNo = null,
        balanceAfter = balance,
        confidence = 1f,
        note = null,
    )
}
