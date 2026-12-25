package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.domain.ledger.InstrumentChoices
import com.manikant.valo.domain.ledger.key
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** #191, on synthetic rows: what a stored ledger holds that a rebuild doesn't reproduce is kept, once. */
class CarriedLedgerTest {

    private val account = instrument("acct-1", InstrumentType.BANK_ACCOUNT, "1111")
    private val card = instrument("card-2", InstrumentType.CREDIT_CARD, "2222")

    private fun instrument(id: String, type: InstrumentType, last4: String) = Instrument(
        id = id,
        type = type,
        issuer = "Example Bank",
        last4 = last4,
        label = "Example $last4",
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = false,
    )

    private fun txn(id: String, minor: Long, day: Int, instrumentId: String = account.id, refNo: String? = null) =
        Transaction(
            id = id,
            instrumentId = instrumentId,
            kind = TxnKind.PURCHASE,
            amount = Money(minor, Currency.EUR),
            direction = Direction.DEBIT,
            occurredAt = Instant.parse("2026-11-${day.toString().padStart(2, '0')}T10:00:00Z"),
            merchantId = "m-$id",
            counterparty = null,
            categoryId = "groceries",
            refNo = refNo,
            balanceAfter = null,
            confidence = 1f,
            note = null,
        )

    private fun source(txnId: String, ref: String, type: SourceType = SourceType.SMS) =
        TxnSource(txnId, type, ref, if (type == SourceType.STATEMENT) ParsedBy.STATEMENT else ParsedBy.TEMPLATE)

    private fun view(
        transactions: List<Transaction>,
        sources: List<TxnSource>,
        instruments: List<Instrument> = listOf(account),
        links: List<TxnLink> = emptyList(),
        cycles: List<CardCycle> = emptyList(),
    ) = LedgerView(instruments, transactions, sources, links, cycles, homeCurrency = Currency.EUR, zone = TimeZone.UTC)

    private fun LedgerView.stored() = StoredLedger(instruments, transactions, sources, links, cycles)

    private val none = InstrumentChoices()

    @Test
    fun `without a carried ledger the fresh build is returned as it is`() {
        val fresh = view(listOf(txn("t1", 500, 1)), listOf(source("t1", "msg-1")))
        assertSame(fresh, CarriedLedger.merge(fresh, StoredLedger.EMPTY, none))
    }

    @Test
    fun `a carried row whose message is gone is kept, one the fresh build reproduces is not doubled`() {
        val carried = view(
            listOf(txn("old-1", 1_000, 1), txn("old-2", 2_000, 2), txn("old-3", 3_000, 3)),
            listOf(
                source("old-1", "msg-gone"),
                source("old-2", "msg-here"),
                source("old-3", "line-9", SourceType.STATEMENT),
            ),
        ).stored()
        // msg-here is read again (under a fresh id); the statement line is a stored input; msg-new is new.
        val fresh = view(
            listOf(txn("f-2", 2_000, 2), txn("f-3", 3_000, 3), txn("f-4", 4_000, 4)),
            listOf(source("f-2", "msg-here"), source("f-3", "line-9", SourceType.STATEMENT), source("f-4", "msg-new")),
        )

        val merged = CarriedLedger.merge(fresh, carried, none)

        assertEquals(listOf("old-1", "f-2", "f-3", "f-4"), merged.transactions.map { it.id })
        assertEquals(10_000L, merged.transactions.sumOf { it.amount.minor })
        assertEquals("old-1", merged.transactionForSource("msg-gone")?.id)
        assertTrue(merged.sources.groupBy { it.rawRef }.values.all { it.size == 1 })
    }

    @Test
    fun `a reproduced row's sources the fresh build lacks move to the fresh transaction`() {
        // An SMS (gone now) and a notification (a stored input) described one movement.
        val carried = view(
            listOf(txn("old-1", 1_000, 1)),
            listOf(source("old-1", "sms-gone"), source("old-1", "notif-1", SourceType.NOTIFICATION)),
        ).stored()
        val fresh = view(listOf(txn("f-1", 1_000, 1)), listOf(source("f-1", "notif-1", SourceType.NOTIFICATION)))

        val merged = CarriedLedger.merge(fresh, carried, none)

        assertEquals(listOf("f-1"), merged.transactions.map { it.id })
        assertEquals("f-1", merged.transactionForSource("sms-gone")?.id)
        assertEquals(setOf("sms-gone", "notif-1"), merged.sourcesOf("f-1").map { it.rawRef }.toSet())
    }

    @Test
    fun `when the fresh build splits a carried row in two, the carried row stands for both`() {
        // The SMS that tied a notification on the card to a statement line is gone.
        val carried = view(
            listOf(txn("old-1", 1_000, 1, instrumentId = card.id)),
            listOf(
                source("old-1", "sms-gone"),
                source("old-1", "notif-1", SourceType.NOTIFICATION),
                source("old-1", "line-1", SourceType.STATEMENT),
            ),
            instruments = listOf(account, card),
        ).stored()
        val fresh = view(
            listOf(txn("f-1", 1_000, 1), txn("f-2", 1_000, 1), txn("f-3", 700, 2)),
            listOf(
                source("f-1", "notif-1", SourceType.NOTIFICATION),
                source("f-2", "line-1", SourceType.STATEMENT),
                source("f-3", "line-2", SourceType.STATEMENT),
            ),
            links = listOf(TxnLink("f-3", "f-2", LinkType.REFUND_OF)),
        ).copy(merchantNames = mapOf("f-1" to "Corner Shop"))

        val merged = CarriedLedger.merge(fresh, carried, none)

        assertEquals(listOf("old-1", "f-3"), merged.transactions.map { it.id })
        assertEquals(1_700L, merged.transactions.sumOf { it.amount.minor })
        assertEquals(setOf("sms-gone", "notif-1", "line-1"), merged.sourcesOf("old-1").map { it.rawRef }.toSet())
        assertEquals(listOf(TxnLink("f-3", "old-1", LinkType.REFUND_OF)), merged.links)
        assertEquals(card.id, merged.transaction("old-1")?.instrumentId)
        assertEquals("Corner Shop", merged.merchantNames["old-1"])
    }

    @Test
    fun `the same movement by reference number is one transaction even under other message ids`() {
        val carried = view(listOf(txn("old-1", 1_000, 1, refNo = "REF-77")), listOf(source("old-1", "sms-a"))).stored()
        val fresh = view(listOf(txn("f-1", 1_000, 1, refNo = "REF-77")), listOf(source("f-1", "sms-b")))

        val merged = CarriedLedger.merge(fresh, carried, none)

        assertEquals(listOf("f-1"), merged.transactions.map { it.id })
    }

    @Test
    fun `a row whose message was read again as moving no money goes`() {
        val carried = view(listOf(txn("old-1", 1_000, 1)), listOf(source("old-1", "msg-1"))).stored()
        val fresh = view(emptyList(), emptyList())

        val merged = CarriedLedger.merge(fresh, carried, none, notMoney = setOf("msg-1"))

        assertTrue(merged.transactions.isEmpty())
    }

    @Test
    fun `kept rows bring their instrument, links and card cycles, and the user's choices apply to them`() {
        val cycle = CardCycle(
            card.id,
            LocalDate(2026, 11, 5),
            LocalDate(2026, 11, 25),
            Money(9_000, Currency.EUR),
            null,
            Money.zero(Currency.EUR),
        )
        val carried = view(
            transactions = listOf(txn("buy", 9_000, 1, instrumentId = card.id), txn("pay", 9_000, 20)),
            sources = listOf(source("buy", "sms-buy"), source("pay", "sms-pay")),
            instruments = listOf(account, card),
            links = listOf(TxnLink("pay", cycle.key, LinkType.BILL_PAYMENT_FOR_CYCLE)),
            cycles = listOf(cycle),
        ).stored()
        val fresh = view(emptyList(), emptyList())
        val labelled = card.copy(label = "My travel card", confirmedByUser = true)

        val merged = CarriedLedger.merge(fresh, carried, InstrumentChoices(listOf(InstrumentChoice(labelled))))

        assertEquals(listOf("buy", "pay"), merged.transactions.map { it.id })
        assertEquals("My travel card", merged.instrument(card.id)?.label)
        assertEquals(listOf(cycle), merged.cycles)
        assertEquals(cycle, merged.cycle(merged.links.single().toId))

        val notMine = InstrumentChoices(listOf(InstrumentChoice(card, notMine = true)))
        val without = CarriedLedger.merge(fresh, carried, notMine)
        assertEquals(listOf("pay"), without.transactions.map { it.id })
        assertNull(without.instrument(card.id))
        assertTrue(without.cycles.isEmpty())
    }

    @Test
    fun `the fresh build wins where both have the same instrument`() {
        val carried = view(listOf(txn("old-1", 1_000, 1)), listOf(source("old-1", "gone"))).stored()
        val renamed = account.copy(label = "Read again")
        val fresh = view(listOf(txn("f-2", 500, 2)), listOf(source("f-2", "new")), instruments = listOf(renamed))

        val merged = CarriedLedger.merge(fresh, carried, none)

        assertEquals(listOf(renamed), merged.instruments)
    }
}
