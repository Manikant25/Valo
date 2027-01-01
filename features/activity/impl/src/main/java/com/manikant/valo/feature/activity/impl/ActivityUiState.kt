package com.manikant.valo.feature.activity.impl

import androidx.compose.runtime.Immutable
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.isManual
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.domain.ledger.merchant.Categories
import com.manikant.valo.domain.ledger.merchant.MerchantTags
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime

/**
 * A-01's list (APP_SPEC §8.2): the transactions [filter] keeps, newest day first, newest first
 * within a day, with what the filters can offer and the sticky summary. [restored] is false until
 * the stored ledger has been read, so the screen doesn't flash "No transactions yet" at launch.
 */
@Immutable
internal data class ActivityUiState(
    val days: List<ActivityDay> = emptyList(),
    val restored: Boolean = false,
    /** Transactions in the whole ledger, before search and filters. */
    val total: Int = 0,
    val filter: ActivityFilter = ActivityFilter(),
    val facets: ActivityFacets = ActivityFacets(),
    val summary: ActivitySummary? = null,
    /** Ids of the kept receipt photos (a receipt's raw reference). */
    val receiptPhotoIds: Set<String> = emptySet(),
) {
    /** The ledger has no transaction at all. */
    val isEmpty: Boolean get() = total == 0

    /** There are transactions, but none the search and filters keep. */
    val noMatches: Boolean get() = total > 0 && days.isEmpty()

    /** The row with [id] in the list now, or `null` when it left it. */
    fun row(id: String): ActivityRow? = days.firstNotNullOfOrNull { day -> day.rows.firstOrNull { it.id == id } }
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
    val date: LocalDate,
    val time: LocalTime,
    /** In the currency it was charged in; [amountKind] gives the sign. */
    val amount: Money,
    val amountKind: AmountKind,
    /** The home-currency value when [amount] is in another currency and a rate is known. */
    val homeAmount: Money?,
    /** In another currency with no rate to the home currency yet. */
    val noRate: Boolean,
    val instrumentId: String? = null,
    /** The instrument's full name, for the account filter. */
    val instrumentLabel: String? = null,
    val note: String? = null,
    /** The counterparty as printed (a UPI id), searched even when a name was resolved. */
    val counterparty: String? = null,
    /** A payment the user can tag ([MerchantTags.taggable]): its category comes from its payee. */
    val taggable: Boolean = false,
    /** Money in: the kinds the user can pick are the ones for money coming in. */
    val credit: Boolean = false,
    /** Added by hand (quick add): its amount and date can be edited, and it can be deleted. */
    val manual: Boolean = false,
    /** Excluded by the user: shown only when the type filter asks for excluded ones, to restore. */
    val excluded: Boolean = false,
    /** Its amount or date is the user's correction of what Valo read ("This number looks wrong"). */
    val corrected: Boolean = false,
) {
    /** No category worth the name yet: the row asks for a tag. */
    val wantsTag: Boolean get() = taggable && (categoryId == null || categoryId == Categories.OTHER)

    /** Internal transfers, card bill payments and top-ups: greyed, with ↔ (APP_SPEC §8.2). */
    val notCounted: Boolean get() = amountKind == AmountKind.Transfer

    /** What a search looks in, normalised once ([normalise]). */
    val searchText: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        normalise(
            listOfNotNull(title, counterparty, note, categoryId, channelLabel, instrumentLabel, kind.name)
                .joinToString(" "),
        )
    }
}

/** The ledger's transactions as rows, newest first. */
internal fun LedgerView.activityRows(): List<ActivityRow> = rowsOf(transactions, excluded = false)

/**
 * [transactions] as rows, newest first, read with this ledger's names, instruments and zone:
 * [excluded] marks transactions the user left out (which this ledger no longer holds).
 */
internal fun LedgerView.rowsOf(transactions: List<Transaction>, excluded: Boolean): List<ActivityRow> = transactions
    .sortedWith(compareByDescending<Transaction> { it.occurredAt }.thenBy { it.id })
    .map { txn ->
        txn.occurredAt.toLocalDateTime(zone).let { at -> row(txn, at.time, at.date).copy(excluded = excluded) }
    }

/** [this] rows, already newest first, under a heading per day. */
internal fun List<ActivityRow>.byDay(): List<ActivityDay> =
    groupBy { it.date }.map { (date, dayRows) -> ActivityDay(date, dayRows) }

/** The ledger's transactions grouped by day, newest first. */
internal fun LedgerView.activityDays(): List<ActivityDay> = activityRows().byDay()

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
        date = date,
        time = time,
        amount = txn.amount,
        amountKind = txn.amountKind(),
        homeAmount = home,
        noRate = foreign && home == null,
        instrumentId = txn.instrumentId,
        instrumentLabel = instrument?.label?.takeIf { it.isNotBlank() },
        note = txn.note?.takeIf { it.isNotBlank() },
        counterparty = txn.counterparty?.takeIf { it.isNotBlank() },
        taggable = MerchantTags.taggable(txn),
        credit = txn.direction == Direction.CREDIT,
        manual = isManual(txn.id),
    )
}

/** The sign and colour a transaction's amount is shown with. */
internal fun Transaction.amountKind(): AmountKind = when (kind) {
    TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP, TxnKind.INVESTMENT -> AmountKind.Transfer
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

/** [this] row as it is now, as a change to adjust one field of. */
internal fun ActivityRow.change() = RowChange(
    payee = title.orEmpty(),
    note = note.orEmpty(),
    kind = kind,
    amount = amount.takeIf { manual },
    date = date.takeIf { manual },
)

/** A change made on A-02: [amount] and [date] only for a transaction added by hand. */
@Immutable
internal data class RowChange(
    val payee: String,
    val note: String,
    val kind: TxnKind,
    val amount: Money? = null,
    val date: LocalDate? = null,
)

/** What the edit sheet can do with a row. */
internal class EditActions(
    /** Saves a change made in place on A-02. */
    val onSave: (RowChange) -> Unit = {},
    val onRemove: () -> Unit = {},
    val onRestore: () -> Unit = {},
    /** Takes back the user's correction: the bank's amount and date again. */
    val onUndoCorrection: () -> Unit = {},
)

/** What the user said is wrong with a captured transaction, and the fix they gave. */
@Immutable
internal data class WrongNumber(
    val problem: NumberProblem,
    /** What the bank really charged, for [NumberProblem.WRONG_AMOUNT]. */
    val amount: Money? = null,
    /** The day it really happened, for [NumberProblem.WRONG_DATE]. */
    val date: LocalDate? = null,
    /** Who it really went to, for [NumberProblem.WRONG_MERCHANT]. */
    val payee: String? = null,
)

/** What "This number looks wrong" asks of the screen's owner. */
internal class WrongActions(
    val bankMessage: (ActivityRow) -> String? = { null },
    val onSave: (ActivityRow, WrongNumber) -> Unit = { _, _ -> },
)

/** What A-02 can do: change the payment in place, open its sheets, open another transaction. */
internal class DetailActions(
    val edit: EditActions = EditActions(),
    val onTag: () -> Unit = {},
    val onLooksWrong: () -> Unit = {},
    val onOpen: (String) -> Unit = {},
    /** The kept receipt photo's bytes, for the thumbnail. */
    val receiptImage: suspend (String) -> ByteArray? = { null },
    /** Opens the kept receipt photo full size. */
    val onOpenReceiptPhoto: (String) -> Unit = {},
    /** Sets the rate for the amount's currency on its day ("90.5"); `null` forgets the user's rate. */
    val onSetRate: (String?) -> Unit = {},
)
