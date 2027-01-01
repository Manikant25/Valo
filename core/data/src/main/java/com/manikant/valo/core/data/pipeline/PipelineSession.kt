package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.fixture.FixtureTruth
import com.manikant.valo.core.data.profile.OwnerNames
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ingest.IngestConfig
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** What a session holds data from. */
internal enum class SessionKind {
    EMPTY,

    /** A generator persona: live messages stay out of it. */
    FIXTURE,

    /** Real capture on this phone. */
    REAL,

    /** A ledger read back from the database after a restart; its messages weren't kept. */
    RESTORED,
}

/**
 * The pipeline's inputs since the last load or clear, in memory: one [IngestPipeline] (seen ids,
 * learned templates, review queue), every message's trace, and what the ledger is rebuilt from,
 * with what the user decided about instruments ([choices], read from the database).
 * Not thread-safe; the repository uses it under its lock.
 */
@Suppress("TooManyFunctions") // The ingest pipeline's operations, each with its trace bookkeeping.
internal class PipelineSession(
    val kind: SessionKind,
    learnedTemplates: List<LearnedTemplate>,
    /** The user's rules, read from the database; a new tag replaces them ([PipelineRepository.tagMerchant]). */
    var rules: List<Rule>,
    /** The region packs this session reads messages with. */
    val regions: ActiveRegions,
    /**
     * What an amount printed without a currency is in: the user's home currency (a generator
     * persona's for a persona). One printed with a currency keeps it (QA-08).
     */
    homeCurrency: Currency,
    /**
     * The zone the session reads dates in: the device's, asked again at each rebuild, so a zone
     * change applies from then on ([TimeZoneSource]); India's for a generator persona.
     */
    private val zones: TimeZoneSource,
    val fixture: FixtureTruth? = null,
    var choices: List<InstrumentChoice> = emptyList(),
) {
    /** Templates only; what they can't read waits for the model, which the repository runs outside its lock. */
    private val pipeline = IngestPipeline(
        IngestConfig(regions = regions, homeCurrency = homeCurrency, zone = zones.zone()),
        learnedTemplates = learnedTemplates,
        deferModel = true,
    )

    /** Oldest first. */
    private val traces = ArrayList<MessageTrace>()
    private val firstTrace = HashMap<String, Int>()
    private val captured = mutableListOf<CapturedTransaction>()
    private val cardStatements = mutableListOf<Pair<RawMessage, MessageNotice.CardStatement>>()
    private val statements = mutableListOf<PendingStatement>()

    /** The stored ledger a real session started from, kept where its inputs don't reproduce it. */
    private var carried = StoredLedger.EMPTY

    /** Real inputs the phone can't read again (notifications, quick-adds, statements) not yet stored. */
    private val unsavedCaptures = mutableListOf<CapturedTransaction>()
    private val unsavedStatements = mutableListOf<PendingStatement>()

    val hasInputs: Boolean get() = traces.isNotEmpty() || statements.isNotEmpty()

    /** The zone the ledger is read in now. */
    fun zone(): TimeZone = zones.zone()

    /** Newest first. */
    fun traces(): List<MessageTrace> = traces.asReversed().toList()

    fun reviewQueue() = pipeline.reviewQueue.pending

    /** What the ledger is rebuilt from; [owners] are the user's own names ([LedgerInputs.owners]). */
    fun inputs(owners: OwnerNames = OwnerNames.NONE) = LedgerInputs(
        captured.toList(),
        cardStatements.toList(),
        statements.toList(),
        rules,
        regions,
        zones.zone(),
        choices,
        carried,
        if (carried.transactions.isEmpty()) emptySet() else notMoney(),
        owners,
    )

    /** Messages this session read that moved no money: noise, a notice, or what the user dismissed. */
    private fun notMoney(): Set<String> = firstTrace.entries
        .filter { (_, index) -> traces[index].outcome in NOT_MONEY }
        .mapTo(HashSet()) { it.key }

    /**
     * Makes [ledger], the stored ledger this session takes over from (a restore's, or earlier
     * processes'), one of its inputs: every rebuild keeps what the other inputs don't reproduce,
     * so a transaction whose message this phone can't read again is never dropped.
     */
    fun carry(ledger: StoredLedger) {
        carried = ledger
    }

    /**
     * Puts back what an earlier process stored: notifications captured then (without their text)
     * and imported statements. A message read again later is the same capture by id, and the
     * reconciler keeps one.
     */
    fun restore(captures: List<CapturedTransaction>, statements: List<PendingStatement>) {
        captured += captures
        statements.forEach { restored ->
            if (this.statements.none { it.statement.id == restored.statement.id }) this.statements += restored
        }
    }

    /** The real notifications and statements added since the last call, for storing. */
    fun takeUnsaved(): Pair<List<CapturedTransaction>, List<PendingStatement>> =
        (unsavedCaptures.toList() to unsavedStatements.toList()).also {
            unsavedCaptures.clear()
            unsavedStatements.clear()
        }

    private fun keep(capture: CapturedTransaction) {
        if (kind == SessionKind.REAL && capture.message.sourceType in UNREADABLE_AGAIN) {
            unsavedCaptures += capture
        }
    }

    /**
     * A quick-add the user checked and confirmed (A-04): straight into the ledger's inputs, never
     * through the ingest pipeline, so it teaches no template. The same entry confirmed twice (a
     * double tap) has the same message id, and the reconciler keeps one.
     */
    fun addQuickAdd(capture: CapturedTransaction) {
        captured += capture
        keep(capture)
        firstTrace.putIfAbsent(capture.message.id, traces.size)
        traces += MessageTrace(
            capture.message,
            MessageOutcome.CONFIRMED,
            null,
            capture.extraction,
            origin = MessageOrigin.LIVE,
        )
    }

    suspend fun process(message: RawMessage, origin: MessageOrigin) {
        val trace = trace(pipeline.process(message), origin)
        firstTrace.putIfAbsent(message.id, traces.size)
        traces += trace
    }

    /** Ids of the messages waiting for the model, newest first; with [since], received then or later. */
    suspend fun awaitingModel(since: Instant? = null): List<String> = pipeline.awaitingModel(since)

    suspend fun modelRequest(messageId: String): ExtractionRequest? = pipeline.modelRequest(messageId)

    /** Hands the model's [answer] to the pipeline: what it made of it, `null` if the message no longer waits. */
    suspend fun applyModelAnswer(messageId: String, answer: LlmExtraction?): IngestResult? {
        val result = pipeline.applyModelAnswer(messageId, answer) ?: return null
        updateTrace(messageId) { trace(result, it.origin) }
        return result
    }

    private fun trace(result: IngestResult, origin: MessageOrigin): MessageTrace {
        val message = result.message
        return when (result) {
            is IngestResult.Accepted -> {
                captured += result.captured
                keep(result.captured)
                MessageTrace(
                    message,
                    MessageOutcome.ACCEPTED,
                    result.classification,
                    result.captured.extraction,
                    origin = origin,
                )
            }

            is IngestResult.Notice -> {
                (result.notice as? MessageNotice.CardStatement)?.let { cardStatements += message to it }
                MessageTrace(
                    message,
                    MessageOutcome.NOTICE,
                    result.classification,
                    null,
                    notice = result.notice,
                    origin = origin,
                )
            }

            is IngestResult.NeedsReview -> MessageTrace(
                message = message,
                outcome = MessageOutcome.NEEDS_REVIEW,
                classification = result.classification,
                extraction = result.item.proposal,
                reviewReasons = result.item.reasons,
                origin = origin,
            )

            is IngestResult.Dropped -> MessageTrace(
                message,
                MessageOutcome.DROPPED,
                result.classification,
                null,
                origin = origin,
            )

            is IngestResult.Duplicate -> MessageTrace(message, MessageOutcome.DUPLICATE, null, null, origin = origin)
        }
    }

    /** Confirms a review item; returns the template it taught, if any, for storing. */
    suspend fun confirm(itemId: String, correction: ExtractedTransaction?, rememberSender: Boolean): LearnedTemplate? {
        val confirmation = pipeline.confirm(itemId, correction, rememberSender)
        captured += confirmation.captured
        keep(confirmation.captured)
        updateTrace(itemId) {
            it.copy(outcome = MessageOutcome.CONFIRMED, extraction = confirmation.captured.extraction)
        }
        return confirmation.learned
    }

    suspend fun dismiss(itemId: String) {
        pipeline.dismiss(itemId)
        updateTrace(itemId) { it.copy(outcome = MessageOutcome.DISMISSED) }
    }

    /** The ids of every line of the statements imported so far. */
    fun statementLineIds(): Set<String> = statements.flatMapTo(HashSet()) { pending ->
        pending.statement.lines.map { it.id }
    }

    /** Adds [statement], replacing an earlier import of the same file, which it returns. */
    fun addStatement(statement: PendingStatement): PendingStatement? {
        val earlier = statements.firstOrNull { it.statement.id == statement.statement.id }
        statements.removeAll { it.statement.id == statement.statement.id }
        statements += statement
        if (kind == SessionKind.REAL) unsavedStatements += statement
        return earlier
    }

    /** Takes back [statement], added by [addStatement], and puts back the [earlier] import it replaced. */
    fun undoStatement(statement: PendingStatement, earlier: PendingStatement?) {
        statements.remove(statement)
        unsavedStatements.remove(statement)
        earlier?.let { statements += it }
    }

    private fun updateTrace(messageId: String, change: (MessageTrace) -> MessageTrace) {
        val index = firstTrace[messageId] ?: return
        traces[index] = change(traces[index])
    }

    private companion object {
        val NOT_MONEY = setOf(MessageOutcome.DROPPED, MessageOutcome.NOTICE, MessageOutcome.DISMISSED)

        /** Captures the phone can't read again after a restart, so they are stored. */
        val UNREADABLE_AGAIN = setOf(SourceType.NOTIFICATION, SourceType.QUICK_ADD)
    }
}
