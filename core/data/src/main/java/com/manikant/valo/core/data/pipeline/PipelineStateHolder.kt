package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.data.profile.OwnerNameSource
import com.manikant.valo.core.data.profile.OwnerNames
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.domain.ledger.InstrumentChoices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone

/** The repository's published [PipelineState], and the rebuild that writes the ledger and publishes it. */
@Suppress("TooManyFunctions") // One small function per change to the published state.
internal class PipelineStateHolder(
    private val store: LedgerStore,
    private val homeCurrency: HomeCurrencySource,
    /** The user's own names; a generator persona's ledger never reads them (it isn't the user's). */
    private val ownerNames: OwnerNameSource = OwnerNameSource.NONE,
) {

    /** Restoring until the stored ledger has been read, so screens can tell "not read yet" from "empty". */
    private val mutableState = MutableStateFlow(PipelineState(activity = Activity(ActivityKind.RESTORING)))

    val state: StateFlow<PipelineState> = mutableState.asStateFlow()

    /**
     * The ledger as built and stored, before the user's transaction edits: what rebuilds, choices
     * and tags change. The state shows it with [edits] applied ([TransactionEdits]).
     */
    @Volatile
    private var raw: LedgerView = LedgerView.EMPTY

    /** What the user changed about transactions; read from the database at restore. */
    @Volatile
    var edits: List<TransactionEdit> = emptyList()
        private set

    /** [view] as the state shows it: with the user's edits, converting with the current rates. */
    private fun shown(view: LedgerView): LedgerView = TransactionEdits.apply(view, edits).referenced()

    /** Publishes [view] (as built and stored) with the user's edits on it. */
    private fun PipelineState.showing(view: LedgerView): PipelineState {
        raw = view
        return copy(
            ledger = shown(view),
            transactionEdits = edits,
            excludedTransactions = TransactionEdits.excluded(view, edits),
        )
    }

    /** New [edits] (saved by the caller): the ledger on show follows at once; nothing is rebuilt. */
    fun applyEdits(edits: List<TransactionEdit>) {
        this.edits = edits
        mutableState.update { it.showing(raw) }
    }

    /** Downloaded reference rates: every ledger published converts with them ([LedgerView.referenceRates]). */
    @Volatile
    private var reference: FxRateSource = FxRateSource.NONE

    /** Rates the user set ("Set a rate"): every ledger published converts with them. */
    @Volatile
    private var manual: List<FxRate> = emptyList()

    /** The rates the user set, read from the database: the ledger on show converts with them at once. */
    fun useManualRates(rates: List<FxRate>) {
        manual = rates
        mutableState.update { it.showing(raw) }
    }

    /** A loaded persona's own rates (the traveller's), used in place of [reference] while it is loaded. */
    @Volatile
    private var personaRates: FxRateSource? = null

    /** New reference rates: the ledger on show converts with them from now on. */
    fun useReference(rates: FxRateSource) {
        reference = rates
        mutableState.update { it.showing(raw) }
    }

    /**
     * A generator persona's rates, which its truth was billed at: the ledger converts with them
     * instead of the downloaded ones until [rates] is `null` again (the persona is left).
     */
    fun usePersonaRates(rates: FxRateSource?) {
        personaRates = rates
        mutableState.update { it.showing(raw) }
    }

    private fun LedgerView.referenced(): LedgerView {
        val rates = personaRates ?: reference
        return if (referenceRates === rates &&
            manualRates == manual
        ) {
            this
        } else {
            copy(referenceRates = rates, manualRates = manual)
        }
    }

    /**
     * The ledger on show, its days and months read in [zone] from now on: after the device's zone
     * changed. Nothing stored moves (see [com.manikant.valo.core.data.time.TimeZoneSource]).
     */
    fun rezone(zone: TimeZone) = mutableState.update { state ->
        if (raw.zone == zone) state else state.showing(raw.copy(zone = zone))
    }

    fun progress(kind: ActivityKind, count: Int) = mutableState.update { it.copy(activity = Activity(kind, count)) }

    fun idle() = mutableState.update { it.copy(activity = null) }

    /**
     * Replaces the state, its ledger shown with [edits] (none after a clear); the model's counters
     * carry over, as they count work done in this process.
     */
    fun reset(state: PipelineState = PipelineState(), edits: List<TransactionEdit> = emptyList()) {
        this.edits = edits
        mutableState.update { current ->
            state.copy(modelQueue = current.modelQueue.copy(waiting = 0)).showing(state.ledger)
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
        val owners = if (session.fixture != null) OwnerNames.NONE else ownerNames.current()
        val built = LedgerBuilder.build(session.inputs(owners), home)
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
        val current = raw
        val view = current.withChoices(InstrumentChoices(session.choices))
        if (view != current) {
            store.replaceLedger(view.stored())
        }
        mutableState.update { it.showing(view) }
        publish(session)
    }

    /**
     * Applies [session]'s tags to the ledger on show, stores it and publishes it: for a restored
     * ledger, whose messages weren't kept, so it can't be rebuilt.
     */
    suspend fun applyTags(session: PipelineSession) {
        val current = raw
        val view = current.withTags(session.rules)
        if (view != current) {
            store.replaceLedger(view.stored())
        }
        mutableState.update { it.showing(view) }
        publish(session)
    }

    /** Publishes [session]'s messages and review queue, with [built] when the ledger changed. */
    fun publish(session: PipelineSession, built: BuiltLedger? = null) = mutableState.update { current ->
        (if (built == null) current else current.showing(built.view)).copy(
            messages = session.traces(),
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
