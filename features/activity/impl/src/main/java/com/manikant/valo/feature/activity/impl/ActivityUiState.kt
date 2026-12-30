package com.manikant.valo.feature.activity.impl

import androidx.compose.runtime.Immutable
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.ui.money.MoneyChannel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime

/**
 * A-01's list (APP_SPEC §8.2): every transaction in the ledger, newest day first, newest first
 * within a day. [restored] is false until the stored ledger has been read, so the screen doesn't
 * flash "No transactions yet" at launch.
 */
@Immutable
internal data class ActivityUiState(val days: List<ActivityDay> = emptyList(), val restored: Boolean = false) {
    val isEmpty: Boolean get() = days.isEmpty()
}

/** One day's transactions, in the ledger's zone. */
@Immutable
internal data class ActivityDay(val date: LocalDate, val rows: List<ActivityRow>)

/** One transaction as a row: who, what, how it was paid, and the amount with its sign. */
@Immutable
internal data class ActivityRow(
    val id: String,
    /** The merchant or payee the resolver settled on, else the counterparty; null shows the kind. */
    val title: String?,
    val kind: TxnKind,
    val categoryId: String?,
    /** Null when the instrument is no longer in the ledger. */
    val channel: MoneyChannel?,
    /** The issuer, or the instrument's own name; null shows the channel's name. */
    val channelLabel: String?,
    val last4: String?,
    val time: LocalTime,
    /** In the currency it was charged in; [amountKind] gives the sign. */
    val amount: Money,
    val amountKind: AmountKind,
    /** The home-currency value when [amount] is in another currency and a rate is known. */
    val homeAmount: Money?,
    /** In another currency with no rate to the home currency yet. */
    val noRate: Boolean,
) {
    /** Internal transfers, card bill payments and top-ups: greyed, with ↔ (APP_SPEC §8.2). */
    val notCounted: Boolean get() = amountKind == AmountKind.Transfer
}

/** The ledger's transactions grouped by day, newest first. */
internal fun LedgerView.activityDays(): List<ActivityDay> {
    val rows = transactions
        .sortedWith(compareByDescending<Transaction> { it.occurredAt }.thenBy { it.id })
        .map { it to it.occurredAt.toLocalDateTime(zone) }
    return rows
        .groupBy({ (_, at) -> at.date }) { (txn, at) -> row(txn, at.time, at.date) }
        .map { (date, dayRows) -> ActivityDay(date, dayRows) }
}

private fun LedgerView.row(txn: Transaction, time: LocalTime, date: LocalDate): ActivityRow {
    val instrument = instrument(txn.instrumentId)
    val foreign = txn.amount.currency != homeCurrency
    val home = if (foreign) snapshot.toHome(txn.amount, date) else null
    return ActivityRow(
        id = txn.id,
        title = merchantNames[txn.id]?.takeIf { it.isNotBlank() } ?: txn.counterparty?.takeIf { it.isNotBlank() },
        kind = txn.kind,
        categoryId = txn.categoryId,
        channel = instrument?.type?.moneyChannel,
        channelLabel = instrument?.let { it.issuer ?: it.label.takeIf { label -> label.isNotBlank() } },
        last4 = instrument?.last4,
        time = time,
        amount = txn.amount,
        amountKind = txn.amountKind(),
        homeAmount = home,
        noRate = foreign && home == null,
    )
}

/** The sign and colour a transaction's amount is shown with. */
internal fun Transaction.amountKind(): AmountKind = when (kind) {
    TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP -> AmountKind.Transfer
    TxnKind.FAILED, TxnKind.REVERSAL -> AmountKind.Neutral
    else -> if (direction == Direction.CREDIT) AmountKind.Credit else AmountKind.Debit
}

internal val InstrumentType.moneyChannel: MoneyChannel
    get() = when (this) {
        InstrumentType.CREDIT_CARD -> MoneyChannel.Card
        InstrumentType.BNPL -> MoneyChannel.Bnpl
        InstrumentType.DEBIT_CARD -> MoneyChannel.Debit
        InstrumentType.UPI_LITE, InstrumentType.WALLET -> MoneyChannel.Wallet
        InstrumentType.CASH -> MoneyChannel.Cash
        InstrumentType.BANK_ACCOUNT, InstrumentType.UPI_HANDLE -> MoneyChannel.Upi
    }
