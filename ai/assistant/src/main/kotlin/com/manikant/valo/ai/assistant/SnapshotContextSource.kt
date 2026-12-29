package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.CoreTerms
import com.manikant.valo.domain.tools.FilterTerm
import com.manikant.valo.domain.tools.MoneySnapshot
import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.TermResolver
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A question's context (PROJECT §8 job 2): the money snapshot, the examples [examples] picks for
 * the question ([EXAMPLES_PER_QUESTION] of them), its fuzzy terms resolved against [terms], and
 * the user's [notes] that share a word with it ([NoteRetrieval]).
 *
 * The snapshot is built once per ledger and kept until the ledger changes: a new ledger snapshot
 * (the pipeline makes a new one on every change), a new day, or new anchors, goals, names or
 * number style. Questions in between reuse it.
 */
class SnapshotContextSource(
    private val examples: ExampleSelector = ExampleSelector.fixed(TurnContextSource.BASIC_EXAMPLES),
    private val terms: TermSource = TermSource.CORE,
    private val notes: NoteSource = NoteSource.NONE,
) : TurnContextSource {

    private val lock = Mutex()
    private var built: Pair<ToolLedger, String>? = null
    private var resolver: Pair<List<FilterTerm>, TermResolver>? = null

    override suspend fun contextFor(question: String, ledger: ToolLedger): TurnContext = TurnContext(
        today = ledger.today,
        snapshot = snapshotFor(ledger),
        terms = resolver().resolve(question, ledger),
        examples = examples.select(question, EXAMPLES_PER_QUESTION),
        notes = NoteRetrieval.relevant(question, notes.notes()),
    )

    override suspend fun prepare(ledger: ToolLedger) {
        snapshotFor(ledger)
        // The payee names the terms are matched against are kept per ledger ([TermResolver]).
        resolver().prepare(ledger)
    }

    override suspend fun termsFor(question: String, ledger: ToolLedger): QuestionTerms =
        resolver().resolve(question, ledger)

    /** The resolver over the current terms, made again when they change (packs switched). */
    private suspend fun resolver(): TermResolver {
        val current = terms.terms()
        return lock.withLock {
            resolver?.takeIf { it.first == current }?.second
                ?: TermResolver(current).also { resolver = current to it }
        }
    }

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

    companion object {
        /** "Top-3 retrieved few-shot examples" (PROJECT §8). */
        const val EXAMPLES_PER_QUESTION = 3
    }
}

/** The fuzzy terms the chat resolves: the core's, plus the active region packs' (`:core:data`). */
fun interface TermSource {
    suspend fun terms(): List<FilterTerm>

    companion object {
        val CORE = TermSource { CoreTerms.ALL }
    }
}
