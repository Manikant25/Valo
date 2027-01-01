package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.domain.ledger.key
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Compares a reconciled ledger with the generator's ground truth, over the truth transactions
 * that at least one message or statement line describes (the rest, like cash spends, the ledger
 * can't know about: gaps are shown, never filled).
 */
class GoldenComparison(private val reconciled: FixtureLedger) {
    private val fixture = reconciled.fixture
    private val ledger = reconciled.ledger
    private val cycleIds = reconciled.cycleIds
    private val truth = fixture.transactions.associateBy { it.id }
    private val instruments = ledger.instruments.associateBy { it.id }

    /** Reconciled transaction id → the truth ids its sources describe. */
    private val truthOf: Map<String, Set<String>> = reconciled.truthOf

    /** Truth id → the reconciled transactions describing it. */
    private val reconciledOf: Map<String, Set<String>> = truthOf.entries
        .flatMap { (id, truthIds) -> truthIds.map { it to id } }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }

    /** Truth transactions at least one transaction message (or statement line) describes. */
    val observed: Set<String> = reconciled.observed

    /**
     * Partial refunds with several earlier purchases from the merchant that could each cover them:
     * no message names the order, so any of those purchases is a fair link (refund id → candidates).
     */
    private val ambiguousRefunds: Map<String, Set<String>> = fixture.transactions
        .filter { it.id in observed && it.kind == TxnKind.REFUND }
        .mapNotNull { refund ->
            val original = truth.getValue(refund.links.first { it.type == "REFUND_OF" }.to)
            val plausible = fixture.transactions.filter {
                it.id in observed && it.kind == TxnKind.PURCHASE && it.merchantKey == refund.merchantKey &&
                    it.instrumentId == refund.instrumentId && it.at < refund.at && it.amount >= refund.amount
            }.map { it.id }.toSet()
            (refund.id to plausible).takeIf { original.amount != refund.amount && plausible.size > 1 }
        }
        .toMap()

    /**
     * Refunds of a purchase that no message or statement line describes: a blind extractor reads
     * the refund as any credit ("credited … by UPI from BAZAARLY"), and without the purchase nothing
     * says otherwise, so income is as right as a refund. Left out of the monthly outflow on both sides.
     */
    private val orphanRefunds: Set<String> = fixture.transactions
        .filter { it.id in observed && it.kind == TxnKind.REFUND }
        .filter { refund -> refund.links.first { it.type == "REFUND_OF" }.to !in observed }
        .map { it.id }
        .toSet()

    private fun single(reconciledId: String): String? = truthOf[reconciledId]?.singleOrNull()

    fun mergeErrors(): List<String> {
        val wrongMerges = truthOf.filter { it.value.size != 1 }.map { "${it.key} merges truth ${it.value.sorted()}" }
        val splits = observed.filter { reconciledOf[it].orEmpty().size != 1 }
            .map { "truth $it split into ${reconciledOf[it]}" }
        return wrongMerges + splits
    }

    fun fieldErrors(): List<String> = ledger.transactions.mapNotNull { txn ->
        val expected = single(txn.id)?.let(truth::getValue) ?: return@mapNotNull null
        val instrument = truthInstrumentOf(instruments.getValue(txn.instrumentId))
        val problems = listOfNotNull(
            "kind ${txn.kind} != ${expected.kind}".takeIf {
                txn.kind != expected.kind && !(expected.id in orphanRefunds && txn.kind == TxnKind.INCOME)
            },
            "direction ${txn.direction}".takeIf { txn.direction != expected.direction },
            "amount ${txn.amount.minor} != ${expected.amount.minor}".takeIf { txn.amount != expected.amount },
            "instrument $instrument != ${expected.instrumentId}".takeIf {
                instrument != expected.instrumentId && instrument != expected.via
            },
        )
        problems.takeIf { it.isNotEmpty() }?.let { "${expected.id}/${txn.id}: ${it.joinToString("; ")}" }
    }

    /** Links among observed transactions (and cycles with a statement message), as comparable strings. */
    fun expectedLinks(): Set<String> = fixture.transactions.filter { it.id in observed }.flatMap { txn ->
        txn.links.mapNotNull { link ->
            when (link.type) {
                "TRANSFER_PAIR" -> link.to.takeIf { it in observed }?.let { pair(txn.id, it) }

                "REFUND_OF", "REVERSAL_OF" -> link.to.takeIf { it in observed && txn.id !in ambiguousRefunds }
                    ?.let { "${link.type} ${txn.id} -> $it" }

                "PAYS_CYCLE" -> link.to.takeIf {
                    it in cycleIds.values
                }?.let { "BILL_PAYMENT_FOR_CYCLE ${txn.id} -> $it" }

                else -> error("unknown truth link ${link.type}")
            }
        }
    }.toSet()

    fun actualLinks(): Set<String> = ledger.links.filterNot { isAmbiguousRefund(it) }.map { link ->
        val from = single(link.fromId) ?: "?${link.fromId}"
        when (link.linkType) {
            LinkType.TRANSFER_PAIR -> pair(from, single(link.toId) ?: "?${link.toId}")
            LinkType.BILL_PAYMENT_FOR_CYCLE -> "${link.linkType} $from -> ${cycleIds[link.toId] ?: "?${link.toId}"}"
            else -> "${link.linkType} $from -> ${single(link.toId) ?: "?${link.toId}"}"
        }
    }.toSet()

    /** Each ambiguous partial refund is linked to one of the purchases that could have been refunded. */
    fun ambiguousRefundErrors(): List<String> = ambiguousRefunds.mapNotNull { (refund, plausible) ->
        val targets = ledger.links.filter { isAmbiguousRefund(it) && single(it.fromId) == refund }
            .map { single(it.toId) }
        "partial refund $refund linked to $targets, expected one of ${plausible.sorted()}"
            .takeUnless { targets.size == 1 && targets.single() in plausible }
    }

    private fun isAmbiguousRefund(link: TxnLink) =
        link.linkType == LinkType.REFUND_OF && single(link.fromId) in ambiguousRefunds

    /**
     * Every discovered instrument is a real one of the same type, unconfirmed, funded as in the
     * truth (UPI Lite and wallets by the account that tops them up). A discovered UPI handle is the
     * payee of an internal transfer, funded by the account the transfer landed in.
     */
    fun instrumentErrors(): List<String> = ledger.instruments.mapNotNull { instrument ->
        val problems = when (instrument.type) {
            InstrumentType.UPI_HANDLE -> handleProblems(instrument)
            else -> instrumentProblems(instrument)
        }
        (problems + listOfNotNull("confirmed".takeIf { instrument.confirmedByUser }))
            .takeIf { it.isNotEmpty() }?.let { "${instrument.id}: ${it.joinToString("; ")}" }
    }

    private fun instrumentProblems(instrument: Instrument): List<String> {
        val truthId = truthInstrumentOf(instrument) ?: return listOf("not a truth instrument")
        val expected = fixture.instruments.first { it.id == truthId }
        val fundedBy = instrument.fundedBy?.let { truthInstrumentOf(instruments.getValue(it)) }
        return listOfNotNull(
            "type ${instrument.type} != ${expected.type}".takeIf { instrument.type != expected.type },
            "funded by $fundedBy != ${expected.fundedBy}".takeIf {
                expected.type in FUNDED_BY_TOPUP && fundedBy != expected.fundedBy
            },
        )
    }

    private fun handleProblems(handle: Instrument): List<String> {
        val transfer =
            fixture.transactions.firstOrNull { it.kind == TxnKind.INTERNAL_TRANSFER && it.vpa == handle.label }
                ?: return listOf("no internal transfer pays ${handle.label}")
        val landed = truth.getValue(transfer.links.first { it.type == "TRANSFER_PAIR" }.to).instrumentId
        val fundedBy = handle.fundedBy?.let { truthInstrumentOf(instruments.getValue(it)) }
        return listOfNotNull("funded by $fundedBy != $landed".takeIf { fundedBy != landed })
    }

    /** Cycles whose every payment was captured must show the same amount paid as the truth. */
    fun cycleErrors(): List<String> = ledger.cycles.mapNotNull { cycle ->
        val truthId = cycleIds[cycle.key] ?: return@mapNotNull "cycle ${cycle.key} has no truth"
        val expected = fixture.cycles.first { it.id == truthId }
        val payments = fixture.transactions.filter { txn ->
            txn.links.any { it.type == "PAYS_CYCLE" && it.to == truthId }
        }
        "$truthId paid ${cycle.paid.minor} != ${expected.paid.minor}"
            .takeIf { payments.all { it.id in observed } && cycle.paid != expected.paid }
    }

    /**
     * Money leaving the money map per month: purchases, fees, interest, EMIs and failed debits,
     * less refunds and reversals. Moves between own instruments never count.
     */
    fun outflowByMonth(): Pair<Map<String, Money>, Map<String, Money>> {
        val expected = fixture.transactions.filter { it.id in observed && it.id !in orphanRefunds }
            .map { Movement(it.at, it.kind, it.direction, it.amount) }
        val actual = ledger.transactions.filter { txn -> single(txn.id) !in orphanRefunds }
            .map { Movement(it.occurredAt, it.kind, it.direction, it.amount) }
        return monthly(expected) to monthly(actual)
    }

    /** Recognition of [kinds] over observed truth transactions of those kinds. */
    fun recognition(kinds: Set<TxnKind>): Pair<Int, Int> {
        val wanted = fixture.transactions.filter { it.id in observed && it.kind in kinds }
        val right = wanted.count { txn ->
            val ids = reconciledOf[txn.id].orEmpty()
            ids.size == 1 && ledger.transactions.first { it.id == ids.single() }.kind == txn.kind
        }
        return right to wanted.size
    }

    /** Truth transactions with several messages whose messages all landed in one transaction of their own. */
    fun duplicateMerging(): Pair<Int, Int> {
        val multi = fixture.messages.filter { it.isTransaction }.flatMap { it.ledgerIds }.groupingBy { it }.eachCount()
            .filter { it.value > 1 }.keys
        val merged = multi.count { id -> reconciledOf[id].orEmpty().singleOrNull()?.let(truthOf::get) == setOf(id) }
        return merged to multi.size
    }

    fun truthInstrumentOf(instrument: Instrument): String? = reconciled.truthInstrumentOf(instrument)

    private fun pair(a: String, b: String) = "TRANSFER_PAIR " + listOf(a, b).sorted().joinToString(" <-> ")

    private data class Movement(val at: Instant, val kind: TxnKind, val direction: Direction, val amount: Money)

    private fun monthly(movements: List<Movement>): Map<String, Money> = movements
        .mapNotNull { (at, kind, direction, amount) ->
            val signed = when {
                direction == Direction.DEBIT && kind in OUT -> amount
                direction == Direction.CREDIT && kind in BACK -> -amount
                else -> return@mapNotNull null
            }
            at.toLocalDateTime(IST).date.let { "${it.year}-${it.month.ordinal + 1}" } to signed
        }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, amounts) -> amounts.fold(Money.zero(Currency.INR)) { sum, amount -> sum + amount } }
        .toSortedMap()

    private companion object {
        val IST = TimeZone.of("Asia/Kolkata")
        val OUT = setOf(TxnKind.PURCHASE, TxnKind.EMI, TxnKind.FEE, TxnKind.INTEREST, TxnKind.FAILED)
        val BACK = setOf(TxnKind.REFUND, TxnKind.REVERSAL)
        val FUNDED_BY_TOPUP = setOf(InstrumentType.UPI_LITE, InstrumentType.WALLET)
    }
}
