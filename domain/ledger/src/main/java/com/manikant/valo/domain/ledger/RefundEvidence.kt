package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.merchant.MerchantAliases
import com.manikant.valo.domain.ledger.merchant.PersonNames
import com.manikant.valo.domain.regions.ActiveRegions

/**
 * Whether a credit that reads like income could be money back from a merchant: a UPI refund to a
 * bank account prints exactly like any other credit ("credited … by UPI from TRENDORA"), so only
 * the ledger around it can tell. The credit can be a refund when:
 * - its kind is still plain income (not a transfer leg, interest, a reversal or anything the words
 *   gave away) and it names a payer;
 * - the payer isn't a person (a friend paying back is income) and doesn't print income words
 *   ("SALARY", "STIPEND", "DIVIDEND");
 * - across the whole ledger, the money that payer sent the user adds up to no more than the user
 *   paid them: refunds never exceed what was paid, while an employer or a client the user once
 *   bought from keeps paying more than that.
 *
 * Whether it *is* a refund is then up to [LinkMatcher]: an earlier purchase from the same payer, in
 * the same funding family, within [LedgerConfig.inferredRefundWindow], with at least the credit's
 * amount not yet refunded. Without one the credit stays income.
 */
internal class RefundEvidence(
    ordered: List<TxnCandidate>,
    private val kinds: Map<String, TxnKind>,
    private val regions: ActiveRegions,
) {
    private val aliases = MerchantAliases(regions)

    private val paid = ordered.filter { it.direction == Direction.DEBIT && kinds[it.id] == TxnKind.PURCHASE }
    private val received = ordered.filter { it.direction == Direction.CREDIT && kinds[it.id] in MONEY_BACK_KINDS }

    fun couldBeRefund(credit: TxnCandidate): Boolean = credit.direction == Direction.CREDIT &&
        kinds[credit.id] == TxnKind.INCOME &&
        credit.kindHint in GENERIC_HINTS &&
        credit.counterparties.isNotEmpty() &&
        credit.counterparties.none(KindCues::isIncome) &&
        !PersonNames.looksLikePerson(credit.counterparties.mapNotNull(aliases::clean), regions.businessWords) &&
        sum(received, credit) <= sum(paid, credit)

    /** What [among] adds up to for the party [credit] names. */
    private fun sum(among: List<TxnCandidate>, credit: TxnCandidate): Money {
        val currency = credit.amount.currency
        return among.filter { it.amount.currency == currency && sameParty(it, credit) }.map { it.amount }.sum(currency)
    }

    private fun sameParty(a: TxnCandidate, b: TxnCandidate): Boolean =
        a.counterparties.any { x -> b.counterparties.any { y -> Counterparty.sameParty(x, y, regions.handleNoise) } }

    private companion object {
        val GENERIC_HINTS = setOf(TxnKind.INCOME, TxnKind.PURCHASE)

        /** Credits that are money from a payer: income, and refunds the words already gave away. */
        val MONEY_BACK_KINDS = setOf(TxnKind.INCOME, TxnKind.REFUND)
    }
}
