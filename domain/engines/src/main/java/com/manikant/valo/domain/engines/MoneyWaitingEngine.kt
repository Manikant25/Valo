package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** Money taken by a debit that failed, with no reversal or refund seen yet. */
data class PendingRefund(
    /** The failed debit. */
    val transactionId: String,
    val instrumentId: String,
    val payeeId: String?,
    val payeeName: String?,
    val amount: Money,
    val failedOn: LocalDate,
    /** Days from the failed debit to the as-of day. */
    val daysWaiting: Int,
    /** [amount] in the ledger's home currency at its day's rate; `null` when no rate is known. */
    val homeAmount: Money? = amount,
)

/** Pending refunds as of [asOf], oldest first; [total] is in the home currency. */
data class PendingRefundsView(val asOf: LocalDate, val items: List<PendingRefund>, val total: Money) {
    /** Items in another currency with no known rate: left out of [total]. */
    val unconverted: List<PendingRefund> get() = items.filter { it.homeAmount == null }
}

/** What an avoidable cost is. */
enum class CostType {
    /** Interest or finance charges on a card, BNPL or overdraft balance. */
    INTEREST,
    LATE_FEE,

    /** Foreign-currency markup. */
    FX_MARKUP,

    /** Convenience fees and surcharges. */
    CONVENIENCE_FEE,

    /** Other card and BNPL charges: annual fees, over-limit fees. */
    CARD_FEE,

    /** Bank charges: SMS alerts, minimum-balance penalties. */
    BANK_FEE,
}

/** One avoidable charge. */
data class AvoidableCost(
    val transactionId: String,
    val date: LocalDate,
    val instrumentId: String,
    val type: CostType,
    val amount: Money,
    /** What the charge printed, e.g. "Annual Fee incl GST". */
    val label: String?,
    /** [amount] in the ledger's home currency at its day's rate; `null` when no rate is known. */
    val homeAmount: Money? = amount,
)

/** Avoidable costs in [range], oldest first. */
data class AvoidableCostsView(
    val range: DateRange,
    val items: List<AvoidableCost>,
    /** In the home currency, like [byType]. */
    val total: Money,
    val byType: Map<CostType, Money>,
) {
    /** Items in another currency with no known rate: left out of [total] and [byType]. */
    val unconverted: List<AvoidableCost> get() = items.filter { it.homeAmount == null }
}

/**
 * Money the user is owed or lost without needing to (PROJECT §2 "forgotten payments", §7
 * `get_pending_refunds` and `get_avoidable_costs`).
 *
 * **Pending refunds:** a failed debit (the bank took the money but the payment didn't go
 * through) on or before the as-of day that no reversal or refund dated on or before it is
 * linked to (the ledger links them: same instrument, amount and reference). It stays pending
 * however old it is: the money is still owed. A return the user started with a merchant leaves
 * no message until the refund arrives, so it can't be listed.
 *
 * **Avoidable costs:** debits of kind fee or interest in the range, on any instrument. Interest
 * earned is a credit and never counts. The type comes from the kind and the printed text: late
 * fee, FX markup, convenience fee by their words, interest by kind, otherwise a card fee on a card
 * or BNPL account and a bank fee elsewhere.
 */
class MoneyWaitingEngine(private val snapshot: LedgerSnapshot) {

    fun pendingRefunds(asOf: LocalDate): PendingRefundsView {
        val settled = snapshot.links.filter { link ->
            link.linkType in SETTLES && snapshot.transaction(link.fromId)?.let { snapshot.dateOf(it) <= asOf } == true
        }.map { it.toId }.toSet()
        val items = snapshot.transactions.filter {
            it.kind == TxnKind.FAILED && it.direction == Direction.DEBIT && it.id !in settled &&
                snapshot.dateOf(it) <= asOf
        }.map { txn ->
            PendingRefund(
                transactionId = txn.id,
                instrumentId = txn.instrumentId,
                payeeId = Payees.key(txn),
                payeeName = Payees.name(txn),
                amount = txn.amount,
                failedOn = snapshot.dateOf(txn),
                daysWaiting = snapshot.dateOf(txn).daysUntil(asOf),
                homeAmount = snapshot.homeAmountOf(txn),
            )
        }
        return PendingRefundsView(asOf, items, snapshot.total(items.mapNotNull { it.homeAmount }))
    }

    fun avoidableCosts(range: DateRange): AvoidableCostsView {
        val items = snapshot.within(range).filter { it.direction == Direction.DEBIT && it.kind in COSTS }.map { txn ->
            AvoidableCost(
                transactionId = txn.id,
                date = snapshot.dateOf(txn),
                instrumentId = txn.instrumentId,
                type = typeOf(txn),
                amount = txn.amount,
                label = Payees.display(txn.counterparty ?: txn.note),
                homeAmount = snapshot.homeAmountOf(txn),
            )
        }
        return AvoidableCostsView(
            range = range,
            items = items,
            total = snapshot.total(items.mapNotNull { it.homeAmount }),
            byType = items.groupBy { it.type }
                .mapValues { (_, costs) -> snapshot.total(costs.mapNotNull { it.homeAmount }) },
        )
    }

    private fun typeOf(txn: Transaction): CostType {
        val words = listOfNotNull(txn.counterparty, txn.note).joinToString(" ").lowercase()
        return when {
            LATE.any { it in words } -> CostType.LATE_FEE
            FX.any { it in words } || FX_WORD in words.split(NON_ALPHANUMERIC) -> CostType.FX_MARKUP
            CONVENIENCE.any { it in words } -> CostType.CONVENIENCE_FEE
            txn.kind == TxnKind.INTEREST -> CostType.INTEREST
            snapshot.isLiability(txn.instrumentId) -> CostType.CARD_FEE
            else -> CostType.BANK_FEE
        }
    }

    private companion object {
        val SETTLES = setOf(LinkType.REVERSAL_OF, LinkType.REFUND_OF)
        val COSTS = setOf(TxnKind.FEE, TxnKind.INTEREST)
        val LATE = listOf("late", "overdue", "delayed payment")
        val FX = listOf("markup", "mark-up", "forex", "foreign currency", "cross currency", "cross-currency")
        const val FX_WORD = "fx"
        val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")
        val CONVENIENCE = listOf("convenience", "surcharge")
    }
}
