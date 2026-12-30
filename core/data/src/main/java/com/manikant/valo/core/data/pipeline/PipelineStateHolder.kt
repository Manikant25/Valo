package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.domain.ledger.InstrumentChoices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone

/** The repository's published [PipelineState], and the rebuild that writes the ledger and publishes it. */
@Suppress("TooManyFunctions") // One small function per change to the published state.
internal class PipelineStateHolder(private val store: LedgerStore, private val homeCurrency: HomeCurrencySource) {

    /** Restoring until the stored ledger has been read, so screens can tell "not read yet" from "empty". */
    private val mutableState = MutableStateFlow(PipelineState(activity = Activity(ActivityKind.RESTORING)))

    val state: StateFlow<PipelineState> = mutableState.asStateFlow()

    /** Downloaded reference rates: every ledger published converts with them ([LedgerView.referenceRates]). */
    @Volatile
    private var reference: FxRateSource = FxRateSource.NONE

    /** A loaded persona's own rates (the traveller's), used in place of [reference] while it is loaded. */
    @Volatile
    private var personaRates: FxRateSource? = null

    /** New reference rates: the ledger on show converts with them from now on. */
    fun useReference(rates: FxRateSource) {
        reference = rates
        mutableState.update { it.copy(ledger = it.ledger.referenced()) }
    }

    /**
     * A generator persona's rates, which its truth was billed at: the ledger converts with them
     * instead of the downloaded ones until [rates] is `null` again (the persona is left).
     */
    fun usePersonaRates(rates: FxRateSource?) {
        personaRates = rates
        mutableState.update { it.copy(ledger = it.ledger.referenced()) }
    }

    private fun LedgerView.referenced(): LedgerView {
        val rates = personaRates ?: reference
        return if (referenceRates === rates) this else copy(referenceRates = rates)
    }

    /**
     * The ledger on show, its days and months read in [zone] from now on: after the device's zone
     * changed. Nothing stored moves (see [com.manikant.valo.core.data.time.TimeZoneSource]).
     */
    fun rezone(zone: TimeZone) = mutableState.update { state ->
        if (state.ledger.zone == zone) state else state.copy(ledger = state.ledger.copy(zone = zone))
    }

    fun progress(kind: ActivityKind, count: Int) = mutableState.update { it.copy(activity = Activity(kind, count)) }

    fun idle() = mutableState.update { it.copy(activity = null) }

    /** Replaces the state; the model's counters carry over, as they count work done in this process. */
    fun reset(state: PipelineState = PipelineState()) {
        mutableState.update { current ->
            state.copy(ledger = state.ledger.referenced(), modelQueue = current.modelQueue.copy(waiting = 0))
        }
    }

    fun skipLive() = mutableState.update { it.copy(liveSkipped = it.liveSkipped + 1) }

    fun modelQueue(change: (ModelQueue) -> ModelQueue) =
        mutableState.update { it.copy(modelQueue = change(it.modelQueue)) }

    /** Rebuilds the ledger from [session]'s inputs, stores it whole and publishes it ([rebuildIf]). */
    suspend fun rebuild(session: PipelineSession) {
        rebuildIf(session) { true }
    }

    /**
     * Rebuilds the ledger from [session]'s inputs and, if [accept] takes it, stores it whole,
     * publishes it and returns it. The build runs before anything is stored: an input that makes
     * it fail (or that [accept] turns down) is never saved, so it can't break every later
     * rebuild. Then nothing is stored or published, the unsaved inputs stay unsaved, and this
     * returns `null` (or throws).
     */
    suspend fun rebuildIf(session: PipelineSession, accept: (BuiltLedger) -> Boolean): BuiltLedger? {
        progress(ActivityKind.REBUILDING, 0)
        // A generator persona is Indian data, in rupees whatever the device says.
        val home = if (session.fixture != null) PersonaFixtureReader.CURRENCY else homeCurrency.homeCurrency()
        val built = LedgerBuilder.build(session.inputs(), home)
        if (!accept(built)) return null
        // What the phone can't read again is stored with the ledger, so a restart rebuilds from it too.
        val (captures, statements) = session.takeUnsaved()
        store.saveLedgerInputs(LedgerInputJson.encode(captures, statements))
        store.replaceLedger(built.view.stored())
        publish(session, built)
        return built
    }

    /**
     * Applies [session]'s instrument choices to the ledger on show, stores it and publishes it:
     * for a restored ledger, whose messages weren't kept, so it can't be rebuilt.
     */
    suspend fun applyChoices(session: PipelineSession) {
        val current = state.value.ledger
        val view = current.withChoices(InstrumentChoices(session.choices))
        if (view != current) {
            store.replaceLedger(view.stored())
        }
        mutableState.update { it.copy(ledger = view.referenced()) }
        publish(session)
    }

    /**
     * Applies [session]'s tags to the ledger on show, stores it and publishes it: for a restored
     * ledger, whose messages weren't kept, so it can't be rebuilt.
     */
    suspend fun applyTags(session: PipelineSession) {
        val current = state.value.ledger
        val view = current.withTags(session.rules)
        if (view != current) {
            store.replaceLedger(view.stored())
        }
        mutableState.update { it.copy(ledger = view.referenced()) }
        publish(session)
    }

    /** Publishes [session]'s messages and review queue, with [built] when the ledger changed. */
    fun publish(session: PipelineSession, built: BuiltLedger? = null) = mutableState.update { current ->
        current.copy(
            messages = session.traces(),
            ledger = built?.view?.referenced() ?: current.ledger,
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
