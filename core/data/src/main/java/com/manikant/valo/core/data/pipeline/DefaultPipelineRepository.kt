package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.statement.StatementRead
import com.manikant.valo.core.data.statement.StatementReader
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * [PipelineRepository] over the real pieces: [com.manikant.valo.domain.ingest.IngestPipeline] →
 * [com.manikant.valo.domain.ledger.Reconciler] → [com.manikant.valo.domain.ledger.merchant.MerchantResolver],
 * stored through [LedgerStore] and read by the engines.
 *
 * - **In memory:** the messages and their traces. Raw text is never stored (PROJECT §6), so after a
 *   restart the stored ledger is shown as it was ([PipelineState.restored]) until a load or a
 *   backfill rebuilds it.
 * - **Stored:** the ledger (rewritten whole after every rebuild), learned templates and rules.
 * - **Live capture** starts with the repository: notifications (and SMS in the full build) are
 *   collected from the start and processed, after the restore, as they arrive, unless a generator
 *   persona is loaded.
 *
 * Every change runs under one lock, on [workDispatcher]. Nothing is logged.
 */
@Suppress("TooManyFunctions") // One override per repository operation, plus the restore and live-capture paths.
internal class DefaultPipelineRepository(
    private val store: LedgerStore,
    private val sources: List<TransactionSource>,
    fixtureFiles: FixtureFiles,
    private val statementReader: StatementReader,
    scope: CoroutineScope,
    private val workDispatcher: CoroutineDispatcher,
) : PipelineRepository {

    private val fixtures = PersonaFixtureReader(fixtureFiles)
    private val lock = Mutex()
    private val ready = CompletableDeferred<Unit>()
    private var session = PipelineSession(SessionKind.EMPTY, emptyList(), emptyList())
    private val holder = PipelineStateHolder(store)

    override val state: StateFlow<PipelineState> = holder.state

    override val personas: List<String> by lazy { fixtures.available() }

    override val pdfImportSupported: Boolean get() = statementReader.pdfSupported

    /** Live messages, collected from the start and processed once the restore is done. */
    private val arrived = Channel<RawMessage>(Channel.UNLIMITED)

    init {
        scope.launch(workDispatcher) {
            sources.forEach { source -> launch { source.live().collect { arrived.send(it) } } }
            restore()
            ready.complete(Unit)
            for (message in arrived) onLive(message)
        }
    }

    /**
     * After a restart: the stored ledger, and what the user taught. The process may have been
     * started by the notification listener (a crash restart, boot, being revived), with no splash
     * to unlock the database first, so the restore opens it itself. Until it has read the ledger,
     * the state stays [ActivityKind.RESTORING] and nothing else runs: a database that can't be
     * read yet is retried, never shown as an empty ledger or rebuilt from live messages alone.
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
                    session = PipelineSession(kind, store.learnedTemplates(), store.rules(), choices = choices)
                    val ledger = with(stored) { LedgerView(instruments, transactions, sources, links, cycles) }
                    holder.reset(
                        PipelineState(
                            ledger = ledger,
                            restored = kind == SessionKind.RESTORED,
                            instrumentChoices = choices,
                        ),
                    )
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!restored) {
                delay(retryIn)
                retryIn = (retryIn * 2).coerceAtMost(RESTORE_RETRY_MAX)
            }
        }
    }

    override fun captureSources(): List<CaptureSourceStatus> = sources.map {
        CaptureSourceStatus(it.sourceType, it.hasAccess(), it.requiredPermissions)
    }

    override suspend fun loadPersona(persona: String, withStatements: Boolean, withMerchantCorrections: Boolean) =
        change(ActivityKind.LOADING_PERSONA) {
            val fixture = fixtures.read(persona)
            store.clearAll()
            val rules = if (withMerchantCorrections) fixture.merchantRules else emptyList()
            store.replaceRules(rules)
            session = PipelineSession(SessionKind.FIXTURE, emptyList(), rules, fixture.truth)
            fixture.messages.sortedBy { it.receivedAt }.forEachIndexed { index, message ->
                session.process(message, MessageOrigin.FIXTURE)
                if (index % PROGRESS_STEP == 0) holder.progress(ActivityKind.LOADING_PERSONA, index)
            }
            if (withStatements) {
                fixture.statements.forEach {
                    session.addStatement(PendingStatement(it.name, it.statement, it.target))
                }
            }
            holder.rebuild(session)
        }

    override suspend fun backfill(sourceType: SourceType, limit: Int?): Int = change(ActivityKind.READING_INBOX) {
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

    override suspend fun confirm(itemId: String, correction: ExtractedTransaction?) = change(ActivityKind.REBUILDING) {
        session.confirm(itemId, correction)?.let { store.saveLearnedTemplate(it) }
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
    ): StatementImportOutcome = change(ActivityKind.IMPORTING) {
        val read = try {
            statementReader.read(file, password, target)
        } finally {
            password?.fill(Char.MIN_VALUE)
        }
        when (read) {
            is StatementRead.Failed -> StatementImportOutcome.Failed(read.problem)

            is StatementRead.Read -> {
                if (session.kind == SessionKind.EMPTY || session.kind == SessionKind.RESTORED) startRealSession()
                session.addStatement(PendingStatement(file.name, read.statement, target))
                holder.rebuild(session)
                val summary = holder.state.value.statements.first { it.id == read.statement.id }
                StatementImportOutcome.Imported(summary)
            }
        }
    }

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

    /** Rebuilds with the stored choices; a restored ledger, which can't be rebuilt, gets them applied. */
    private suspend fun applyChoices() {
        session.choices = store.instrumentChoices()
        if (session.kind == SessionKind.FIXTURE || session.kind == SessionKind.REAL) {
            holder.rebuild(session)
        } else {
            holder.applyChoices(session)
        }
    }

    override suspend fun clearAll() = change(ActivityKind.CLEARING) {
        store.clearAll()
        session = PipelineSession(SessionKind.EMPTY, emptyList(), emptyList())
        holder.reset()
    }

    /** Waits for the restore, then runs [block] under the lock on the work dispatcher, showing [kind] meanwhile. */
    private suspend fun <T> change(kind: ActivityKind, block: suspend () -> T): T {
        ready.await()
        return lock.withLock {
            withContext(workDispatcher) {
                holder.progress(kind, 0)
                try {
                    block()
                } finally {
                    holder.idle()
                }
            }
        }
    }

    /**
     * Real capture never mixes with a persona. A restored ledger stays as stored: a live message
     * is traced, and the ledger is rebuilt by the next backfill, import or review.
     */
    private suspend fun onLive(message: RawMessage) {
        lock.withLock {
            withContext(workDispatcher) {
                when (session.kind) {
                    SessionKind.FIXTURE -> holder.skipLive()

                    SessionKind.RESTORED -> {
                        session.process(message, MessageOrigin.LIVE)
                        holder.publish(session)
                    }

                    SessionKind.EMPTY, SessionKind.REAL -> {
                        if (session.kind == SessionKind.EMPTY) startRealSession()
                        session.process(message, MessageOrigin.LIVE)
                        holder.rebuild(session)
                    }
                }
            }
        }
    }

    /** Leaves a persona or a restored ledger for real capture, keeping what the user taught. */
    private suspend fun startRealSession() {
        if (session.kind == SessionKind.REAL) return
        if (session.kind == SessionKind.FIXTURE) store.clearAll()
        session = PipelineSession(
            SessionKind.REAL,
            store.learnedTemplates(),
            store.rules(),
            choices = store.instrumentChoices(),
        )
    }

    private companion object {
        const val PROGRESS_STEP = 50
        val RESTORE_RETRY_FIRST = 500.milliseconds
        val RESTORE_RETRY_MAX = 30.seconds
    }
}
