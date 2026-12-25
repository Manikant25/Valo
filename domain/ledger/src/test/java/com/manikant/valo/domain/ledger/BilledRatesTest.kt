package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.domain.ledger.golden.FixtureLedger
import com.manikant.valo.domain.ledger.golden.INDIA
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilledRatesTest {

    @Test
    fun `a spend abroad between two alerts gives the rate the card billed at`() {
        val rates = learn(
            spend("a1", "2026-03-02 10:00:00", inr(250_000), limit = 40_000_000),
            spend("a2", "2026-03-03 11:00:00", usd(1_250), limit = 39_895_000),
        )
        val rate = rates.single()
        assertEquals(FxRate.of(Currency.USD, Currency.INR, LocalDate(2026, 3, 3), 105_000, 1_250), rate)
        assertEquals(inr(105_000), rate.convert(usd(1_250)))
    }

    @Test
    fun `an amount without a balance carries the balance on, like a markup fee`() {
        val rates = learn(
            spend("a1", "2026-03-02 10:00:00", inr(250_000), limit = 40_000_000),
            spend("fee", "2026-03-02 12:00:00", inr(4_400), limit = null),
            spend("a2", "2026-03-03 11:00:00", usd(1_250), limit = 39_890_600),
        )
        assertEquals(inr(105_000), rates.single().convert(usd(1_250)))
    }

    @Test
    fun `no rate without a balance before the spend, or when the balance moved the wrong way`() {
        assertTrue(learn(spend("a1", "2026-03-03 11:00:00", usd(1_250), limit = 39_895_000)).isEmpty())
        assertTrue(
            learn(
                spend("a1", "2026-03-02 10:00:00", inr(250_000), limit = 40_000_000),
                spend("a2", "2026-03-03 11:00:00", usd(1_250), limit = 40_105_000),
            ).isEmpty(),
        )
    }

    @Test
    fun `a balance that counts what is owed goes up with a spend`() {
        val rates = learn(
            spend("a1", "2026-03-01 10:00:00", inr(100_000), limit = 1_100_000),
            spend("a2", "2026-03-02 10:00:00", inr(250_000), limit = 1_350_000),
            spend("a3", "2026-03-03 11:00:00", usd(1_250), limit = 1_455_000),
        )
        assertEquals(inr(105_000), rates.single().convert(usd(1_250)))
    }

    @Test
    fun `a day with two spends keeps the larger one's rate`() {
        val rates = learn(
            spend("a1", "2026-03-02 10:00:00", inr(250_000), limit = 40_000_000),
            spend("a2", "2026-03-03 11:00:00", usd(500), limit = 39_957_900),
            spend("a3", "2026-03-03 15:00:00", usd(2_000), limit = 39_789_400),
        )
        assertEquals(inr(168_500), rates.single().convert(usd(2_000)))
    }

    @Test
    fun `a rate far from the rest is taken for a transaction no message reported`() {
        val rates = learn(
            spend("a1", "2026-03-01 10:00:00", inr(250_000), limit = 40_000_000),
            spend("a2", "2026-03-02 11:00:00", usd(1_000), limit = 39_916_000),
            spend("a3", "2026-03-03 11:00:00", usd(1_000), limit = 39_832_100),
            spend("a4", "2026-03-04 11:00:00", usd(1_000), limit = 39_498_000),
            spend("a5", "2026-03-05 11:00:00", usd(1_000), limit = 39_414_000),
        )
        assertEquals(
            listOf(2, 3, 5).map { LocalDate(2026, 3, it) },
            rates.map { it.date },
        )
    }

    @Test
    fun `the traveller's card alerts give the rupee bill of every spend abroad they follow`() {
        val root = PersonaFixture.fixturesDir("v1")
        val fixture = PersonaFixture.load("traveller", root)
        val reconciled = FixtureLedger.reconcile(fixture)
        val bills = fixture.transactions.associateBy { it.id }
        val rates = reconciled.ledger.billedRates.associateBy { it.from to it.date }
        val foreign = reconciled.ledger.transactions.filter { it.amount.currency != Currency.INR }
        var exact = 0
        foreign.forEach { txn ->
            val day = txn.occurredAt.toLocalDateTime(IST).date
            val rate = rates[txn.amount.currency to day] ?: return@forEach
            val bill = bills.getValue(reconciled.truthOf.getValue(txn.id).single()).amount
            val billed = rate.convert(txn.amount)
            // A day's other spends convert at its largest spend's rate: off by rounding at most.
            assertTrue("${txn.id}: $billed vs $bill", (billed - bill).minor in -2L..2L)
            if (billed == bill) exact++
        }
        assertTrue("$exact of ${foreign.size} exact", exact >= foreign.size * 9 / 10)
        assertTrue(
            "${rates.size} days",
            rates.size >= foreign.map { it.occurredAt.toLocalDateTime(IST).date }.distinct().size * 3 / 4,
        )
    }

    @Test
    fun `a card statement's line that prints the spend's own amount is the same spend, and gives its rate exactly`() {
        val alert = spend("a1", "2026-03-03 11:00:00", usd(1_250), limit = null)
        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(
            listOf(alert),
            listOf(
                cardStatement(
                    StatementLine(
                        "s1",
                        LocalDate(2026, 3, 4),
                        "HARBOR CAFE LISBON USD 12.50",
                        inr(105_000),
                        Direction.DEBIT,
                        null,
                        null,
                    ),
                    StatementLine(
                        "s2",
                        LocalDate(2026, 3, 4),
                        "CORNER BOOKS USD 9.00",
                        inr(76_000),
                        Direction.DEBIT,
                        null,
                        null,
                    ),
                ),
            ),
        )

        val spend = ledger.transactions.single { it.amount == usd(1_250) }
        assertEquals(
            setOf("a1", "s1"),
            ledger.sources.filter {
                it.transactionId == spend.id
            }.map { it.rawRef }.toSet(),
        )
        assertEquals(2, ledger.transactions.size)
        assertEquals(inr(105_000), ledger.billedRates.single().convert(usd(1_250)))
    }

    @Test
    fun `a statement line in the card's currency that prints no foreign amount stays a line of its own`() {
        val ledger = Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(
            listOf(spend("a1", "2026-03-03 11:00:00", usd(1_250), limit = null)),
            listOf(
                cardStatement(
                    StatementLine(
                        "s1",
                        LocalDate(2026, 3, 4),
                        "HARBOR CAFE LISBON",
                        inr(105_000),
                        Direction.DEBIT,
                        null,
                        null,
                    ),
                ),
            ),
        )
        assertEquals(2, ledger.transactions.size)
        assertTrue(ledger.billedRates.isEmpty())
    }

    /** The Kestrel card's March statement, owed balances negative. */
    private fun cardStatement(vararg lines: StatementLine): Statement {
        val owed = lines.sumOf { it.amount.minor }
        return Statement(
            id = "kst-mar",
            instrumentLast4 = "4417",
            periodStart = LocalDate(2026, 3, 1),
            periodEnd = LocalDate(2026, 3, 31),
            openingBalance = inr(0),
            closingBalance = inr(-owed),
            lines = lines.toList(),
            instrumentId = "i-4417",
        )
    }

    private fun learn(vararg messages: CapturedTransaction): List<FxRate> =
        Reconciler(InstrumentRegistry(regions = INDIA)).reconcile(messages.toList()).billedRates

    private fun usd(cents: Long) = Money(cents, Currency.USD)

    /** A Kestrel card alert; [limit] is the available limit it printed, in paise. */
    private fun spend(id: String, at: String, amount: Money, limit: Long?) = CapturedTransaction(
        RawMessage(
            id = id,
            sourceType = SourceType.SMS,
            sender = "AX-KSTRBK-T",
            body = "Kestrel card $id",
            receivedAt = ist(at),
        ),
        ExtractedTransaction(
            rawMessageId = id,
            kind = TxnKind.PURCHASE,
            amount = amount,
            direction = Direction.DEBIT,
            accountLast4 = "4417",
            merchant = "SHOP $id",
            refNo = null,
            balance = limit?.let(::inr),
            date = null,
            parsedBy = ParsedBy.TEMPLATE,
            confidence = 1f,
        ),
    )
}
