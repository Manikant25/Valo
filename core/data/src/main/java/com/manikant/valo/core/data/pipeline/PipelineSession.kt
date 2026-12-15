package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.data.fixture.FixtureTruth
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ledger.CapturedTransaction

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
internal class PipelineSession(
    val kind: SessionKind,
    learnedTemplates: List<LearnedTemplate>,
    val rules: List<Rule>,
    val fixture: FixtureTruth? = null,
    var choices: List<InstrumentChoice> = emptyList(),
) {
    private val pipeline = IngestPipeline(learnedTemplates = learnedTemplates)

    /** Oldest first. */
    private val traces = ArrayList<MessageTrace>()
    private val firstTrace = HashMap<String, Int>()
    private val captured = mutableListOf<CapturedTransaction>()
    private val cardStatements = mutableListOf<Pair<RawMessage, MessageNotice.CardStatement>>()
    private val statements = mutableListOf<PendingStatement>()

    val hasInputs: Boolean get() = traces.isNotEmpty() || statements.isNotEmpty()

    /** Newest first. */
    fun traces(): List<MessageTrace> = traces.asReversed().toList()

    fun reviewQueue() = pipeline.reviewQueue.pending

    fun inputs() = LedgerInputs(captured.toList(), cardStatements.toList(), statements.toList(), rules, choices)

    suspend fun process(message: RawMessage, origin: MessageOrigin) {
        val trace = when (val result = pipeline.process(message)) {
            is IngestResult.Accepted -> {
                captured += result.captured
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
        firstTrace.putIfAbsent(message.id, traces.size)
        traces += trace
    }

    /** Confirms a review item; returns the template it taught, if any, for storing. */
    suspend fun confirm(itemId: String, correction: ExtractedTransaction?): LearnedTemplate? {
        val confirmation = pipeline.confirm(itemId, correction)
        captured += confirmation.captured
        updateTrace(itemId) {
            it.copy(outcome = MessageOutcome.CONFIRMED, extraction = confirmation.captured.extraction)
        }
        return confirmation.learned
    }

    suspend fun dismiss(itemId: String) {
        pipeline.dismiss(itemId)
        updateTrace(itemId) { it.copy(outcome = MessageOutcome.DISMISSED) }
    }

    /** Adds [statement], replacing an earlier import of the same file. */
    fun addStatement(statement: PendingStatement) {
        statements.removeAll { it.statement.id == statement.statement.id }
        statements += statement
    }

    private fun updateTrace(messageId: String, change: (MessageTrace) -> MessageTrace) {
        val index = firstTrace[messageId] ?: return
        traces[index] = change(traces[index])
    }
}
