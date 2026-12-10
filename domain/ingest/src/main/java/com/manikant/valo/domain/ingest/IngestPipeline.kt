package com.manikant.valo.domain.ingest

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.ingest.learned.LearnedTemplates
import com.manikant.valo.domain.ingest.llm.ExtractionExample
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtractionReader
import com.manikant.valo.domain.ingest.llm.LlmExtractor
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
 *
 * Confirming a review item ([confirm]) can teach a learned template. Calls are serialised by a
 * lock, so one pipeline can be shared; its state (learned templates, review items, balance
 * chains, seen ids) lives in memory, seeded through the constructor by whoever persists it.
 */
class IngestPipeline(
    private val config: IngestConfig = IngestConfig(),
    learnedTemplates: Collection<LearnedTemplate> = emptyList(),
    private val llmExtractor: LlmExtractor? = null,
    private val llmClassifier: LlmClassifier? = null,
    processedIds: Collection<String> = emptyList(),
) {
    private val classifier = MessageClassifier()
    private val templates = TemplateParser(IngestConfig.fraction(config.templateConfidencePercent), config.currency)
    private val learned = LearnedTemplates(
        learnedTemplates,
        IngestConfig.fraction(config.learnedConfidencePercent),
        config.currency,
    )
    private val validator = ExtractionValidator(config)
    private val seen = processedIds.toHashSet()
    private val examples = ExampleStore(config)
    private val lock = Mutex()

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

    /** Confirms a review item; see [ReviewQueue.confirm]. Its balance then counts for later checks. */
    suspend fun confirm(itemId: String, correction: ExtractedTransaction? = null): Confirmation = lock.withLock {
        val confirmation = reviewQueue.confirm(itemId, correction)
        val (message, extraction) = confirmation.captured
        validator.record(message, extraction)
        examples.remember(message, extraction)
        confirmation
    }

    /** The user says the item moved no money. */
    suspend fun dismiss(itemId: String): ReviewItem = lock.withLock { reviewQueue.dismiss(itemId) }

    private suspend fun classify(message: RawMessage): Classification {
        val byRules = classifier.classify(message)
        val byModel = if (byRules.certain) null else llmClassifier?.classify(message)
        return if (byModel == null) {
            byRules
        } else {
            byRules.copy(messageClass = byModel, rule = "llm", certain = true, mayBeTransaction = false)
        }
    }

    private fun notice(message: RawMessage, classification: Classification, receivedOn: LocalDate): IngestResult =
        when (val match = templates.parse(message, receivedOn)) {
            is TemplateMatch.Notice -> IngestResult.Notice(message, match.notice, classification)
            else -> IngestResult.Dropped(message, classification)
        }

    /** A parser's reading of a transaction message, or why there is none. */
    private sealed interface Reading {
        class Parsed(val extraction: ExtractedTransaction, val learnedTemplateId: String?) : Reading

        class Failed(val reason: ReviewReason) : Reading
    }

    private suspend fun read(message: RawMessage, classification: Classification, receivedOn: LocalDate): IngestResult =
        when (val reading = reading(message, receivedOn)) {
            is Reading.Failed -> review(ReviewItem(message, null, setOf(reading.reason)), classification)
            is Reading.Parsed -> validate(message, reading, classification)
        }

    /** Learned templates first, then the built-in ones, then the model. */
    private suspend fun reading(message: RawMessage, receivedOn: LocalDate): Reading {
        val byLearned = learned.parse(message, receivedOn)
        val byTemplate = if (byLearned != null) null else templates.parse(message, receivedOn)
        return when {
            byLearned != null -> Reading.Parsed(byLearned.extraction, byLearned.template.id)
            byTemplate is TemplateMatch.Transaction -> Reading.Parsed(byTemplate.extraction, null)
            else -> byModel(message, receivedOn)
        }
    }

    private suspend fun byModel(message: RawMessage, receivedOn: LocalDate): Reading {
        val answer = llmExtractor?.extract(ExtractionRequest(message, examples.forSender(message.sender)))
        val confidence = IngestConfig.fraction(config.llmConfidencePercent)
        val read = answer?.let { LlmExtractionReader.read(message, it, receivedOn, confidence, config.currency) }
        return when (read) {
            null -> Reading.Failed(ReviewReason.NO_PARSER)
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

            validation.accepted -> {
                validator.record(message, validation.extraction)
                IngestResult.Accepted(CapturedTransaction(message, validation.extraction), classification)
            }

            else -> review(
                ReviewItem(message, validation.extraction, validation.reasons, reading.learnedTemplateId),
                classification,
            )
        }
    }

    private fun review(item: ReviewItem, classification: Classification): IngestResult {
        reviewQueue.add(item)
        return IngestResult.NeedsReview(item, classification)
    }
}

/** The last few confirmed readings per sender, as few-shot examples for the [LlmExtractor] (PROJECT §8). */
internal class ExampleStore(private val config: IngestConfig) {
    private val bySender = mutableMapOf<String, ArrayDeque<ExtractionExample>>()

    fun forSender(sender: String): List<ExtractionExample> = bySender[Senders.key(sender)]?.toList().orEmpty()

    fun remember(message: RawMessage, extraction: ExtractedTransaction) {
        val receivedOn = message.receivedAt.toLocalDateTime(config.zone).date
        val answer = LlmExtractionReader.printed(message.body, extraction, receivedOn) ?: return
        val list = bySender.getOrPut(Senders.key(message.sender)) { ArrayDeque() }
        list.addFirst(ExtractionExample(message.body, answer))
        while (list.size > config.examplesPerSender) list.removeLast()
    }
}
