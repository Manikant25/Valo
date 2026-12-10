package com.manikant.valo.core.database.fixtures

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Small synthetic ledger pieces for the database tests. Names and numbers are made up. */
object Fixtures {

    /** 2026-03-01T00:00:00Z. */
    private val MARCH_1 = Instant.fromEpochMilliseconds(1_772_323_200_000L)

    /** Midnight UTC on the given day of March 2026. */
    fun day(dayOfMonth: Int): Instant = MARCH_1 + (dayOfMonth - 1).days

    fun instrument(id: String, type: InstrumentType = InstrumentType.BANK_ACCOUNT, last4: String? = "8535") =
        Instrument(
            id = id,
            type = type,
            issuer = "Kestrel Bank",
            last4 = last4,
            label = "Kestrel ••${last4 ?: "cash"}",
            fundedBy = null,
            statementDay = null,
            dueDay = null,
            confirmedByUser = true,
        )

    val savings = instrument(id = "savings")

    val creditCard = instrument(id = "card", type = InstrumentType.CREDIT_CARD, last4 = "4021").copy(
        issuer = "Heron Card",
        label = "Heron ••4021",
        fundedBy = "savings",
        statementDay = 12,
        dueDay = 1,
        confirmedByUser = false,
    )

    fun transaction(
        id: String,
        instrumentId: String = savings.id,
        amountMinor: Long = 45_000L,
        at: Instant = day(1),
        kind: TxnKind = TxnKind.PURCHASE,
    ) = Transaction(
        id = id,
        instrumentId = instrumentId,
        kind = kind,
        amount = Money(amountMinor, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = at,
        merchantId = null,
        counterparty = null,
        categoryId = null,
        refNo = null,
        balanceAfter = null,
        confidence = 0.9f,
        note = null,
    )
}
