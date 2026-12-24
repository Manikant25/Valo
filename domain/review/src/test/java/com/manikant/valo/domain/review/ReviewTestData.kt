package com.manikant.valo.domain.review

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.Payday
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/** Small synthetic ledgers for the composer's rules, in euros so nothing here is about one region. */
internal object ReviewTestData {

    val ZONE: TimeZone = TimeZone.of("Europe/Berlin")
    val CURRENCY: Currency = Currency.EUR

    fun eur(cents: Long) = Money(cents, CURRENCY)

    private fun instrument(id: String, type: InstrumentType) = Instrument(
        id = id,
        type = type,
        issuer = null,
        last4 = null,
        label = id,
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = true,
    )

    val ACCOUNT = instrument("acct", InstrumentType.BANK_ACCOUNT)
    val CARD = instrument("card", InstrumentType.CREDIT_CARD)
    val SAVINGS = instrument("savings", InstrumentType.BANK_ACCOUNT)

    private var next = 0

    /** A transaction on [on] ("2026-11-05") at noon. */
    @Suppress("LongParameterList") // A test builder: every field has a default but the few a test sets.
    fun txn(
        on: String,
        cents: Long,
        kind: TxnKind = TxnKind.PURCHASE,
        category: String? = "groceries",
        merchant: String? = null,
        instrument: Instrument = ACCOUNT,
        direction: Direction = if (kind in CREDITS) Direction.CREDIT else Direction.DEBIT,
        id: String = "t${next++}",
    ) = Transaction(
        id = id,
        instrumentId = instrument.id,
        kind = kind,
        amount = eur(cents),
        direction = direction,
        occurredAt = LocalDateTime.parse("${on}T12:00:00").toInstant(ZONE),
        merchantId = merchant,
        counterparty = null,
        categoryId = category,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    private val CREDITS = setOf(TxnKind.INCOME, TxnKind.REFUND, TxnKind.REVERSAL)

    @Suppress("LongParameterList") // As the tools' ledger: each input is optional.
    fun ledger(
        transactions: List<Transaction>,
        today: String,
        links: List<TxnLink> = emptyList(),
        goals: List<Goal> = emptyList(),
        anchors: List<BalanceAnchor> = emptyList(),
        payday: Payday? = null,
        names: Map<String, String> = emptyMap(),
    ): ToolLedger {
        val snapshot = LedgerSnapshot(
            listOf(ACCOUNT, CARD, SAVINGS),
            transactions,
            links,
            homeCurrency = CURRENCY,
            zone = ZONE,
        )
        return ToolLedger(
            snapshot = snapshot,
            today = LocalDate.parse(today),
            style = NumberingStyle.International,
            payday = payday,
            balanceAnchors = anchors,
            goals = goals,
            names = names,
        )
    }
}
