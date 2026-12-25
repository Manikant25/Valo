package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.ingest.Classification
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlin.time.Instant

/** Synthetic ledgers for the alerts tests: made-up names, euro amounts. */
internal object AlertsTestData {
    /** The zone the engines date transactions in. */
    val zone = LedgerSnapshot(emptyList(), emptyList(), emptyList(), homeCurrency = Currency.EUR).zone

    val ACCOUNT = instrument("acct", InstrumentType.BANK_ACCOUNT)
    val CARD = instrument("card", InstrumentType.CREDIT_CARD)

    fun eur(major: Long) = Money.ofMajor(major, Currency.EUR)

    fun at(date: LocalDate, hour: Int = 12): Instant = date.atTime(LocalTime(hour, 0)).toInstant(zone)

    fun txn(
        id: String,
        on: LocalDate,
        major: Long,
        kind: TxnKind = TxnKind.PURCHASE,
        category: String? = "food_delivery",
        instrument: Instrument = ACCOUNT,
    ) = Transaction(
        id = id,
        instrumentId = instrument.id,
        kind = kind,
        amount = eur(major),
        direction = Direction.DEBIT,
        occurredAt = at(on),
        merchantId = null,
        counterparty = "Corner Shop",
        categoryId = category,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    fun ledger(transactions: List<Transaction>, cycles: List<CardCycle> = emptyList()) = LedgerView(
        instruments = listOf(ACCOUNT, CARD),
        transactions = transactions.sortedBy { it.occurredAt },
        sources = emptyList(),
        links = emptyList(),
        cycles = cycles,
        homeCurrency = Currency.EUR,
        zone = zone,
    )

    fun scamTrace(id: String, at: Instant, origin: MessageOrigin = MessageOrigin.LIVE) = MessageTrace(
        message = RawMessage(id, SourceType.SMS, "VK-NOTABANK", "synthetic", at),
        outcome = MessageOutcome.DROPPED,
        classification = Classification(MessageClass.SCAM, "scam-kyc"),
        extraction = null,
        origin = origin,
    )

    /**
     * Food delivery: 100 by the 14th in each of the three months before March, then 200 by
     * 14 March with a spend that day; groceries steady at 50.
     */
    fun paceLedger(today: LocalDate = LocalDate(2026, 3, 14)): LedgerView {
        val history = listOf(LocalDate(2025, 12, 1), LocalDate(2026, 1, 1), LocalDate(2026, 2, 1)).flatMap { first ->
            val month = "${first.year}-${first.month.ordinal}"
            listOf(
                txn("f1-$month", first, 60),
                txn("f2-$month", LocalDate(first.year, first.month, 10), 40),
                txn("f3-$month", LocalDate(first.year, first.month, 20), 300),
                txn("g-$month", LocalDate(first.year, first.month, 5), 50, category = "groceries"),
            )
        }
        val march = listOf(
            txn("f1-now", LocalDate(2026, 3, 2), 120),
            txn("f2-now", today, 80),
            txn("g-now", today, 50, category = "groceries"),
        )
        return ledger(history + march)
    }

    private fun instrument(id: String, type: InstrumentType) = Instrument(
        id = id,
        type = type,
        issuer = null,
        last4 = null,
        label = if (type == InstrumentType.CREDIT_CARD) "Example Card" else "Example Account",
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = true,
    )
}
