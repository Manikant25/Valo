package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.ImportedStatement
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.domain.ledger.key
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** A-02's content (#259): sources, links, reference and rate. Fictional bank and payees. */
class TransactionDetailTest {

    private val zone = TimeZone.UTC
    private val card =
        Instrument("card", InstrumentType.CREDIT_CARD, "Kestrel", "4821", "Kestrel ••4821", null, 18, 8, true)
    private val account =
        Instrument("acct", InstrumentType.BANK_ACCOUNT, "Kestrel", "1234", "Kestrel Savings", null, null, null, true)

    private fun txn(
        id: String,
        kind: TxnKind,
        minor: Long,
        day: Int,
        instrument: String = "card",
        currency: Currency = Currency.INR,
    ) = Transaction(
        id = id,
        instrumentId = instrument,
        kind = kind,
        amount = Money(minor, currency),
        direction = if (kind == TxnKind.REFUND) Direction.CREDIT else Direction.DEBIT,
        occurredAt = Instant.parse("2026-12-${day.toString().padStart(2, '0')}T10:00:00Z"),
        merchantId = "k-basket",
        counterparty = null,
        categoryId = "groceries",
        refNo = if (id == "buy") "412233445566" else null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private val cycle =
        CardCycle(
            "card",
            LocalDate(2026, 11, 18),
            LocalDate(2026, 12, 8),
            Money(1_500_000, Currency.INR),
            null,
            Money(0, Currency.INR),
        )

    private val ledger = LedgerView(
        instruments = listOf(card, account),
        transactions = listOf(
            txn("buy", TxnKind.PURCHASE, 64_000, 5),
            txn("back", TxnKind.REFUND, 4_000, 9),
            txn("bill", TxnKind.CARD_BILL_PAYMENT, 1_500_000, 8, instrument = "acct"),
            txn("abroad", TxnKind.PURCHASE, 1_200, 12, currency = Currency.EUR),
        ),
        sources = listOf(
            TxnSource("buy", SourceType.SMS, "m1", ParsedBy.TEMPLATE),
            TxnSource("buy", SourceType.STATEMENT, "line-1", ParsedBy.STATEMENT),
            TxnSource("back", SourceType.NOTIFICATION, "m2", ParsedBy.TEMPLATE),
        ),
        links = listOf(
            TxnLink("back", "buy", LinkType.REFUND_OF),
            TxnLink("bill", cycle.key, LinkType.BILL_PAYMENT_FOR_CYCLE),
        ),
        cycles = listOf(cycle),
        merchantNames = mapOf("buy" to "Green Basket", "back" to "Green Basket"),
        homeCurrency = Currency.INR,
        zone = zone,
        billedRates = listOf(FxRate.parse(Currency.EUR, Currency.INR, LocalDate(2026, 12, 12), "90")),
    )

    private val statement = ImportedStatement(
        id = "s1",
        name = "Kestrel card, December",
        instrumentId = "card",
        instrumentType = InstrumentType.CREDIT_CARD,
        periodStart = LocalDate(2026, 12, 1),
        periodEnd = LocalDate(2026, 12, 31),
        openingBalance = Money(0, Currency.INR),
        closingBalance = Money(0, Currency.INR),
        lines = 1,
        matched = 1,
        added = 0,
        rejected = false,
    )

    private val state = PipelineState(ledger = ledger, statements = listOf(statement))

    @Test
    fun `a purchase shows its reference, each source and the refund that links to it`() {
        val detail = state.detailOf("buy")!!
        assertEquals("412233445566", detail.refNo)
        assertEquals(
            listOf(
                SeenIn(SourceType.SMS),
                SeenIn(
                    SourceType.STATEMENT,
                    statementFrom = LocalDate(2026, 12, 1),
                    statementTo = LocalDate(2026, 12, 31),
                ),
            ),
            detail.seenIn,
        )
        val link = detail.links.single()
        assertEquals(LinkType.REFUND_OF, link.type)
        assertTrue("the purchase is the link's target", !link.outgoing)
        assertEquals("back", link.otherId)
        assertNull(detail.fx)
    }

    @Test
    fun `a refund links to its purchase, and a bill payment to the card bill it pays`() {
        val refund = state.detailOf("back")!!.links.single()
        assertTrue(refund.outgoing)
        assertEquals("buy", refund.otherId)
        assertEquals("Green Basket", refund.title)

        val bill = state.detailOf("bill")!!.links.single()
        assertEquals(LinkType.BILL_PAYMENT_FOR_CYCLE, bill.type)
        assertNull("a card bill isn't a transaction to open", bill.otherId)
        assertEquals("Kestrel ••4821", bill.title)
        assertEquals(LocalDate(2026, 12, 8), bill.date)
    }

    @Test
    fun `an amount abroad shows its home value and the card's billed rate`() {
        val fx = state.detailOf("abroad")!!.fx!!
        assertEquals(Money(1_200, Currency.EUR), fx.charged)
        assertEquals(Money(108_000, Currency.INR), fx.home)
        assertEquals(RateSource.BILL, fx.source)
    }

    @Test
    fun `an excluded transaction still opens, marked, and a corrected one says so`() {
        val excluded = state.copy(
            ledger = ledger.copy(transactions = ledger.transactions.filterNot { it.id == "buy" }),
            excludedTransactions = listOf(txn("buy", TxnKind.PURCHASE, 64_000, 5)),
            transactionEdits = listOf(
                TransactionEdit("buy", hidden = TransactionEdit.Hidden.EXCLUDED, correction = true),
            ),
        )
        val row = excluded.detailOf("buy")!!.row
        assertTrue(row.excluded)
        assertTrue(row.corrected)
        assertNull(state.detailOf("gone"))
    }

    @Test
    fun `a rate the user set is named as theirs, and an amount with no rate has none`() {
        val day = LocalDate(2026, 12, 12)
        val manual = state.copy(
            ledger = ledger.copy(
                billedRates = emptyList(),
                manualRates = listOf(FxRate.parse(Currency.EUR, Currency.INR, day, "91")),
            ),
        )
        val fx = manual.detailOf("abroad")!!.fx!!
        assertEquals(RateSource.MANUAL, fx.source)
        assertEquals(Money(109_200, Currency.INR), fx.home)
        assertEquals(day, fx.day)

        val none = state.copy(ledger = ledger.copy(billedRates = emptyList())).detailOf("abroad")!!.fx!!
        assertNull(none.rate)
        assertNull(none.home)
        assertNull(none.source)
    }
}
