package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.MoneySnapshot
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A question's context with the money snapshot (PROJECT §8 job 2, part 2) and [examples].
 *
 * The snapshot is built once per ledger and kept until the ledger changes: a new ledger snapshot
 * (the pipeline makes a new one on every change), a new day, or new anchors, goals, names or
 * number style. Questions in between reuse it.
 */
class SnapshotContextSource(private val examples: List<FewShotExample> = TurnContextSource.BASIC_EXAMPLES) :
    TurnContextSource {

    private val lock = Mutex()
    private var built: Pair<ToolLedger, String>? = null

    override suspend fun contextFor(question: String, ledger: ToolLedger): TurnContext =
        TurnContext(today = ledger.today, snapshot = snapshotFor(ledger), examples = examples)

    private suspend fun snapshotFor(ledger: ToolLedger): String = lock.withLock {
        built?.takeIf { (last, _) -> sameLedger(last, ledger) }?.second
            ?: MoneySnapshot(ledger).text().also { built = ledger to it }
    }

    /**
     * Whether [a] and [b] give the same snapshot. The ledger snapshot is compared by identity: the
     * pipeline replaces it on every change, and comparing every transaction would cost more than
     * the snapshot saves.
     */
    private fun sameLedger(a: ToolLedger, b: ToolLedger): Boolean =
        a.snapshot === b.snapshot && a.copy(snapshot = b.snapshot) == b
}
