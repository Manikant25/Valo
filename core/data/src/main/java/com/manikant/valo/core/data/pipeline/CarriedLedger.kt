package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.domain.ledger.InstrumentChoices
import com.manikant.valo.domain.ledger.key

/**
 * The stored ledger a real session started from, as one of its inputs: what a restore brought
 * over, or what earlier processes built. Its messages weren't kept, and some can't be read again
 * (SMS that isn't in this phone's inbox, a build without SMS access, messages waiting for the
 * model again), so a rebuild from the inputs alone would drop those transactions.
 *
 * Every rebuild keeps each carried transaction the fresh build doesn't reproduce, as it was: its
 * id, instrument, merchant, category, sources, links and card cycles. A carried transaction is
 * reproduced, and the fresh one wins, when one fresh transaction shares one of its sources (the
 * same message id or statement line id: ids are content hashes, so the same message on another
 * phone has the same id), shares its id, or is the same movement by reference number (same
 * instrument, amount, direction and reference); its sources the fresh build lacks move to the
 * fresh transaction. When the fresh build splits one carried transaction into several (the
 * message that tied a notification to a statement line is gone), the carried one stands for all
 * of them, so the money is there once. One whose message was read again and moved no money
 * (noise or a notice as the pipeline reads it now, or dismissed by the user) goes. The user's
 * instrument choices apply to what is kept.
 *
 * What is kept is stored with the ledger, so the next restart carries it again.
 */
internal object CarriedLedger {

    /** [fresh] with what [carried] holds that [fresh] doesn't reproduce; [fresh] itself when nothing is kept. */
    fun merge(
        fresh: LedgerView,
        carried: StoredLedger,
        choices: InstrumentChoices,
        notMoney: Set<String> = emptySet(),
    ): LedgerView = if (carried.transactions.isEmpty()) fresh else mergeWith(fresh, carried, choices, notMoney)

    private fun mergeWith(
        fresh: LedgerView,
        carried: StoredLedger,
        choices: InstrumentChoices,
        notMoney: Set<String>,
    ): LedgerView {
        val plan = plan(fresh, carried, choices, notMoney)
        val freshCycles = fresh.cycles.mapTo(HashSet()) { it.key }
        val cycles = carried.cycles.filter { it.key !in freshCycles }
        if (plan.kept.isEmpty() && plan.moved.isEmpty() && cycles.isEmpty()) return fresh
        val keptIds = plan.kept.mapTo(HashSet()) { it.id }
        val needed = plan.kept.mapTo(HashSet()) { it.instrumentId } + cycles.map { it.instrumentId }
        val kept = LedgerView(
            instruments = carried.instruments.filter { it.id in needed },
            transactions = plan.kept,
            sources = carried.sources.filter { it.transactionId in keptIds },
            links = carried.links.filter { it.fromId in keptIds || it.toId in keptIds },
            cycles = cycles,
            homeCurrency = fresh.homeCurrency,
            zone = fresh.zone,
        ).withChoices(choices)
        return combine(fresh.replacing(plan.replaced), kept, plan.moved, carried)
    }

    /**
     * What to do with each carried transaction: [kept] ones go into the ledger as they are; the
     * fresh transactions in [replaced] (fresh id → carried id) give way to the carried one they
     * split from; [moved] are sources of reproduced ones that the fresh build lacks, pointed at
     * the fresh transaction that reproduces them.
     */
    private class Plan(val kept: List<Transaction>, val replaced: Map<String, String>, val moved: List<TxnSource>)

    private fun plan(
        fresh: LedgerView,
        carried: StoredLedger,
        choices: InstrumentChoices,
        notMoney: Set<String>,
    ): Plan {
        val freshByRef = fresh.sources.associate { it.rawRef to it.transactionId }
        val freshIds = fresh.transactions.mapTo(HashSet()) { it.id }
        val freshByMovement = fresh.transactions.mapNotNull { txn -> txn.movement(choices)?.let { it to txn.id } }
            .toMap()
        val carriedSources = carried.sources.groupBy { it.transactionId }
        val twinsOf = carried.transactions.associate { txn ->
            txn.id to carriedSources[txn.id].orEmpty().mapNotNullTo(LinkedHashSet()) { freshByRef[it.rawRef] }
        }
        val claims = twinsOf.values.flatten().groupingBy { it }.eachCount()
        val kept = mutableListOf<Transaction>()
        val replaced = mutableMapOf<String, String>()
        val moved = mutableListOf<TxnSource>()
        carried.transactions.forEach { txn ->
            val sources = carriedSources[txn.id].orEmpty()
            val twins = twinsOf.getValue(txn.id)
            val twin = twins.firstOrNull { it == txn.id }
                ?: twins.firstOrNull()
                ?: txn.id.takeIf { it in freshIds }
                ?: txn.movement(choices)?.let(freshByMovement::get)
            val splits = twins.size > 1 && twins.all { claims[it] == 1 } && !choices.isNotMine(txn.instrumentId)
            when {
                splits -> {
                    kept += txn
                    twins.forEach { replaced[it] = txn.id }
                }

                twin != null -> sources.filter { it.rawRef !in freshByRef && it.rawRef !in notMoney }
                    .mapTo(moved) { it.copy(transactionId = twin) }

                // Read again, its message moved no money: noise, a notice, or the user said so.
                sources.any { it.rawRef in notMoney } -> Unit

                else -> kept += txn
            }
        }
        return Plan(kept, replaced, moved.distinctBy { it.rawRef })
    }

    /** This ledger without the [replaced] transactions; their sources, links and names go to the carried one. */
    private fun LedgerView.replacing(replaced: Map<String, String>): LedgerView {
        if (replaced.isEmpty()) return this
        fun id(id: String) = replaced[id] ?: id
        return copy(
            transactions = transactions.filterNot { it.id in replaced },
            sources = sources.map { it.copy(transactionId = id(it.transactionId)) },
            links = links.map { it.copy(fromId = id(it.fromId), toId = id(it.toId)) }
                .filter { it.fromId != it.toId }
                .distinct(),
            merchantNames = merchantNames - replaced.keys +
                replaced.entries.mapNotNull { (from, to) -> merchantNames[from]?.let { to to it } },
        )
    }

    /** [fresh] wins wherever both have the same instrument or card cycle. */
    private fun combine(
        fresh: LedgerView,
        kept: LedgerView,
        moved: List<TxnSource>,
        carried: StoredLedger,
    ): LedgerView {
        val freshInstruments = fresh.instruments.mapTo(HashSet()) { it.id }
        val freshCycles = fresh.cycles.mapTo(HashSet()) { it.key }
        val instruments = fresh.instruments + kept.instruments.filter { it.id !in freshInstruments }
        val present = instruments.mapTo(HashSet()) { it.id }
        // A choice made since can move a kept transaction to an instrument only the stored ledger still has.
        val missing = (kept.transactions.map { it.instrumentId } + kept.cycles.map { it.instrumentId })
            .filter { it !in present }
            .toSet()
        val allInstruments = instruments + carried.instruments.filter { it.id in missing }
        val transactions = if (kept.transactions.isEmpty()) {
            fresh.transactions
        } else {
            (fresh.transactions + kept.transactions).sortedBy { it.occurredAt }
        }
        val cycles = fresh.cycles + kept.cycles.filter { it.key !in freshCycles }
        val txnIds = transactions.mapTo(HashSet()) { it.id }
        val cycleKeys = cycles.mapTo(HashSet()) { it.key }
        val links = (fresh.links + kept.links).distinct()
            .filter { it.fromId in txnIds && (it.toId in txnIds || it.toId in cycleKeys) }
        return fresh.copy(
            instruments = allInstruments,
            transactions = transactions,
            // One transaction per message; never a source without its transaction.
            sources = (fresh.sources + moved + kept.sources).distinctBy { it.rawRef }.filter {
                it.transactionId in
                    txnIds
            },
            links = links,
            cycles = cycles,
            merchantNames = keptNames(fresh, kept.transactions) + fresh.merchantNames,
        )
    }

    /** Names for kept transactions whose merchant the fresh build also has: the resolver's name for it. */
    private fun keptNames(fresh: LedgerView, kept: List<Transaction>): Map<String, String> {
        val byMerchant = fresh.transactions.mapNotNull { txn ->
            val merchant = txn.merchantId ?: return@mapNotNull null
            fresh.merchantNames[txn.id]?.let { name -> (fresh.merchantAliases[merchant] ?: merchant) to name }
        }.toMap()
        return kept.mapNotNull { txn ->
            val merchant = txn.merchantId ?: return@mapNotNull null
            byMerchant[fresh.merchantAliases[merchant] ?: merchant]?.let { txn.id to it }
        }.toMap()
    }

    /** What makes two transactions one movement when both carry the bank's reference number. */
    private data class Movement(
        val instrumentId: String,
        val amount: Money,
        val direction: Direction,
        val refNo: String,
    )

    private fun Transaction.movement(choices: InstrumentChoices): Movement? =
        refNo?.takeIf { it.isNotBlank() }?.let { Movement(choices.canonicalId(instrumentId), amount, direction, it) }
}
