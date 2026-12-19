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
 * 2. a payee-less credit to a card, BNPL account, UPI Lite or wallet ("credited to your card",
 *    "₹500 added to UPI Lite") and an account debit of the same amount: one that looks like
 *    paying it (biller ID, "credit card", a bill-pay app such as CRED, a UPI Lite or wallet load,
 *    a payee that paid this instrument before) within [LedgerConfig.billPaymentWindow], else any purchase-like one
 *    within [LedgerConfig.looseTransferWindow].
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
        credits.forEach { credit -> take(credit) { byPayment(it, debits) } }
        return pairs
    }

    private fun byReference(credit: TxnCandidate, debits: List<TxnCandidate>): TxnCandidate? {
        val ref = credit.refNo ?: return null
        return debits
            .filter { sameReference(it.refNo, ref) && sameMoney(it, credit) && it.instrumentId != credit.instrumentId }
            .filter { gap(it, credit) <= config.sameReferenceWindow }
            .minWithOrNull(compareBy({ gap(it, credit) }, { it.id }))
    }

    private fun byPayment(credit: TxnCandidate, debits: List<TxnCandidate>): TxnCandidate? {
        val looksLikePayment = credit.counterparties.isEmpty() || credit.kindHint in OWN_MOVE_HINTS
        if (typeOf(credit) !in PAYABLE || !looksLikePayment) return null
        val near = debits.filter { sameMoney(it, credit) && typeOf(it) !in PAYABLE }
        val order = compareBy<TxnCandidate>({ gap(it, credit) }, { it.id })
        val billLike = near.filter { gap(it, credit) <= config.billPaymentWindow && billLike(it, credit.instrumentId) }
        val loose = near.filter { gap(it, credit) <= config.looseTransferWindow && it.kindHint in LOOSE_HINTS }
        return billLike.minWithOrNull(order) ?: loose.minWithOrNull(order)
    }

    private fun billLike(debit: TxnCandidate, payableId: String): Boolean {
        val card = registry.instrument(payableId)?.type in LIABILITIES
        return debit.kindHint in OWN_MOVE_HINTS ||
            debit.counterparties.any {
                KindCues.isCardBill(it) || (card && KindCues.isBillPayApp(it, registry.regions)) ||
                    KindCues.topup(it, registry.regions) != null ||
                    registry.ownParties.instrumentFor(it) == payableId
            }
    }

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

        /** Instruments the user pays into from an account: card and BNPL bills, UPI Lite and wallet loads. */
        val PAYABLE = LIABILITIES + setOf(InstrumentType.UPI_LITE, InstrumentType.WALLET)

        private val OWN_MOVE_HINTS = setOf(TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP)

        private val LOOSE_HINTS =
            setOf(TxnKind.PURCHASE, TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP)

        /** The kind of money moving into an own instrument of [type]. */
        fun kindInto(type: InstrumentType?): TxnKind = when (type) {
            InstrumentType.CREDIT_CARD, InstrumentType.BNPL -> TxnKind.CARD_BILL_PAYMENT
            InstrumentType.UPI_LITE, InstrumentType.WALLET -> TxnKind.TOPUP
            InstrumentType.CASH -> TxnKind.ATM_WITHDRAWAL
            else -> TxnKind.INTERNAL_TRANSFER
        }
    }
}
