package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.entity.TransactionEditEntity
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TxnKind
import kotlin.time.Instant

fun TransactionEdit.toEntity() = TransactionEditEntity(
    transactionId = transactionId,
    payee = payee,
    note = note,
    kind = kind?.name,
    amountMinor = amount?.minor,
    currency = amount?.currency?.code,
    occurredAt = occurredAt?.toEpochMilliseconds(),
    hidden = hidden.name,
    correction = correction,
)

/** A row whose kind, currency or hidden state this version doesn't know reads as unchanged there. */
fun TransactionEditEntity.toModel() = TransactionEdit(
    transactionId = transactionId,
    payee = payee,
    note = note,
    kind = kind?.let { name -> TxnKind.entries.firstOrNull { it.name == name } },
    amount = amountMinor?.let { minor -> currency?.let(Currency::forCode)?.let { Money(minor, it) } }
        ?.takeIf { !it.isNegative && !it.isZero },
    occurredAt = occurredAt?.let(Instant::fromEpochMilliseconds),
    hidden = TransactionEdit.Hidden.entries.firstOrNull { it.name == hidden } ?: TransactionEdit.Hidden.NONE,
    correction = correction,
)
