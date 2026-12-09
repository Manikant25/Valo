package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind

/** A debit on one own instrument and the credit it became on another. */
internal data class TransferPair(val debit: TxnCandidate, val credit: TxnCandidate, val kind: TxnKind)

/**
 * Finds both legs of money moving between the user's own instruments:
 * 1. a debit and a credit on different instruments with the same reference and amount (IMPS,
 *    NEFT and UPI print the same RRN on both sides);
 * 2. a card or BNPL credit with no payee ("credited to your card") and an account debit of the
 *    same amount: a bill-like one (biller ID, "credit card", a payee that paid this card before)
 *    within [LedgerConfig.billPaymentWindow], else any purchase-like one within
 *    [LedgerConfig.looseTransferWindow].
 *
 * The pair's kind follows the receiving instrument: card or BNPL → bill payment, UPI Lite or
 * wallet → top-up, cash → ATM withdrawal, anything else → internal transfer.
 */
internal class TransferMatcher(private val registry: InstrumentRegistry, private val config: LedgerConfig) {

    fun match(ordered: List<TxnCandidate>): List<TransferPair> {
        val eligible = ordered.filter { it.kindHint !in NOT_TRANSFERS }
        val debits = eligible.filter { it.direction == Direction.DEBIT }.toMutableList()
        val credits = eligible.filter { it.direction == Direction.CREDIT }
        val pairs = mutableListOf<TransferPair>()
        val paired = mutableSetOf<String>()
        fun take(credit: TxnCandidate, finder: (TxnCandidate) -> TxnCandidate?) {
            if (credit.id in paired) return
            val debit = finder(credit) ?: return
            debits.remove(debit)
            paired += credit.id
            pairs += TransferPair(debit, credit, kindInto(typeOf(credit)))
        }
        credits.forEach { credit -> take(credit) { byReference(it, debits) } }
        credits.forEach { credit -> take(credit) { byBillPayment(it, debits) } }
        return pairs
    }

    private fun byReference(credit: TxnCandidate, debits: List<TxnCandidate>): TxnCandidate? {
        val ref = credit.refNo ?: return null
        return debits
            .filter { sameReference(it.refNo, ref) && sameMoney(it, credit) && it.instrumentId != credit.instrumentId }
            .filter { gap(it, credit) <= config.sameReferenceWindow }
            .minWithOrNull(compareBy({ gap(it, credit) }, { it.id }))
    }

    private fun byBillPayment(credit: TxnCandidate, debits: List<TxnCandidate>): TxnCandidate? {
        val looksLikePayment = credit.counterparties.isEmpty() || credit.kindHint == TxnKind.CARD_BILL_PAYMENT
        if (typeOf(credit) !in LIABILITIES || !looksLikePayment) return null
        val near = debits.filter { sameMoney(it, credit) && typeOf(it) !in LIABILITIES }
        val order = compareBy<TxnCandidate>({ gap(it, credit) }, { it.id })
        val billLike = near.filter { gap(it, credit) <= config.billPaymentWindow && billLike(it, credit.instrumentId) }
        val loose = near.filter { gap(it, credit) <= config.looseTransferWindow && it.kindHint in LOOSE_HINTS }
        return billLike.minWithOrNull(order) ?: loose.minWithOrNull(order)
    }

    private fun billLike(debit: TxnCandidate, cardId: String): Boolean = debit.kindHint == TxnKind.CARD_BILL_PAYMENT ||
        debit.counterparties.any { KindCues.isCardBill(it) || registry.ownParties.instrumentFor(it) == cardId }

    private fun sameMoney(a: TxnCandidate, b: TxnCandidate) = a.amount == b.amount

    private fun gap(a: TxnCandidate, b: TxnCandidate) = (a.occurredAt - b.occurredAt).absoluteValue

    private fun typeOf(candidate: TxnCandidate): InstrumentType? = registry.instrument(candidate.instrumentId)?.type

    companion object {
        /** Kinds the parser reads reliably from the words, which never form a transfer. */
        val NOT_TRANSFERS = setOf(
            TxnKind.FAILED,
            TxnKind.REVERSAL,
            TxnKind.FEE,
            TxnKind.INTEREST,
            TxnKind.EMI,
            TxnKind.REFUND,
        )

        val LIABILITIES = setOf(InstrumentType.CREDIT_CARD, InstrumentType.BNPL)

        private val LOOSE_HINTS = setOf(TxnKind.PURCHASE, TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT)

        /** The kind of money moving into an own instrument of [type]. */
        fun kindInto(type: InstrumentType?): TxnKind = when (type) {
            InstrumentType.CREDIT_CARD, InstrumentType.BNPL -> TxnKind.CARD_BILL_PAYMENT
            InstrumentType.UPI_LITE, InstrumentType.WALLET -> TxnKind.TOPUP
            InstrumentType.CASH -> TxnKind.ATM_WITHDRAWAL
            else -> TxnKind.INTERNAL_TRANSFER
        }
    }
}
