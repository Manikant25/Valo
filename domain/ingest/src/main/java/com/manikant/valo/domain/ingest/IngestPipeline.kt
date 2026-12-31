package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.ingest.learned.LearnedTemplates
import com.manikant.valo.domain.ingest.llm.ExtractionExample
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.llm.LlmExtractionReader
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import com.manikant.valo.domain.ingest.llm.ModelKinds
import com.manikant.valo.domain.ingest.review.Confirmation
import com.manikant.valo.domain.ingest.review.ReviewItem
import com.manikant.valo.domain.ingest.review.ReviewQueue
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.ingest.templates.TemplateMatch
import com.manikant.valo.domain.ingest.templates.TemplateParser
import com.manikant.valo.domain.ingest.text.Senders
import com.manikant.valo.domain.ingest.validation.ExtractionValidator
import com.manikant.valo.domain.ledger.CapturedTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The understand step of the pipeline (PROJECT §4): a [RawMessage] in; a [CapturedTransaction]
 * for the ledger, a notice, a review item or dropped noise out.
 *
 * 1. **Dedupe** by [RawMessage.id]: capture sources deliver the same message more than once.
 * 2. **Classify** ([MessageClassifier]; the [LlmClassifier] only for messages no rule knows).
 *    Noise is dropped here, scams flagged. Statement and AutoPay messages go to the templates for
 *    their notice.
 * 3. **Read** a transaction: the sender's [LearnedTemplates] first, then the built-in
 *    [TemplateParser], then the [LlmExtractor]. A failed or reversed payment gets that kind.
 * 4. **Validate** ([ExtractionValidator]): accepted readings go to the ledger, everything else to
 *    the [reviewQueue] with its reasons. With no LLM, messages no template reads go to review too.
 *    A built-in template's reading of an SMS from a sender its pack doesn't verify goes to review
 *    whatever its checks say ([ReviewReason.UNEXPECTED_SENDER]); a learned template is the
 *    user's own, so its sender is trusted.
 *
 * Confirming a review item ([confirm]) can teach a learned template. Calls are serialised by a
 * lock, so one pipeline can be shared; its state (learned templates, review items, balance
 * chains, seen ids) lives in memory, seeded through the constructor by whoever persists it.
 *
 * **Deferred model reads.** The model takes seconds per message, so a caller that can't wait
 * (a backfill of the whole inbox) builds the pipeline with [deferModel] and no [llmExtractor]:
 * [process] then runs the templates only, and a message they can't read waits in review (as
 * [ReviewReason.NO_PARSER] or [ReviewReason.UNCLASSIFIED]) and in [awaitingModel]. The caller
 * runs the model outside the pipeline's lock, from [modelRequest], and hands the answer to
 * [applyModelAnswer], which validates it like an inline reading.
 */
@Suppress("TooManyFunctions") // The understand step in one place: one small function per stage and entry point.
class IngestPipeline(
    private val config: IngestConfig,
    learnedTemplates: Collection<LearnedTemplate> = emptyList(),
    private val llmExtractor: LlmExtractor? = null,
    private val llmClassifier: LlmClassifier? = null,
    processedIds: Collection<String> = emptyList(),
    private val deferModel: Boolean = false,
) {
    private val classifier = MessageClassifier(config.regions)
    private val templates = TemplateParser(config.regions, IngestConfig.fraction(config.templateConfidencePercent))
    private val learned = LearnedTemplates(
        learnedTemplates,
        IngestConfig.fraction(config.learnedConfidencePercent),
        config.currencies,
        config.regions,
    )
    private val validator = ExtractionValidator(config)
    private val seen = processedIds.toHashSet()
    private val examples = ExampleStore(config)
    private val lock = Mutex()

    /** Messages no template read that wait for the model ([deferModel]), by id. */
    private val awaiting = HashMap<String, Awaiting>()

    private class Awaiting(val message: RawMessage, val classification: Classification)

    /** Items waiting for the user. Read it; change it only through [confirm] and [dismiss]. */
    val reviewQueue = ReviewQueue(learned, config.zone)

    /** The learned templates, for persisting. */
    val learnedTemplates: List<LearnedTemplate> get() = learned.all

    suspend fun process(message: RawMessage): IngestResult = lock.withLock {
        if (!seen.add(message.id)) return@withLock IngestResult.Duplicate(message)
        val classification = classify(message)
        val receivedOn = message.receivedAt.toLocalDateTime(config.zone).date
        when (classification.messageClass) {
            MessageClass.TRANSACTION -> read(message, classification, receivedOn)

            MessageClass.STATEMENT_GENERATED, MessageClass.MANDATE -> notice(message, classification, receivedOn)

            MessageClass.OTHER if classification.mayBeTransaction ->
                review(ReviewItem(message, null, setOf(ReviewReason.UNCLASSIFIED)), classification)

            else -> IngestResult.Dropped(message, classification)
        }
    }

    /**
     * Ids of the messages waiting for the model ([deferModel]), newest first: a backfill reads the
     * newest first, so the recent ledger fills in first. With [since], only those received then
     * or later: older ones stay in the review queue for the user (#243 QA-33).
     */
    suspend fun awaitingModel(since: Instant? = null): List<String> = lock.withLock {
        awaiting.values
            .filter { since == null || it.message.receivedAt >= since }
            .sortedWith(compareByDescending<Awaiting> { it.message.receivedAt }.thenBy { it.message.id })
            .map { it.message.id }
    }

    /** What to ask the model about message [messageId]; `null` once it no longer waits for one. */
    suspend fun modelRequest(messageId: String): ExtractionRequest? = lock.withLock {
        awaiting[messageId]?.let { request(it.message) }
    }

    /**
     * The model's [answer] for waiting message [messageId] (`null`: it gave none, e.g. a timeout),
     * read and validated as an inline reading would be: the ledger, review with reasons, or (for
     * an unclassified message the model says moved no money) dropped. `null` when the message no
     * longer waits: the user confirmed or dismissed it meanwhile.
     */
    suspend fun applyModelAnswer(messageId: String, answer: LlmExtraction?): IngestResult? = lock.withLock {
        val waiting = awaiting.remove(messageId) ?: return@withLock null
        reviewQueue.remove(messageId)
        val message = waiting.message
        val classification = waiting.classification
        val receivedOn = message.receivedAt.toLocalDateTime(config.zone).date
        when {
            classification.messageClass == MessageClass.TRANSACTION ->
                readWith(message, classification, modelReading(message, answer, receivedOn))

            answer == null -> review(
                ReviewItem(message, null, setOf(ReviewReason.UNCLASSIFIED, ReviewReason.MODEL_NO_ANSWER)),
                classification,
            )

            !answer.isTxn -> IngestResult.Dropped(message, classification.copy(rule = MODEL_RULE))

            else -> {
                val byModel = classification.copy(
                    messageClass = MessageClass.TRANSACTION,
                    rule = MODEL_RULE,
                    certain = true,
                    mayBeTransaction = false,
                )
                readWith(message, byModel, modelReading(message, answer, receivedOn))
            }
        }
    }

    /**
     * Confirms a review item; see [ReviewQueue.confirm] (and its [rememberSender] for an
     * unexpected sender). Its balance then counts for later checks.
     */
    suspend fun confirm(
        itemId: String,
        correction: ExtractedTransaction? = null,
        rememberSender: Boolean = false,
    ): Confirmation = lock.withLock {
        awaiting.remove(itemId)
        val confirmation = reviewQueue.confirm(itemId, correction, rememberSender)
        val (message, extraction) = confirmation.captured
        validator.record(message, extraction)
        examples.remember(message, extraction)
        confirmation
    }

    /** The user says the item moved no money. */
    suspend fun dismiss(itemId: String): ReviewItem = lock.withLock {
        awaiting.remove(itemId)
        reviewQueue.dismiss(itemId)
    }

    private suspend fun classify(message: RawMessage): Classification {
        val byRules = classifier.classify(message)
        val byModel = if (byRules.certain) null else llmClassifier?.classify(message)
        return if (byModel == null) {
            byRules
        } else {
            byRules.copy(messageClass = byModel, rule = MODEL_RULE, certain = true, mayBeTransaction = false)
        }
    }

    private fun notice(message: RawMessage, classification: Classification, receivedOn: LocalDate): IngestResult =
        when (val match = templates.parse(message, receivedOn)) {
            is TemplateMatch.Notice -> IngestResult.Notice(message, match.notice, classification)
            else -> IngestResult.Dropped(message, classification)
        }

    /** A parser's reading of a transaction message, or why there is none. */
    private sealed interface Reading {
        /** [unexpectedSender]: a built-in template read it from a sender its pack doesn't verify. */
        class Parsed(
            val extraction: ExtractedTransaction,
            val learnedTemplateId: String?,
            val unexpectedSender: Boolean = false,
        ) : Reading

        class Failed(val reason: ReviewReason) : Reading
    }

    private suspend fun read(message: RawMessage, classification: Classification, receivedOn: LocalDate): IngestResult =
        readWith(message, classification, reading(message, receivedOn))

    private fun readWith(message: RawMessage, classification: Classification, reading: Reading): IngestResult =
        when (reading) {
            is Reading.Failed -> review(ReviewItem(message, null, setOf(reading.reason)), classification)
            is Reading.Parsed -> validate(message, reading, classification)
        }

    /** Learned templates first, then the built-in ones, then the model. */
    private suspend fun reading(message: RawMessage, receivedOn: LocalDate): Reading {
        val byLearned = learned.parse(message, receivedOn)
        val byTemplate = if (byLearned != null) null else templates.parse(message, receivedOn)
        return when {
            byLearned != null -> Reading.Parsed(byLearned.extraction, byLearned.template.id)

            byTemplate is TemplateMatch.Transaction ->
                Reading.Parsed(byTemplate.extraction, null, unexpectedSender = !byTemplate.senderVerified)

            else -> byModel(message, receivedOn)
        }
    }

    private suspend fun byModel(message: RawMessage, receivedOn: LocalDate): Reading {
        val extractor = llmExtractor ?: return Reading.Failed(ReviewReason.NO_PARSER)
        return modelReading(message, extractor.extract(request(message)), receivedOn)
    }

    private fun request(message: RawMessage) = ExtractionRequest(message, examples.forSender(message.sender))

    /** The active regions' words for settling the model's kinds. */
    private val modelKinds by lazy { ModelKinds(config.regions) }

    private fun modelReading(message: RawMessage, answer: LlmExtraction?, receivedOn: LocalDate): Reading {
        val confidence = IngestConfig.fraction(config.llmConfidencePercent)
        val read = answer?.let {
            LlmExtractionReader.read(
                message,
                it,
                receivedOn,
                confidence,
                config.currencies,
                config.regions.gluedAmountMarkers,
                modelKinds,
            )
        }
        return when (read) {
            null -> Reading.Failed(ReviewReason.MODEL_NO_ANSWER)
            is LlmExtractionReader.Result.Read -> Reading.Parsed(read.extraction, null)
            LlmExtractionReader.Result.NotTransaction -> Reading.Failed(ReviewReason.EXTRACTOR_SAYS_NOT_TRANSACTION)
            is LlmExtractionReader.Result.Unreadable -> Reading.Failed(ReviewReason.UNREADABLE_EXTRACTION)
        }
    }

    private fun validate(message: RawMessage, reading: Reading.Parsed, classification: Classification): IngestResult {
        val validation = classification.applyOutcome(reading.extraction)?.let { validator.validate(message, it) }
        return when {
            validation == null ->
                review(ReviewItem(message, null, setOf(ReviewReason.OUTCOME_CONFLICT)), classification)

            validation.accepted && !reading.unexpectedSender -> {
                validator.record(message, validation.extraction)
                IngestResult.Accepted(CapturedTransaction(message, validation.extraction), classification)
            }

            else -> {
                val reasons = if (reading.unexpectedSender) {
                    validation.reasons + ReviewReason.UNEXPECTED_SENDER
                } else {
                    validation.reasons
                }
                review(ReviewItem(message, validation.extraction, reasons, reading.learnedTemplateId), classification)
            }
        }
    }

    private fun review(item: ReviewItem, classification: Classification): IngestResult {
        reviewQueue.add(item)
        val modelMayRead = item.reasons.any { it in FOR_THE_MODEL } && ReviewReason.MODEL_NO_ANSWER !in item.reasons
        if (deferModel && item.proposal == null && modelMayRead) {
            awaiting[item.id] = Awaiting(item.message, classification)
        }
        return IngestResult.NeedsReview(item, classification)
    }

    private companion object {
        /** [Classification.rule] when the model decided the class. */
        const val MODEL_RULE = "llm"

        /** Review reasons a deferred model read can still resolve. */
        val FOR_THE_MODEL = setOf(ReviewReason.NO_PARSER, ReviewReason.UNCLASSIFIED)
    }
}

/** The last few confirmed readings per sender, as few-shot examples for the [LlmExtractor] (PROJECT §8). */
internal class ExampleStore(private val config: IngestConfig) {
    private val bySender = mutableMapOf<String, ArrayDeque<ExtractionExample>>()

    fun forSender(sender: String): List<ExtractionExample> =
        bySender[Senders.key(sender, config.regions)]?.toList().orEmpty()

    fun remember(message: RawMessage, extraction: ExtractedTransaction) {
        val receivedOn = message.receivedAt.toLocalDateTime(config.zone).date
        val answer =
            LlmExtractionReader.printed(message.body, extraction, receivedOn, config.regions.gluedAmountMarkers)
                ?: return
        val list = bySender.getOrPut(Senders.key(message.sender, config.regions)) { ArrayDeque() }
        list.addFirst(ExtractionExample(message.body, answer))
        while (list.size > config.examplesPerSender) list.removeLast()
    }
}
