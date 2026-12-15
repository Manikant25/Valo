package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink

/**
 * Settles what each money movement means for the money map (PROJECT §6 rules): only money that
 * leaves the whole map is spending, so moves between the user's own instruments must be found
 * even when the parser called them purchases.
 *
 * In order:
 * 1. **Pairs** ([TransferMatcher]): both legs of an internal transfer, card bill payment,
 *    top-up or ATM withdrawal. What a pair teaches is remembered in the registry: the payee of a
 *    transfer is the user (name) or their UPI handle, the payee of a bill payment is that card's
 *    biller, so the next one is recognised even when its other leg never arrives.
 * 2. **Single legs**: own payees and payers, UPI Lite and wallet loads, ATM descriptors, biller
 *    IDs, a payee-less credit to a card (a bill payment) or to UPI Lite or a wallet (a top-up), a
 *    merchant credit to a card (a refund: cards don't earn income, except the bank's cashback),
 *    and fee, interest and EMI wording on a "purchase".
 * 3. **Links** ([LinkMatcher]): reversal → failed debit, refund → purchase. A credit that reads
 *    like income from a merchant the user recently paid, for no more than an open purchase, is a
 *    refund of it ([RefundEvidence]): UPI refunds to an account print like any other credit.
 *
 * Failed debits, reversals, fees, interest, EMIs and refunds are taken from the parser, which
 * reads them from the words ("FAILED", "UPI-REV", "refund"); structure only adds their links.
 */
class KindClassifier(private val registry: InstrumentRegistry, private val config: LedgerConfig = LedgerConfig()) {

    fun classify(candidates: List<TxnCandidate>): Classification {
        require(candidates.map { it.id }.toSet().size == candidates.size) { "candidate ids must be unique" }
        val ordered = candidates.sortedWith(CANDIDATE_ORDER)
        val kinds = LinkedHashMap<String, TxnKind>()
        val pairs = TransferMatcher(registry, config).match(ordered)
        pairs.forEach { pair ->
            kinds[pair.debit.id] = pair.kind
            kinds[pair.credit.id] = pair.kind
            learn(pair)
        }
        ordered.filter { it.id !in kinds }.forEach { kinds[it.id] = singleLeg(it) }
        val matcher = LinkMatcher(registry, config)
        val links = pairs.map { TxnLink(it.debit.id, it.credit.id, LinkType.TRANSFER_PAIR) } +
            matcher.reversals(ordered, kinds) +
            matcher.refunds(ordered, kinds)
        return Classification(kinds = ordered.associate { it.id to kinds.getValue(it.id) }, links = links)
    }

    private fun learn(pair: TransferPair) {
        val (debit, credit, kind) = pair
        val own = registry.ownParties
        when (kind) {
            TxnKind.INTERNAL_TRANSFER -> {
                (debit.counterparties + credit.counterparties).filterNot(Counterparty::isVpa).forEach(own::addOwnerName)
                debit.counterparties.filter(Counterparty::isVpa).forEach { vpa ->
                    val handle = registry.provided(InstrumentType.UPI_HANDLE, vpa)
                    registry.inferFundedBy(handle.id, credit.instrumentId)
                    own.recordPayee(vpa, credit.instrumentId)
                }
            }

            TxnKind.TOPUP -> {
                registry.inferFundedBy(credit.instrumentId, debit.instrumentId)
                debit.counterparties.forEach { own.recordPayee(it, credit.instrumentId) }
            }

            else -> debit.counterparties.forEach { own.recordPayee(it, credit.instrumentId) }
        }
    }

    private fun singleLeg(candidate: TxnCandidate): TxnKind = when {
        candidate.kindHint in TransferMatcher.NOT_TRANSFERS -> candidate.kindHint
        candidate.direction == Direction.DEBIT -> ownMoveOut(candidate) ?: chargeOrHint(candidate)
        else -> creditKind(candidate)
    }

    /**
     * The kind of a debit whose payee is one of the user's own instruments, or `null`. UPI IDs are
     * read first: `upilite@paykite` names the provider, "UPI Lite" doesn't.
     */
    private fun ownMoveOut(debit: TxnCandidate): TxnKind? =
        debit.counterparties.sortedByDescending(Counterparty::isVpa).firstNotNullOfOrNull { payee ->
            val own = registry.ownParties
            val topup = KindCues.topup(payee)
            when {
                own.instrumentFor(payee) != null -> TransferMatcher.kindInto(own.instrumentFor(payee)?.let(::typeOf))

                own.isOwner(payee) -> TxnKind.INTERNAL_TRANSFER

                topup != null -> {
                    val wallet = registry.provided(topup.type, topup.provider ?: UNNAMED_PROVIDER)
                    registry.inferFundedBy(wallet.id, debit.instrumentId)
                    TxnKind.TOPUP
                }

                KindCues.isAtm(payee) -> {
                    registry.provided(InstrumentType.CASH, InstrumentNames.CASH)
                    TxnKind.ATM_WITHDRAWAL
                }

                KindCues.isCardBill(payee) -> TxnKind.CARD_BILL_PAYMENT

                else -> providerOf(payee)?.let { TransferMatcher.kindInto(it.type) }
            }
        }

    private fun chargeOrHint(debit: TxnCandidate): TxnKind = when (debit.kindHint) {
        TxnKind.PURCHASE, TxnKind.INCOME -> debit.counterparties.firstNotNullOfOrNull(KindCues::charge)
            ?: TxnKind.PURCHASE

        else -> debit.kindHint
    }

    private fun creditKind(credit: TxnCandidate): TxnKind {
        val own = registry.ownParties
        val fromSelf = credit.counterparties.any { own.isOwner(it) || own.instrumentFor(it) != null }
        val payment = credit.counterparties.isEmpty() || fromSelf
        val generic = credit.kindHint == TxnKind.PURCHASE || credit.kindHint == TxnKind.INCOME
        val type = typeOf(credit.instrumentId)
        return when {
            credit.counterparties.any(KindCues::isCashback) -> TxnKind.INCOME
            type in TransferMatcher.LIABILITIES && payment -> TxnKind.CARD_BILL_PAYMENT
            type in TransferMatcher.LIABILITIES && generic -> TxnKind.REFUND
            type in TransferMatcher.PAYABLE && payment -> TxnKind.TOPUP
            fromSelf -> TxnKind.INTERNAL_TRANSFER
            generic -> interestOrIncome(credit)
            else -> credit.kindHint
        }
    }

    private fun interestOrIncome(credit: TxnCandidate): TxnKind =
        if (credit.counterparties.any { KindCues.charge(it) == TxnKind.INTEREST }) TxnKind.INTEREST else TxnKind.INCOME

    /** An own BNPL account, wallet or UPI Lite that [payee] names: "LaterLane", `laterlane.bill@laterlane`. */
    private fun providerOf(payee: String) = registry.instruments
        .filter { it.type in PAYABLE_PROVIDERS }
        .firstOrNull { instrument ->
            val provider = InstrumentNames.providerOf(instrument) ?: return@firstOrNull false
            val vpa = Counterparty.vpaParts(payee)
            if (vpa != null) provider in vpa.first.split('.', '-', '_') else Counterparty.compact(payee) == provider
        }

    private fun typeOf(instrumentId: String): InstrumentType? = registry.instrument(instrumentId)?.type

    private companion object {
        const val UNNAMED_PROVIDER = "upi"

        val PAYABLE_PROVIDERS = setOf(InstrumentType.BNPL, InstrumentType.WALLET, InstrumentType.UPI_LITE)
    }
}
