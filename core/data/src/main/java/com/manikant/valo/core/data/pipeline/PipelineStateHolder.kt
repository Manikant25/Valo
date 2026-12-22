package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.domain.ledger.InstrumentChoices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The repository's published [PipelineState], and the rebuild that writes the ledger and publishes it. */
internal class PipelineStateHolder(private val store: LedgerStore, private val homeCurrency: HomeCurrencySource) {

    /** Restoring until the stored ledger has been read, so screens can tell "not read yet" from "empty". */
    private val mutableState = MutableStateFlow(PipelineState(activity = Activity(ActivityKind.RESTORING)))

    val state: StateFlow<PipelineState> = mutableState.asStateFlow()

    fun progress(kind: ActivityKind, count: Int) = mutableState.update { it.copy(activity = Activity(kind, count)) }

    fun idle() = mutableState.update { it.copy(activity = null) }

    /** Replaces the state; the model's counters carry over, as they count work done in this process. */
    fun reset(state: PipelineState = PipelineState()) {
        mutableState.update { current -> state.copy(modelQueue = current.modelQueue.copy(waiting = 0)) }
    }

    fun skipLive() = mutableState.update { it.copy(liveSkipped = it.liveSkipped + 1) }

    fun modelQueue(change: (ModelQueue) -> ModelQueue) =
        mutableState.update { it.copy(modelQueue = change(it.modelQueue)) }

    /** Rebuilds the ledger from [session]'s inputs, stores it whole and publishes it. */
    suspend fun rebuild(session: PipelineSession) {
        progress(ActivityKind.REBUILDING, 0)
        // What the phone can't read again is stored first, so a restart rebuilds from it too.
        val (captures, statements) = session.takeUnsaved()
        store.saveLedgerInputs(LedgerInputJson.encode(captures, statements))
        // A generator persona is Indian data, in rupees whatever the device says.
        val home = if (session.fixture != null) PersonaFixtureReader.CURRENCY else homeCurrency.homeCurrency()
        val built = LedgerBuilder.build(session.inputs(), home)
        val view = built.view
        store.replaceLedger(StoredLedger(view.instruments, view.transactions, view.sources, view.links, view.cycles))
        publish(session, built)
    }

    /**
     * Applies [session]'s instrument choices to the ledger on show, stores it and publishes it:
     * for a restored ledger, whose messages weren't kept, so it can't be rebuilt.
     */
    suspend fun applyChoices(session: PipelineSession) {
        val current = state.value.ledger
        val view = current.withChoices(InstrumentChoices(session.choices))
        if (view != current) {
            store.replaceLedger(
                StoredLedger(view.instruments, view.transactions, view.sources, view.links, view.cycles),
            )
        }
        mutableState.update { it.copy(ledger = view) }
        publish(session)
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
            regions = session.regions,
            restored = session.kind == SessionKind.RESTORED,
            liveSkipped = if (session.kind == SessionKind.FIXTURE) current.liveSkipped else 0,
            instrumentChoices = session.choices,
        )
    }
}
