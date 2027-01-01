package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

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
 * 2. **Single legs**: own payees and payers (the user's name as the bank printed it, learned
 *    before any single leg is read: [learnFrom]), UPI Lite and wallet loads, ATM descriptors, biller
 *    IDs, a payment to a bill-pay app of exactly what one open card bill asks (its total or
 *    minimum due, between the statement and a few days past the due date), a payee-less credit
 *    to a card (a bill payment) or to UPI Lite or a wallet (a top-up), a merchant credit to a
 *    card (a refund: cards don't earn income, except the bank's cashback), fee, interest and
 *    EMI wording on a "purchase", and a payee that takes money into investments or pays it back
 *    ([KindCues.isInvestment]; #294).
 * 3. **Links** ([LinkMatcher]): reversal → failed debit, refund → purchase. A credit that reads
 *    like income from a merchant the user recently paid, for no more than an open purchase, is a
 *    refund of it ([RefundEvidence]): UPI refunds to an account print like any other credit.
 *
 * Failed debits, reversals, fees, interest, EMIs and refunds are taken from the parser, which
 * reads them from the words ("FAILED", "UPI-REV", "refund"); structure only adds their links.
 * A "card bill payment" the parser read on a debit that can't be one is a purchase first
 * ([checkedHint]).
 */
class KindClassifier(private val registry: InstrumentRegistry, private val config: LedgerConfig = LedgerConfig()) {

    /** [cycles] are the card and BNPL bills known so far, with the user's instrument ids. */
    fun classify(candidates: List<TxnCandidate>, cycles: List<CardCycle> = emptyList()): Classification {
        require(candidates.map { it.id }.toSet().size == candidates.size) { "candidate ids must be unique" }
        val ordered = candidates.map(::checkedHint).sortedWith(CANDIDATE_ORDER)
        val kinds = LinkedHashMap<String, TxnKind>()
        val pairs = TransferMatcher(registry, config).match(ordered)
        pairs.forEach { pair ->
            kinds[pair.debit.id] = pair.kind
            kinds[pair.credit.id] = pair.kind
            learn(pair)
        }
        val singles = ordered.filter { it.id !in kinds }
        registry.ownParties.learnFrom(ordered, singles)
        singles.forEach { kinds[it.id] = singleLeg(it, cycles) }
        val matcher = LinkMatcher(registry, config)
        val links = pairs.map { TxnLink(it.debit.id, it.credit.id, LinkType.TRANSFER_PAIR) } +
            matcher.reversals(ordered, kinds) +
            matcher.refunds(ordered, kinds)
        return Classification(kinds = ordered.associate { it.id to kinds.getValue(it.id) }, links = links)
    }

    /**
     * A "card bill payment" hint on a debit that can't be one becomes a purchase (#243 QA-07):
     * - a debit on a card or BNPL account itself: paying the bill credits the card, so the card's
     *   own debit is a charge, whatever the parser called it;
     * - the model's hint on a debit with a payee that names no card bill, bill-pay app or own
     *   instrument ("Card ending 4417" names one): "spent on your card at Corner Cafe" is a purchase
     *   at Corner Cafe. Without a payee the hint stays: an account's "paid towards your card" often
     *   prints none.
     */
    private fun checkedHint(candidate: TxnCandidate): TxnCandidate {
        if (candidate.direction != Direction.DEBIT || candidate.kindHint != TxnKind.CARD_BILL_PAYMENT) return candidate
        val onCard = typeOf(candidate.instrumentId) in TransferMatcher.LIABILITIES
        val payees = candidate.counterparties
        val shopPayee = candidate.hintByModel && payees.isNotEmpty() && payees.none { payee ->
            KindCues.isCardBill(payee) || KindCues.namesCard(payee) ||
                KindCues.isBillPayApp(payee, registry.regions) ||
                registry.ownParties.instrumentFor(payee) != null || registry.ownParties.isOwner(payee)
        }
        return if (onCard || shopPayee) candidate.copy(kindHint = TxnKind.PURCHASE) else candidate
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

    private fun singleLeg(candidate: TxnCandidate, cycles: List<CardCycle>): TxnKind = when {
        candidate.kindHint in TransferMatcher.NOT_TRANSFERS -> candidate.kindHint

        candidate.direction == Direction.DEBIT ->
            ownMoveOut(candidate) ?: billPayAppForOpenBill(candidate, cycles) ?: chargeOrHint(candidate)

        else -> creditKind(candidate)
    }

    /**
     * A payment to a bill-pay app whose card credit never arrived (the card's bank sends no
     * payment alert, or it wasn't read) is still a bill payment when it is exactly what one open
     * bill asks: its total or minimum due, paid between the statement and
     * [LedgerConfig.cycleGraceDays] after the due date. The app takes other payments too, so any
     * other amount stays a purchase.
     */
    private fun billPayAppForOpenBill(debit: TxnCandidate, cycles: List<CardCycle>): TxnKind? {
        val toApp = typeOf(debit.instrumentId) !in TransferMatcher.PAYABLE &&
            debit.counterparties.any { KindCues.isBillPayApp(it, registry.regions) }
        if (!toApp) return null
        val day = debit.occurredAt.toLocalDateTime(config.zone).date
        val open = cycles.filter { cycle ->
            day >= cycle.statementDate &&
                day <= cycle.dueDate.plus(DatePeriod(days = config.cycleGraceDays)) &&
                (debit.amount == cycle.totalDue || debit.amount == cycle.minDue)
        }
        return if (open.size == 1) TxnKind.CARD_BILL_PAYMENT else null
    }

    /**
     * The kind of a debit whose payee is one of the user's own instruments, or `null`. UPI IDs are
     * read first: `upilite@paykite` names the provider, "UPI Lite" doesn't.
     */
    private fun ownMoveOut(debit: TxnCandidate): TxnKind? =
        debit.counterparties.sortedByDescending(Counterparty::isVpa).firstNotNullOfOrNull { payee ->
            val own = registry.ownParties
            val topup = KindCues.topup(payee, registry.regions)
            when {
                own.instrumentFor(payee) != null -> TransferMatcher.kindInto(own.instrumentFor(payee)?.let(::typeOf))

                own.isSelf(payee) -> TxnKind.INTERNAL_TRANSFER

                topup != null -> {
                    val wallet = registry.provided(topup.type, topup.provider)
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
            ?: TxnKind.INVESTMENT.takeIf { debit.counterparties.any { KindCues.isInvestment(it, registry.regions) } }
            ?: TxnKind.PURCHASE

        else -> debit.kindHint
    }

    private fun creditKind(credit: TxnCandidate): TxnKind {
        val own = registry.ownParties
        val fromSelf = credit.counterparties.any { own.isSelf(it) || own.instrumentFor(it) != null }
        val payment = credit.counterparties.isEmpty() || fromSelf
        val generic = credit.kindHint == TxnKind.PURCHASE || credit.kindHint == TxnKind.INCOME
        val type = typeOf(credit.instrumentId)
        return when {
            credit.counterparties.any(KindCues::isCashback) -> TxnKind.INCOME
            type in TransferMatcher.LIABILITIES && payment -> TxnKind.CARD_BILL_PAYMENT
            type in TransferMatcher.LIABILITIES && generic -> TxnKind.REFUND
            type in TransferMatcher.PAYABLE && payment -> TxnKind.TOPUP
            fromSelf -> TxnKind.INTERNAL_TRANSFER
            generic -> fromWords(credit)
            else -> credit.kindHint
        }
    }

    /**
     * A plain credit's kind from its payer's words: interest, money back from an investment (a
     * fund's redemption, but not its dividend, which is earned), else income.
     */
    private fun fromWords(credit: TxnCandidate): TxnKind {
        val payers = credit.counterparties
        val invested = payers.any { KindCues.isInvestment(it, registry.regions) } && payers.none(KindCues::isIncome)
        return when {
            payers.any { KindCues.charge(it) == TxnKind.INTEREST } -> TxnKind.INTEREST
            invested -> TxnKind.INVESTMENT
            else -> TxnKind.INCOME
        }
    }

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
        val PAYABLE_PROVIDERS = setOf(InstrumentType.BNPL, InstrumentType.WALLET, InstrumentType.UPI_LITE)
    }
}
