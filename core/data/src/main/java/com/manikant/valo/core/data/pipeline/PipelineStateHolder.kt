package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.database.StoredLedger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The repository's published [PipelineState], and the rebuild that writes the ledger and publishes it. */
internal class PipelineStateHolder(private val store: LedgerStore) {

    /** Restoring until the stored ledger has been read, so screens can tell "not read yet" from "empty". */
    private val mutableState = MutableStateFlow(PipelineState(activity = Activity(ActivityKind.RESTORING)))

    val state: StateFlow<PipelineState> = mutableState.asStateFlow()

    fun progress(kind: ActivityKind, count: Int) = mutableState.update { it.copy(activity = Activity(kind, count)) }

    fun idle() = mutableState.update { it.copy(activity = null) }

    /** The restore is over, whether or not it read anything. */
    fun restoreFinished() = mutableState.update {
        if (it.activity?.kind == ActivityKind.RESTORING) it.copy(activity = null) else it
    }

    fun reset(state: PipelineState = PipelineState()) {
        mutableState.value = state
    }

    fun skipLive() = mutableState.update { it.copy(liveSkipped = it.liveSkipped + 1) }

    /** Rebuilds the ledger from [session]'s inputs, stores it whole and publishes it. */
    suspend fun rebuild(session: PipelineSession) {
        progress(ActivityKind.REBUILDING, 0)
        val built = LedgerBuilder.build(session.inputs())
        val view = built.view
        store.replaceLedger(StoredLedger(view.instruments, view.transactions, view.sources, view.links, view.cycles))
        publish(session, built)
    }

    /** Publishes [session]'s messages and review queue, with [built] when the ledger changed. */
    fun publish(session: PipelineSession, built: BuiltLedger? = null) = mutableState.update { current ->
        current.copy(
            messages = session.traces(),
            ledger = built?.view ?: current.ledger,
            reviewQueue = session.reviewQueue(),
            statements = built?.statements ?: current.statements,
            owedAnchors = built?.owedAnchors ?: current.owedAnchors,
            fixture = session.fixture,
            restored = session.kind == SessionKind.RESTORED,
            liveSkipped = if (session.kind == SessionKind.FIXTURE) current.liveSkipped else 0,
        )
    }
}
