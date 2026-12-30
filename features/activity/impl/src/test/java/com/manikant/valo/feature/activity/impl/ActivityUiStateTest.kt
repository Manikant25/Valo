package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.ui.money.MoneyChannel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** QA-18 (#259): Activity lists every transaction in the ledger, grouped by day. Synthetic data only. */
class ActivityUiStateTest {

    private val zone = TimeZone.of("Asia/Kolkata")

    private val card = Instrument(
        id = "card",
        type = InstrumentType.CREDIT_CARD,
        issuer = "Kestrel",
        last4 = "4821",
        label = "Kestrel ••4821",
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = false,
    )

    private fun txn(
        id: String,
        at: String,
        kind: TxnKind = TxnKind.PURCHASE,
        direction: Direction = Direction.DEBIT,
        amount: Money = Money.ofMajor(100, Currency.INR),
        instrumentId: String = "card",
        counterparty: String? = null,
    ) = Transaction(
        id = id,
        instrumentId = instrumentId,
        kind = kind,
        amount = amount,
        direction = direction,
        occurredAt = Instant.parse(at),
        merchantId = null,
        counterparty = counterparty,
        categoryId = "groceries",
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private fun ledger(vararg transactions: Transaction, names: Map<String, String> = emptyMap()) = LedgerView(
        instruments = listOf(card),
        transactions = transactions.toList(),
        sources = emptyList(),
        links = emptyList(),
        cycles = emptyList(),
        merchantNames = names,
        homeCurrency = Currency.INR,
        zone = zone,
    )

    @Test
    fun `every transaction is listed, newest day first and newest first within a day`() {
        val days = ledger(
            txn("a", "2026-12-20T05:00:00Z"),
            txn("b", "2026-12-22T05:00:00Z"),
            txn("c", "2026-12-22T09:00:00Z"),
        ).activityDays()

        assertEquals(listOf(LocalDate(2026, 12, 22), LocalDate(2026, 12, 20)), days.map { it.date })
        assertEquals(listOf("c", "b"), days[0].rows.map { it.id })
        assertEquals(3, days.sumOf { it.rows.size })
    }

    @Test
    fun `days are read in the ledger's zone`() {
        // 20:00 UTC on the 21st is 01:30 on the 22nd in Kolkata.
        val days = ledger(txn("a", "2026-12-21T20:00:00Z")).activityDays()
        assertEquals(LocalDate(2026, 12, 22), days.single().date)
    }

    @Test
    fun `rows carry the resolved name, else the counterparty, and the instrument's channel`() {
        val rows = ledger(
            txn("a", "2026-12-20T05:00:00Z"),
            txn("b", "2026-12-20T06:00:00Z", counterparty = "sam@kestrel"),
            txn("c", "2026-12-20T07:00:00Z", instrumentId = "gone"),
            names = mapOf("a" to "Green Basket"),
        ).activityDays().single().rows.associateBy { it.id }

        assertEquals("Green Basket", rows.getValue("a").title)
        assertEquals("sam@kestrel", rows.getValue("b").title)
        assertNull(rows.getValue("c").title)
        assertEquals(MoneyChannel.Card, rows.getValue("a").channel)
        assertEquals("Kestrel", rows.getValue("a").channelLabel)
        assertEquals("4821", rows.getValue("a").last4)
        assertNull(rows.getValue("c").channel)
    }

    @Test
    fun `transfers and bill payments are not counted, income is a credit, purchases debits`() {
        val rows = ledger(
            txn("p", "2026-12-20T05:00:00Z"),
            txn("i", "2026-12-20T06:00:00Z", kind = TxnKind.INCOME, direction = Direction.CREDIT),
            txn("t", "2026-12-20T07:00:00Z", kind = TxnKind.INTERNAL_TRANSFER),
            txn("b", "2026-12-20T08:00:00Z", kind = TxnKind.CARD_BILL_PAYMENT),
        ).activityDays().single().rows.associateBy { it.id }

        assertEquals(AmountKind.Debit, rows.getValue("p").amountKind)
        assertEquals(AmountKind.Credit, rows.getValue("i").amountKind)
        assertTrue(rows.getValue("t").notCounted)
        assertTrue(rows.getValue("b").notCounted)
        assertFalse(rows.getValue("p").notCounted)
    }

    @Test
    fun `an amount in another currency with no rate says so, and keeps its own currency`() {
        val row = ledger(txn("f", "2026-12-20T05:00:00Z", amount = Money.ofMajor(12, Currency.EUR)))
            .activityDays().single().rows.single()

        assertEquals(Currency.EUR, row.amount.currency)
        assertNull(row.homeAmount)
        assertTrue(row.noRate)
    }

    @Test
    fun `an empty ledger has no days`() {
        assertTrue(ledger().activityDays().isEmpty())
    }
}
