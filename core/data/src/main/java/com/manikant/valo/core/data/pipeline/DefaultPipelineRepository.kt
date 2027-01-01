package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.fixture.PersonaCut
import com.manikant.valo.core.data.fixture.PersonaFixture
import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.ModelRunOutcome
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.ModelWorkRequest
import com.manikant.valo.core.data.llm.ModelWorkScheduler
import com.manikant.valo.core.data.llm.ModelWorkState
import com.manikant.valo.core.data.llm.NoExtractionModel
import com.manikant.valo.core.data.llm.NoModelWorkScheduler
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.data.money.LocaleHomeCurrency
import com.manikant.valo.core.data.profile.OwnerNameSource
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.core.data.statement.StatementReader
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.core.database.InMemoryModelAnswerStore
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.database.ModelAnswerStore
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.TransactionSource
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.core.model.fx.FxRateTable
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.merchant.MerchantTags
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * [PipelineRepository] over the real pieces: [com.manikant.valo.domain.ingest.IngestPipeline] →
 * [com.manikant.valo.domain.ledger.Reconciler] → [com.manikant.valo.domain.ledger.merchant.MerchantResolver],
 * stored through [LedgerStore] and read by the engines.
 *
 * - **In memory:** the messages and their traces. Raw text is never stored (PROJECT §6).
 * - **Stored:** the ledger (rewritten whole after every rebuild), learned templates, rules, and
 *   the inputs the phone can't read again: captured notifications, without their text, and
 *   imported statements ([LedgerInputJson]).
 * - **After a restart** the stored ledger is shown as it was ([PipelineState.restored]), then
 *   caught up: the SMS inbox is read again where there is access, the stored inputs are added,
 *   and the ledger is rebuilt, so what arrived meanwhile is in it and every new message updates
 *   it. The stored ledger is an input of that rebuild and every later one ([CarriedLedger]): what
 *   this phone can't read again (a restore from another phone, a deleted SMS) is kept, never
 *   dropped. A stored generator persona is read again from its fixtures, up to the new today.
 * - **Live capture** starts with the repository: notifications (and SMS in the full build) are
 *   collected from the start and processed, after the catch-up, as they arrive, unless a
 *   generator persona is loaded.
 *
 * Every change runs under one lock, on [workDispatcher]. Nothing is logged.
 */
@Suppress("TooManyFunctions") // One override per repository operation, plus the restore and live-capture paths.
internal class DefaultPipelineRepository(
    private val store: LedgerStore,
    private val sources: List<TransactionSource>,
    fixtureFiles: FixtureFiles,
    private val statementReader: StatementReader,
    private val scope: CoroutineScope,
    private val workDispatcher: CoroutineDispatcher,
    private val model: ExtractionModelHost = ExtractionModelHost(NoExtractionModel, { null }, workDispatcher),
    private val answers: ModelAnswerStore = InMemoryModelAnswerStore(),
    private val modelWorkScheduler: ModelWorkScheduler = NoModelWorkScheduler,
    private val nanoTime: () -> Long = System::nanoTime,
    private val homeCurrency: HomeCurrencySource = LocaleHomeCurrency(),
    /** The packs real messages are read with: the user's choice, else the phone's region. */
    private val regions: RegionPackSource = RegionPackSource.NONE,
    /** The packs the generator's personas were written for: personas are read with these, whatever is active. */
    private val fixtureRegions: ActiveRegions = ActiveRegions.NONE,
    /** Closed by a restore, so nothing here writes over the restored data before the restart. */
    private val gate: PipelineGate = PipelineGate(),
    /** Where live messages wait, sealed, until the ledger opens, so a process that dies first loses none. */
    private val captureQueue: CaptureQueue = NoCaptureQueue,
    /** Each time the user unlocks the phone: a restore waiting for the database tries again at once. */
    private val unlocks: Flow<Unit> = emptyFlow(),
    /** Downloaded reference rates (daily exchange rates, when the user turned them on), and each update. */
    private val referenceRates: Flow<FxRateSource> = emptyFlow(),
    /**
     * The zone the ledger's days and months are read in: the device's in the app ([DeviceTimeZone]),
     * a fixed one in tests. Generator personas keep India's.
     */
    private val zones: TimeZoneSource = TimeZoneSource.UTC,
    /**
     * The device's clock: a generator persona is loaded up to now, the device's today (QA-42).
     * `null` loads every persona's whole year, as the tests that check it against its truth do.
     */
    private val clock: Clock? = null,
    /** The user's own names, so transfers to their accounts at banks Valo doesn't read aren't spending (#294). */
    private val ownerNames: OwnerNameSource = OwnerNameSource.NONE,
) : PipelineRepository {

    private val fixtures = PersonaFixtureReader(fixtureFiles, fixtureRegions)
    private val lock = gate.lock
    private val ready = CompletableDeferred<Unit>()
    private var session =
        PipelineSession(
            SessionKind.EMPTY,
            emptyList(),
            emptyList(),
            ActiveRegions.NONE,
            LedgerView.EMPTY.homeCurrency,
            TimeZoneSource.fixed(LedgerView.EMPTY.zone),
        )
    private val holder = PipelineStateHolder(store, homeCurrency, ownerNames)

    /** Whether the restored ledger is a generator persona's, which a restart leaves alone. */
    private var restoredFixture = false

    /** The persona the restored ledger came from, read again by [catchUp]; `null` if unknown or gone. */
    private var restoredPersona: PersonaChoice? = null

    private val statements =
        StatementImports(statementReader, store, holder, { session }, ::startRealSession, homeCurrency::homeCurrency)

    private val modelRunner =
        PipelineModelRunner(
            gate,
            holder,
            model,
            answers,
            workDispatcher,
            nanoTime,
            oldest = { clock?.now()?.minus(PipelineModelRunner.MAX_AGE) },
        ) { session }

    override val state: StateFlow<PipelineState> = holder.state

    override val modelStatus: StateFlow<ModelStatus> = model.status

    override val modelWork: Flow<ModelWorkState> = modelWorkScheduler.state

    override val personas: List<String> by lazy { fixtures.available() }

    override val pdfImportSupported: Boolean get() = statementReader.pdfSupported

    /** Live messages, collected from the start and processed once the restore is done. */
    private val arrived = Channel<RawMessage>(Channel.UNLIMITED)

    /** Guards [queueing]: a message is either in [captureQueue] or in [arrived], never both. */
    private val queueLock = Mutex()

    /**
     * Until the restore is done, live messages wait in [captureQueue] (in memory if it can't take
     * them). So they do while the [gate] is closed (a backup was restored), for the next start.
     */
    private var queueing = true

    /** One pass over [captureQueue] at a time, so no waiting message is processed twice. */
    private val drainLock = Mutex()

    init {
        scope.launch(workDispatcher) {
            sources.forEach { source -> launch { source.live().collect { onArrived(it) } } }
            restore()
            ready.complete(Unit)
            // Read once the database is open; a failure leaves the ledger without them, never stopped.
            launch { referenceRates.catch { }.collect { holder.useReference(it) } }
            // The user travelled or changed the zone: days and months follow it from now on.
            launch { zones.changes.collect { rezone() } }
            // A new profile name or an answer about a payee: transfers to the user's own accounts follow it.
            launch { ownerNames.names.drop(1).collect { onOwnerNamesChanged() } }
            model.refresh()
            catchUp()
            processQueued()
            // What couldn't be read yet (the ledger opened while the phone was locked) goes at the next unlock.
            launch { unlocks.collect { processQueued() } }
            for (message in arrived) onLive(message)
        }
    }

    /**
     * Reads the ledger on show in the zone in use now, without rebuilding it: stored instants stay
     * as they are, and only how they fall into days and months changes ([TimeZoneSource]). A
     * generator persona keeps India's zone.
     */
    private suspend fun rezone() = lock.withLock {
        if (session.kind != SessionKind.FIXTURE && !restoredFixture) holder.rezone(session.zone())
    }

    /** Only a real ledger reads the user's names, and only one with its messages can be rebuilt. */
    private suspend fun onOwnerNamesChanged() = change(ActivityKind.REBUILDING) {
        if (session.kind == SessionKind.REAL) holder.rebuild(session)
    }

    private suspend fun onArrived(message: RawMessage) {
        val queued = queueLock.withLock { (queueing || gate.isPaused) && captureQueue.add(message) }
        if (!queued) arrived.send(message)
    }

    /**
     * What waited for the ledger, this process's and any an earlier process left (it died before
     * the phone was unlocked), processed after the catch-up and ingested into the session like a
     * live message that is stored at once ([onLive] with `queued`). Each leaves the queue once
     * processed; one that can't be read yet (the phone locked again) stays for the next unlock or
     * start. While the [gate] is closed (a backup was restored) nothing is processed: everything
     * stays queued for the restart, which reads the restored data.
     */
    private suspend fun processQueued() = drainLock.withLock {
        if (gate.isPaused) return@withLock
        val waiting = queueLock.withLock {
            queueing = false
            captureQueue.waiting()
        }
        for (queued in waiting) {
            if (gate.isPaused) break
            onLive(queued.message, queued = true)
            captureQueue.remove(queued)
        }
    }

    /**
     * After a restart: the stored ledger, and what the user taught. The process may have been
     * started by the notification listener (a crash restart, boot, being revived), with no splash
     * to unlock the database first, so the restore opens it itself. Until it has read the ledger,
     * the state stays [ActivityKind.RESTORING] and nothing else runs: a database that can't be
     * read yet is retried, never shown as an empty ledger or rebuilt from live messages alone.
     * On Android 15 and later that includes a phone that is still locked (#192): the retry backs
     * off, and the user's unlock ([unlocks]) wakes it at once.
     */
    @Suppress("TooGenericExceptionCaught") // Any error opening the database (Keystore, SQLCipher) means "not yet".
    private suspend fun restore() {
        var retryIn = RESTORE_RETRY_FIRST
        var restored = false
        while (!restored) {
            restored = try {
                lock.withLock {
                    store.open()
                    val stored = store.loadLedger()
                    val kind = if (stored.transactions.isEmpty()) SessionKind.EMPTY else SessionKind.RESTORED
                    val choices = store.instrumentChoices()
                    val marker = store.ledgerInputs().firstOrNull { it.kind == LedgerInputJson.FIXTURE }
                    restoredFixture = marker != null
                    restoredPersona = marker?.let(LedgerInputJson::persona)?.takeIf { it.persona in personas }
                    val home = homeCurrency.homeCurrency()
                    val rules = store.rules()
                    val active = regions.activeRegions()
                    session = PipelineSession(
                        kind,
                        store.learnedTemplates(),
                        rules,
                        active,
                        home,
                        zones,
                        choices = choices,
                    )
                    // Merchant names aren't stored: named again, so chat and screens find merchants before a rebuild.
                    val ledger = with(stored) {
                        LedgerView(
                            instruments,
                            transactions,
                            sources,
                            links,
                            cycles,
                            homeCurrency = home,
                            zone = if (restoredFixture) PersonaFixtureReader.ZONE else zones.zone(),
                            billedRates = billedRates,
                        )
                    }.withStoredNames(if (restoredFixture) fixtureRegions else active, rules)
                    holder.reset(
                        PipelineState(
                            ledger = ledger,
                            restored = kind == SessionKind.RESTORED,
                            instrumentChoices = choices,
                        ),
                        edits = store.transactionEdits(),
                    )
                    holder.useManualRates(store.manualRates())
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!restored) {
                // An unlock flow that ends without one just leaves the timeout.
                val unlocked = withTimeoutOrNull(retryIn) { unlocks.firstOrNull() ?: awaitCancellation() } != null
                retryIn = if (unlocked) RESTORE_RETRY_FIRST else (retryIn * 2).coerceAtMost(RESTORE_RETRY_MAX)
            }
        }
    }

    /**
     * Brings a restored ledger up to date: reads the SMS inbox again where there is access (which
     * adds the stored inputs and rebuilds), else rebuilds from the stored inputs alone; the stored
     * ledger is an input of both, so neither drops what it held. With neither the stored ledger
     * stays as it is. A generator persona is read again from its fixtures ([reloadPersona]), or,
     * when they don't have it any more, stays as stored. A failure leaves the stored ledger shown
     * and live capture running.
     */
    private suspend fun catchUp() {
        val persona = lock.withLock { restoredPersona.takeIf { session.kind == SessionKind.RESTORED } }
        if (persona != null) {
            catching { reloadPersona(persona) }
            return
        }
        val restored = lock.withLock { session.kind == SessionKind.RESTORED && !restoredFixture }
        if (!restored) return
        catching {
            if (sources.any { it.sourceType == SourceType.SMS && it.hasAccess() }) {
                backfill(SourceType.SMS, limit = null)
            } else if (store.ledgerInputs().isNotEmpty()) {
                change(ActivityKind.REBUILDING) {
                    startRealSession()
                    holder.rebuild(session)
                }
            }
        }
    }

    /** Runs [block]; a failure leaves the stored ledger shown, and the next restart, backfill or import tries again. */
    @Suppress("TooGenericExceptionCaught") // Whatever fails, live messages must still be processed.
    private suspend fun catching(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The stored ledger stays shown.
        }
    }

    override fun captureSources(): List<CaptureSourceStatus> = sources.map {
        CaptureSourceStatus(it.sourceType, it.hasAccess(), it.requiredPermissions)
    }

    override suspend fun loadPersona(persona: String, withStatements: Boolean, withMerchantCorrections: Boolean) =
        change(ActivityKind.LOADING_PERSONA) {
            // Real messages waiting for the model are gone with the real session.
            modelWorkScheduler.cancel()
            val choice = PersonaChoice(persona, withStatements, withMerchantCorrections)
            val fixture = fixtures.read(persona, personaCut())
            // The ledger only: the user's goals, budgets, chats and profile stay (QA-43).
            store.clearLedger()
            holder.applyEdits(emptyList())
            store.saveLedgerInputs(listOf(LedgerInputJson.fixtureMarker(choice)))
            val rules = if (withMerchantCorrections) fixture.merchantRules else emptyList()
            store.replaceRules(rules)
            replay(fixture, choice, rules, choices = emptyList())
        }

    /**
     * After a restart, the persona the stored ledger came from is read again, up to the new today
     * (P-1): its truth, statements and card anchors were never stored, so without this Owed and
     * safe-to-spend changed after a restart. The rules and instrument choices stored since stay.
     */
    private suspend fun reloadPersona(choice: PersonaChoice) = change(ActivityKind.LOADING_PERSONA) {
        replay(fixtures.read(choice.persona, personaCut()), choice, store.rules(), store.instrumentChoices())
    }

    private suspend fun replay(
        fixture: PersonaFixture,
        choice: PersonaChoice,
        rules: List<Rule>,
        choices: List<InstrumentChoice>,
    ) {
        restoredFixture = false
        restoredPersona = null
        holder.usePersonaRates(fixture.rates.takeIf { it.isNotEmpty() }?.let(::FxRateTable))
        session = PipelineSession(
            SessionKind.FIXTURE,
            emptyList(),
            rules,
            fixtureRegions,
            PersonaFixtureReader.CURRENCY,
            PERSONA_ZONE,
            fixture.truth,
            choices = choices,
        )
        fixture.messages.sortedBy { it.receivedAt }.forEachIndexed { index, message ->
            session.process(message, MessageOrigin.FIXTURE)
            if (index % PROGRESS_STEP == 0) holder.progress(ActivityKind.LOADING_PERSONA, index)
        }
        if (choice.withStatements) {
            fixture.statements.forEach {
                session.addStatement(PendingStatement(it.name, it.statement, it.target))
            }
        }
        holder.rebuild(session)
    }

    override suspend fun backfill(sourceType: SourceType, limit: Int?): Int {
        val read = readInbox(sourceType, limit)
        model.refresh()
        if (!model.status.value.isLite && holder.state.value.modelQueue.waiting > 0) {
            modelWorkScheduler.schedule(ModelWorkRequest(sourceType, limit))
        }
        return read
    }

    /** Templates now; what they can't read waits for the model. */
    private suspend fun readInbox(sourceType: SourceType, limit: Int?): Int = change(ActivityKind.READING_INBOX) {
        startRealSession()
        val read = mutableListOf<RawMessage>()
        sources.filter { it.sourceType == sourceType }.forEach { source ->
            val remaining = limit?.let { it - read.size }
            if (remaining != null && remaining <= 0) return@forEach
            val history = source.backfill()
            (if (remaining != null) history.take(remaining) else history).collect { message ->
                read += message
                if (read.size % PROGRESS_STEP == 0) holder.progress(ActivityKind.READING_INBOX, read.size)
            }
        }
        holder.progress(ActivityKind.PROCESSING, read.size)
        read.sortedBy { it.receivedAt }.forEach { session.process(it, MessageOrigin.BACKFILL) }
        holder.rebuild(session)
        read.size
    }

    override suspend fun confirm(itemId: String, correction: ExtractedTransaction?, rememberSender: Boolean) =
        change(ActivityKind.REBUILDING) {
            session.confirm(itemId, correction, rememberSender)?.let { store.saveLearnedTemplate(it) }
            holder.rebuild(session)
        }

    override suspend fun addQuickAdd(message: RawMessage, transaction: ExtractedTransaction) =
        change(ActivityKind.REBUILDING) {
            if (session.kind == SessionKind.EMPTY || session.kind == SessionKind.RESTORED) startRealSession()
            session.addQuickAdd(CapturedTransaction(message, transaction.copy(rawMessageId = message.id)))
            holder.rebuild(session)
        }

    override suspend fun dismiss(itemId: String) = change(ActivityKind.REBUILDING) {
        session.dismiss(itemId)
        holder.publish(session)
    }

    override suspend fun importStatement(
        file: PickedFile,
        password: CharArray?,
        target: StatementTarget,
    ): StatementImportOutcome = try {
        change(ActivityKind.IMPORTING) { statements.import(file, password, target) }
    } finally {
        password?.fill(Char.MIN_VALUE)
    }

    override fun discardPendingStatement() = statements.discard()

    override suspend fun decideInstrument(choice: InstrumentChoice) = change(ActivityKind.REBUILDING) {
        // A merge target the user hasn't decided about is pinned as it is now, so the merge
        // holds even when a later rebuild doesn't discover the target first.
        val target = choice.mergedInto?.takeIf { id -> session.choices.none { it.instrumentId == id } }
        target?.let(holder.state.value.ledger::instrument)?.let { store.saveInstrumentChoice(InstrumentChoice(it)) }
        store.saveInstrumentChoice(choice)
        applyChoices()
    }

    override suspend fun forgetInstrumentChoice(instrumentId: String) = change(ActivityKind.REBUILDING) {
        store.deleteInstrumentChoice(instrumentId)
        applyChoices()
    }

    override suspend fun tagMerchant(transactionId: String, categoryId: String?) = change(ActivityKind.REBUILDING) {
        val ledger = holder.state.value.ledger
        val txn = ledger.transaction(transactionId) ?: return@change
        val printed = ledger.merchantNames[txn.id]
        val rule = (
            if (categoryId ==
                null
            ) {
                MerchantTags.untagRule(txn, printed)
            } else {
                MerchantTags.rule(txn, printed, categoryId)
            }
            ) ?: return@change
        store.replaceRules(store.rules().filterNot { it.id == rule.id } + rule)
        session.rules = store.rules()
        if (session.kind == SessionKind.FIXTURE || session.kind == SessionKind.REAL) {
            holder.rebuild(session)
        } else {
            holder.applyTags(session)
        }
    }

    override suspend fun setRate(from: Currency, to: Currency, day: LocalDate, rate: FxRate?) =
        change(ActivityKind.REBUILDING) {
            if (rate == null) {
                store.deleteManualRate(from, to, day)
            } else {
                require(rate.from == from && rate.to == to && rate.date == day) {
                    "the rate must be $from → $to on $day"
                }
                store.saveManualRate(rate)
            }
            holder.useManualRates(store.manualRates())
        }

    override suspend fun editTransaction(edit: TransactionEdit) = change(ActivityKind.REBUILDING) {
        // Edits lie over the ledger as captured, so the transaction may be hidden from the one on show.
        val captured = holder.state.value.let { state ->
            state.ledger.transaction(edit.transactionId)
                ?: state.excludedTransactions.firstOrNull { it.id == edit.transactionId }
        } ?: return@change
        val manual = holder.state.value.ledger.isManual(captured.id)
        // A captured transaction keeps the bank's amount and date unless the user corrects them
        // ("This number looks wrong"), and can be excluded, not deleted.
        val kept = if (manual) {
            edit.copy(correction = false)
        } else {
            edit.copy(
                amount = edit.amount.takeIf { edit.correction },
                occurredAt = edit.occurredAt.takeIf { edit.correction },
                hidden = if (edit.hidden ==
                    TransactionEdit.Hidden.DELETED
                ) {
                    TransactionEdit.Hidden.EXCLUDED
                } else {
                    edit.hidden
                },
            )
        }
        if (kept == TransactionEdit(captured.id)) {
            store.deleteTransactionEdit(captured.id)
        } else {
            store.saveTransactionEdit(kept)
        }
        holder.applyEdits(store.transactionEdits())
        teachOwnName(captured, kept.kind)
    }

    override suspend fun decideOwnName(payee: String, isOwn: Boolean) {
        ready.await()
        if (session.kind != SessionKind.FIXTURE && !restoredFixture) ownerNames.decide(payee, isOwn)
    }

    /**
     * A debit the user re-kinds into, or out of, a transfer to their own account teaches its payee
     * (#294): every payment to it follows once the ledger is rebuilt ([onOwnerNamesChanged]).
     */
    private suspend fun teachOwnName(txn: Transaction, kind: TxnKind?) {
        val payee = txn.counterparty
        val own = TxnKind.INTERNAL_TRANSFER
        val changed = kind != null && (kind == own) != (txn.kind == own)
        if (payee != null && changed && txn.direction == Direction.DEBIT) decideOwnName(payee, isOwn = kind == own)
    }

    /** Rebuilds with the stored choices; a restored ledger, which can't be rebuilt, gets them applied. */
    private suspend fun applyChoices() {
        session.choices = store.instrumentChoices()
        if (session.kind == SessionKind.FIXTURE || session.kind == SessionKind.REAL) {
            holder.rebuild(session)
        } else {
            holder.applyChoices(session)
        }
    }

    override fun startModelWork() = modelWorkScheduler.schedule(ModelWorkRequest())

    override fun cancelModelWork() = modelWorkScheduler.cancel()

    override suspend fun retryModel() = model.retry()

    override suspend fun runModelWork(request: ModelWorkRequest, maxMessages: Int?): ModelRunOutcome {
        ready.await()
        val sourceType = request.sourceType
        val kind = lock.withLock { session.kind }
        // A new process: the messages were in memory only, so read them again. Templates and
        // stored answers make that quick.
        if (sourceType != null && (kind == SessionKind.EMPTY || kind == SessionKind.RESTORED)) {
            readInbox(sourceType, request.limit)
        }
        return try {
            modelRunner.run(maxMessages)
        } finally {
            // The model takes gigabytes: free it when the queue is done or the work is stopped,
            // unless a chat question is running on it.
            withContext(NonCancellable) { model.unloadIfUnused() }
        }
    }

    override suspend fun clearAll() = change(ActivityKind.CLEARING) {
        modelWorkScheduler.cancel()
        store.clearAll()
        val home = homeCurrency.homeCurrency()
        session = PipelineSession(SessionKind.EMPTY, emptyList(), emptyList(), regions.activeRegions(), home, zones)
        restoredFixture = false
        restoredPersona = null
        statements.discard()
        holder.usePersonaRates(null)
        holder.reset(PipelineState(ledger = LedgerView.empty(home, zones.zone())))
    }

    /**
     * Waits for the restore, then runs [block] under the lock on the work dispatcher, showing [kind]
     * meanwhile. While the [gate] is closed (a backup is being restored) it waits.
     */
    private suspend fun <T> change(kind: ActivityKind, block: suspend () -> T): T {
        ready.await()
        return gate.write {
            withContext(workDispatcher) {
                holder.progress(kind, 0)
                try {
                    block()
                } finally {
                    modelRunner.refreshWaiting()
                    holder.idle()
                }
            }
        }
    }

    /**
     * Real capture never mixes with a persona. A restored ledger stays as stored: a live message
     * is traced, and the ledger is rebuilt by the next backfill, import or review. A [queued]
     * message (it waited for the unlock) leaves the queue once this returns, so it starts a real
     * session and is stored at once; the stored ledger is carried into that session
     * ([CarriedLedger]), which matches it by message id, so nothing is kept twice.
     */
    private suspend fun onLive(message: RawMessage, queued: Boolean = false) {
        val waits = gate.write {
            withContext(workDispatcher) {
                when (session.kind) {
                    SessionKind.FIXTURE -> holder.skipLive()

                    SessionKind.RESTORED -> if (queued && !restoredFixture) {
                        startRealSession()
                        session.process(message, MessageOrigin.LIVE)
                        holder.rebuild(session)
                    } else {
                        session.process(message, MessageOrigin.LIVE)
                        holder.publish(session)
                    }

                    SessionKind.EMPTY, SessionKind.REAL -> {
                        if (session.kind == SessionKind.EMPTY) startRealSession()
                        session.process(message, MessageOrigin.LIVE)
                        holder.rebuild(session)
                    }
                }
                modelRunner.refreshWaiting()
                session.kind != SessionKind.FIXTURE && message.id in session.awaitingModel()
            }
        }
        if (waits) scope.launch(workDispatcher) { readLive(message.id) }
    }

    /**
     * A live message no template read: the model reads it now if it is loaded; otherwise it waits
     * for the background work, which loads the model when the phone allows.
     */
    private suspend fun readLive(messageId: String) {
        val readNow = modelRunner.readIfLoaded(messageId)
        if (!readNow && !model.status.value.isLite) modelWorkScheduler.schedule(ModelWorkRequest(), replace = false)
    }

    /**
     * Leaves a persona or a restored ledger for real capture, keeping what the user taught, the
     * stored notifications and statements, and the stored ledger itself as an input.
     */
    private suspend fun startRealSession() {
        if (session.kind == SessionKind.REAL) return
        val leavingFixture = session.kind == SessionKind.FIXTURE || restoredFixture
        if (leavingFixture) {
            store.clearLedger()
            holder.applyEdits(emptyList())
            holder.usePersonaRates(null)
        }
        restoredFixture = false
        restoredPersona = null
        session = PipelineSession(
            SessionKind.REAL,
            store.learnedTemplates(),
            store.rules(),
            regions.activeRegions(),
            homeCurrency.homeCurrency(),
            zones,
            choices = store.instrumentChoices(),
        )
        if (!leavingFixture) {
            val stored = LedgerInputJson.decode(store.ledgerInputs())
            session.restore(stored.captures, stored.statements)
            // What the stored ledger holds that the inputs no longer reproduce stays (#191).
            session.carry(store.loadLedger())
        }
    }

    /** Now and today on the device, where a persona load stops; `null` without a [clock]. */
    private fun personaCut(): PersonaCut? = clock?.now()?.let { now ->
        PersonaCut(now, now.toLocalDateTime(zones.zone()).date)
    }

    private companion object {
        const val PROGRESS_STEP = 50
        val PERSONA_ZONE = TimeZoneSource.fixed(PersonaFixtureReader.ZONE)
        val RESTORE_RETRY_FIRST = 500.milliseconds
        val RESTORE_RETRY_MAX = 30.seconds
    }
}
