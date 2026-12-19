package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import kotlin.time.Duration

/**
 * Links credits to the debits they undo:
 * - a reversal to the failed debit it cancels: same instrument, amount and reference, or for a
 *   reversal without the reference, the latest failed debit to the same payee;
 * - a refund to the purchase it refunds: same instrument (or one funded by it), same merchant,
 *   earlier and not yet fully refunded. The purchase's own reference wins, then an equal amount,
 *   then the latest purchase: a partial refund names no order, so with several open purchases
 *   from the merchant the link is a best guess (the category it subtracts from is the same);
 * - a credit that reads like income from a merchant the user recently paid (a UPI refund to an
 *   account) the same way, when [RefundEvidence] allows it: it then becomes a refund.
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

    /**
     * Links refunds to purchases. Refunds the words gave away come first; then credits that read
     * like income but that [RefundEvidence] says could be money back from a merchant (a UPI refund
     * to an account) become refunds when a purchase to link them to is found, within
     * [LedgerConfig.inferredRefundWindow]. [kinds] is updated for those.
     */
    fun refunds(ordered: List<TxnCandidate>, kinds: MutableMap<String, TxnKind>): List<TxnLink> {
        val purchases = ordered.filter { it.direction == Direction.DEBIT && kinds[it.id] == TxnKind.PURCHASE }
        val refunds = ordered.filter { it.direction == Direction.CREDIT && kinds[it.id] == TxnKind.REFUND }
        val evidence = RefundEvidence(ordered, kinds, registry.regions)
        val likely = ordered.filter(evidence::couldBeRefund)
        val refunded = mutableMapOf<String, Money>()
        val links = mutableMapOf<String, TxnLink>()
        link(refunds, purchases, config.refundWindow, refunded, links)
        link(likely, purchases, config.inferredRefundWindow, refunded, links)
        likely.filter { it.id in links }.forEach { kinds[it.id] = TxnKind.REFUND }
        return (refunds + likely).mapNotNull { links[it.id] }
    }

    /**
     * Certain matches first, so a partial refund's guess never takes a purchase a full refund
     * names: the purchase's own reference, then the latest purchase of the same amount, then the
     * latest open purchase that still covers the refund.
     */
    private fun link(
        refunds: List<TxnCandidate>,
        purchases: List<TxnCandidate>,
        window: Duration,
        refunded: MutableMap<String, Money>,
        links: MutableMap<String, TxnLink>,
    ) {
        val picks = listOf<(TxnCandidate, List<TxnCandidate>) -> TxnCandidate?>(
            { refund, open -> open.firstOrNull { sameReference(it.refNo, refund.refNo) } },
            { refund, open -> open.lastOrNull { it.amount == refund.amount } },
            { _, open -> open.lastOrNull() },
        )
        picks.forEach { pick ->
            refunds.filter { it.id !in links }.forEach { refund ->
                pick(refund, refundable(refund, purchases, refunded, window))?.let { purchase ->
                    refunded[purchase.id] = (refunded[purchase.id] ?: zero(purchase)) + refund.amount
                    links[refund.id] = TxnLink(refund.id, purchase.id, LinkType.REFUND_OF)
                }
            }
        }
    }

    /** Earlier purchases from the same merchant, in the same funding family, with enough left to refund. */
    private fun refundable(
        refund: TxnCandidate,
        purchases: List<TxnCandidate>,
        refunded: Map<String, Money>,
        window: Duration,
    ) = purchases.filter {
        sameFamily(it, refund) && precedes(it, refund, window) &&
            it.amount - (refunded[it.id] ?: zero(it)) >= refund.amount && sameParty(it, refund)
    }

    private fun zero(candidate: TxnCandidate) = Money.zero(candidate.amount.currency)

    private fun precedes(earlier: TxnCandidate, later: TxnCandidate, window: Duration): Boolean =
        earlier.occurredAt <= later.occurredAt && later.occurredAt - earlier.occurredAt <= window

    private fun sameParty(a: TxnCandidate, b: TxnCandidate): Boolean = a.counterparties.any { x ->
        b.counterparties.any { y -> Counterparty.sameParty(x, y, registry.regions.handleNoise) }
    }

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
