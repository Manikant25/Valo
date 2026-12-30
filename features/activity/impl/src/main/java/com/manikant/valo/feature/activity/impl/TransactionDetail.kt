package com.manikant.valo.feature.activity.impl

import androidx.compose.runtime.Immutable
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

/**
 * A-02 Transaction detail (APP_SPEC §8.2): the row, and what builds trust in it: every source it
 * was seen in, the transactions it is linked with, its reference number and, for an amount in
 * another currency, the home-currency value and the rate behind it.
 */
@Immutable
internal data class TransactionDetail(
    val row: ActivityRow,
    /** The rail's reference: a UPI RRN, a card auth code, a cheque number. */
    val refNo: String?,
    val seenIn: List<SeenIn>,
    val links: List<LinkedItem>,
    val fx: FxDetail?,
    /** The kept photo of the receipt this payment was saved from; `null` when there is none. */
    val receiptPhotoId: String? = null,
)

/** One source that described the transaction. */
@Immutable
internal data class SeenIn(
    val type: SourceType,
    /** The message's sender ("VM-HDFCBK"), while Valo still has the message. */
    val sender: String? = null,
    /** The imported statement whose period covers the transaction, for a statement line. */
    val statementFrom: LocalDate? = null,
    val statementTo: LocalDate? = null,
)

/** A transaction (or card bill) this one is linked with, and how. */
@Immutable
internal data class LinkedItem(
    val type: LinkType,
    /** This transaction is the link's source: the refund, the reversal, the bill payment. */
    val outgoing: Boolean,
    /** The other transaction, to open; `null` for a card bill. */
    val otherId: String? = null,
    val title: String? = null,
    val amount: Money? = null,
    val date: LocalDate? = null,
)

/** An amount charged in another currency, and what it is worth at home. */
@Immutable
internal data class FxDetail(
    val charged: Money,
    /** The home-currency value; `null` when there is no rate yet. */
    val home: Money?,
    val rate: FxRate?,
    /** Where [rate] came from. */
    val source: RateSource?,
    /** The day the rate is for: the day the money moved. */
    val day: LocalDate,
)

/** Where a rate came from, as A-02 says it. */
internal enum class RateSource { BILL, MANUAL, REFERENCE }

/** The detail of transaction [id] as [state] shows it (excluded ones too); `null` when it is gone. */
internal fun PipelineState.detailOf(id: String): TransactionDetail? {
    val ledger = ledger
    val excluded = excludedTransactions.firstOrNull { it.id == id }
    val txn = ledger.transaction(id) ?: excluded ?: return null
    val corrected = transactionEdits.any { it.transactionId == id && it.correction }
    val row = ledger.rowsOf(listOf(txn), excluded = excluded != null).single().copy(corrected = corrected)
    return TransactionDetail(
        row = row,
        refNo = txn.refNo?.takeIf { it.isNotBlank() },
        seenIn = seenIn(txn),
        links = ledger.linksOf(id).map { link ->
            val outgoing = link.fromId == id
            ledger.linked(id, if (outgoing) link.toId else link.fromId, link.linkType, outgoing)
        },
        fx = ledger.fxOf(txn),
    )
}

private fun PipelineState.seenIn(txn: Transaction): List<SeenIn> {
    val senders = messages.associate { it.message.id to it.message.sender }
    val date = txn.occurredAt.toLocalDateTime(ledger.zone).date
    return ledger.sourcesOf(txn.id).map { source ->
        when (source.sourceType) {
            SourceType.STATEMENT -> {
                // Statement lines don't name their file: the statement of that account whose dates cover it.
                val covering = statements.firstOrNull {
                    it.instrumentId == txn.instrumentId && date >= it.periodStart && date <= it.periodEnd
                }
                SeenIn(SourceType.STATEMENT, statementFrom = covering?.periodStart, statementTo = covering?.periodEnd)
            }

            else -> SeenIn(source.sourceType, sender = senders[source.rawRef])
        }
    }.distinct()
}

private fun LedgerView.linked(id: String, otherId: String, type: LinkType, outgoing: Boolean): LinkedItem {
    if (type == LinkType.BILL_PAYMENT_FOR_CYCLE) {
        // The link's target is the card cycle it pays, not a transaction.
        val cycle = cycle(otherId)
        return LinkedItem(
            type = type,
            outgoing = outgoing,
            title = cycle?.let { instrument(it.instrumentId)?.label },
            amount = cycle?.totalDue,
            date = cycle?.dueDate,
        )
    }
    val other = transaction(otherId)
    return LinkedItem(
        type = type,
        outgoing = outgoing,
        otherId = other?.id?.takeIf { it != id },
        title = other?.let { merchantNames[it.id] ?: it.counterparty ?: instrument(it.instrumentId)?.label },
        amount = other?.amount,
        date = other?.occurredAt?.toLocalDateTime(zone)?.date,
    )
}

private fun LedgerView.fxOf(txn: Transaction): FxDetail? {
    if (txn.amount.currency == homeCurrency) return null
    val day = txn.occurredAt.toLocalDateTime(zone).date
    val rate = rates.rate(txn.amount.currency, homeCurrency, day)
    return FxDetail(
        charged = txn.amount,
        home = rate?.convert(txn.amount),
        rate = rate,
        source = rate?.let { found ->
            when {
                billedRates.any { it.sameDayPair(found) } -> RateSource.BILL
                manualRates.any { it.sameDayPair(found) } -> RateSource.MANUAL
                else -> RateSource.REFERENCE
            }
        },
        day = day,
    )
}

/** The same pair and day, stored either way round. */
private fun FxRate.sameDayPair(other: FxRate): Boolean {
    val sameWay = from == other.from && to == other.to
    val otherWay = from == other.to && to == other.from
    return date == other.date && (sameWay || otherWay)
}
