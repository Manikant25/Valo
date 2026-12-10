package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.entity.CardCycleEntity
import com.manikant.valo.core.database.entity.InstrumentEntity
import com.manikant.valo.core.database.entity.TransactionEntity
import com.manikant.valo.core.database.entity.TxnLinkEntity
import com.manikant.valo.core.database.entity.TxnSourceEntity
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

// Entity ⇄ :core:model. Reading a row builds the model type, so its invariants (four-digit last4,
// non-negative amounts, one currency per transaction) are checked on the way out as well as in.

fun Instrument.toEntity() = InstrumentEntity(
    id = id,
    type = type.name,
    issuer = issuer,
    last4 = last4,
    label = label,
    fundedBy = fundedBy,
    statementDay = statementDay,
    dueDay = dueDay,
    confirmedByUser = confirmedByUser,
)

fun InstrumentEntity.toModel() = Instrument(
    id = id,
    type = InstrumentType.valueOf(type),
    issuer = issuer,
    last4 = last4,
    label = label,
    fundedBy = fundedBy,
    statementDay = statementDay,
    dueDay = dueDay,
    confirmedByUser = confirmedByUser,
)

fun Transaction.toEntity() = TransactionEntity(
    id = id,
    instrumentId = instrumentId,
    kind = kind.name,
    amountMinor = amount.minor,
    currency = amount.currency.code,
    direction = direction.name,
    occurredAt = occurredAt.toEpochMilliseconds(),
    merchantId = merchantId,
    counterparty = counterparty,
    categoryId = categoryId,
    refNo = refNo,
    balanceAfterMinor = balanceAfter?.minor,
    confidence = confidence,
    note = note,
)

fun TransactionEntity.toModel(): Transaction {
    val currency = currencyOf(currency)
    return Transaction(
        id = id,
        instrumentId = instrumentId,
        kind = TxnKind.valueOf(kind),
        amount = Money(amountMinor, currency),
        direction = Direction.valueOf(direction),
        occurredAt = Instant.fromEpochMilliseconds(occurredAt),
        merchantId = merchantId,
        counterparty = counterparty,
        categoryId = categoryId,
        refNo = refNo,
        balanceAfter = balanceAfterMinor?.let { Money(it, currency) },
        confidence = confidence,
        note = note,
    )
}

fun TxnSource.toEntity() = TxnSourceEntity(
    transactionId = transactionId,
    sourceType = sourceType.name,
    rawRef = rawRef,
    parsedBy = parsedBy.name,
)

fun TxnSourceEntity.toModel() = TxnSource(
    transactionId = transactionId,
    sourceType = SourceType.valueOf(sourceType),
    rawRef = rawRef,
    parsedBy = ParsedBy.valueOf(parsedBy),
)

fun TxnLink.toEntity() = TxnLinkEntity(fromId = fromId, toId = toId, linkType = linkType.name)

fun TxnLinkEntity.toModel() = TxnLink(fromId = fromId, toId = toId, linkType = LinkType.valueOf(linkType))

/** All amounts of a cycle are stored in one currency column, so they must share a currency. */
fun CardCycle.toEntity(): CardCycleEntity {
    val currency = paid.currency
    require(totalDue?.currency.let { it == null || it == currency }) { "totalDue in a different currency" }
    require(minDue?.currency.let { it == null || it == currency }) { "minDue in a different currency" }
    return CardCycleEntity(
        instrumentId = instrumentId,
        statementDate = statementDate.toEpochDays(),
        dueDate = dueDate.toEpochDays(),
        totalDueMinor = totalDue?.minor,
        minDueMinor = minDue?.minor,
        paidMinor = paid.minor,
        currency = currency.code,
    )
}

fun CardCycleEntity.toModel(): CardCycle {
    val currency = currencyOf(currency)
    return CardCycle(
        instrumentId = instrumentId,
        statementDate = LocalDate.fromEpochDays(statementDate),
        dueDate = LocalDate.fromEpochDays(dueDate),
        totalDue = totalDueMinor?.let { Money(it, currency) },
        minDue = minDueMinor?.let { Money(it, currency) },
        paid = Money(paidMinor, currency),
    )
}
