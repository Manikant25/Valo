package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink

/**
 * Links credits to the debits they undo:
 * - a reversal to the failed debit it cancels: same instrument, amount and reference, or for a
 *   reversal without the reference, the latest failed debit to the same payee;
 * - a refund to the purchase it refunds: same instrument (or one funded by it), same merchant,
 *   earlier and not yet fully refunded. The purchase's own reference wins, then an equal amount,
 *   then the latest purchase: a partial refund names no order, so with several open purchases
 *   from the merchant the link is a best guess (the category it subtracts from is the same).
 *
 * Each failed debit is reversed once. A credit sharing a failed debit's reference is a reversal
 * whatever the parser called it.
 */
internal class LinkMatcher(private val registry: InstrumentRegistry, private val config: LedgerConfig) {

    fun reversals(ordered: List<TxnCandidate>, kinds: MutableMap<String, TxnKind>): List<TxnLink> {
        val open = ordered.filter { it.direction == Direction.DEBIT && kinds[it.id] == TxnKind.FAILED }.toMutableList()
        return ordered.filter {
            it.direction == Direction.CREDIT && kinds[it.id] in REVERSIBLE_AS
        }.mapNotNull { credit ->
            val candidates = open.filter {
                it.instrumentId == credit.instrumentId && it.amount == credit.amount &&
                    precedes(it, credit, config.reversalWindow)
            }
            val failed = candidates.firstOrNull { sameReference(it.refNo, credit.refNo) }
                ?: candidates.lastOrNull { kinds[credit.id] == TxnKind.REVERSAL && sameParty(it, credit) }
            failed?.let {
                open.remove(it)
                kinds[credit.id] = TxnKind.REVERSAL
                TxnLink(credit.id, it.id, LinkType.REVERSAL_OF)
            }
        }
    }

    fun refunds(ordered: List<TxnCandidate>, kinds: Map<String, TxnKind>): List<TxnLink> {
        val purchases = ordered.filter { it.direction == Direction.DEBIT && kinds[it.id] == TxnKind.PURCHASE }
        val refunds = ordered.filter { it.direction == Direction.CREDIT && kinds[it.id] == TxnKind.REFUND }
        val refunded = mutableMapOf<String, Money>()
        val links = mutableMapOf<String, TxnLink>()
        // Certain matches first, so a partial refund's guess never takes a purchase a full refund names.
        val picks = listOf<(TxnCandidate, List<TxnCandidate>) -> TxnCandidate?>(
            { refund, open -> open.firstOrNull { sameReference(it.refNo, refund.refNo) } },
            { refund, open -> open.lastOrNull { it.amount == refund.amount } },
            { _, open -> open.lastOrNull() },
        )
        picks.forEach { pick ->
            refunds.filter { it.id !in links }.forEach { refund ->
                pick(refund, refundable(refund, purchases, refunded))?.let { purchase ->
                    refunded[purchase.id] = (refunded[purchase.id] ?: zero(purchase)) + refund.amount
                    links[refund.id] = TxnLink(refund.id, purchase.id, LinkType.REFUND_OF)
                }
            }
        }
        return refunds.mapNotNull { links[it.id] }
    }

    /** Earlier purchases from the same merchant, in the same funding family, with enough left to refund. */
    private fun refundable(refund: TxnCandidate, purchases: List<TxnCandidate>, refunded: Map<String, Money>) =
        purchases.filter {
            sameFamily(it, refund) && precedes(it, refund, config.refundWindow) &&
                it.amount - (refunded[it.id] ?: zero(it)) >= refund.amount && sameParty(it, refund)
        }

    private fun zero(candidate: TxnCandidate) = Money.zero(candidate.amount.currency)

    private fun precedes(earlier: TxnCandidate, later: TxnCandidate, window: kotlin.time.Duration): Boolean =
        earlier.occurredAt <= later.occurredAt && later.occurredAt - earlier.occurredAt <= window

    private fun sameParty(a: TxnCandidate, b: TxnCandidate): Boolean =
        a.counterparties.any { x -> b.counterparties.any { y -> Counterparty.sameParty(x, y) } }

    /** The same instrument, or two linked by funding: a UPI Lite purchase is refunded to its account. */
    private fun sameFamily(a: TxnCandidate, b: TxnCandidate): Boolean = root(a.instrumentId) == root(b.instrumentId)

    private fun root(id: String): String {
        var current = id
        repeat(MAX_FUNDING_DEPTH) {
            current = registry.instrument(current)?.fundedBy ?: return current
        }
        return current
    }

    private companion object {
        val REVERSIBLE_AS = setOf(TxnKind.REVERSAL, TxnKind.INCOME, TxnKind.REFUND)

        /** Funding chains are short (handle → card → nothing); the bound only guards against a cycle. */
        const val MAX_FUNDING_DEPTH = 4
    }
}
