package com.manikant.valo.domain.ingest.review

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.ingest.learned.LearnedTemplates
import com.manikant.valo.domain.ledger.CapturedTransaction
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * One message waiting for the user: "please confirm" (PROJECT §8).
 *
 * @property proposal what a parser read, if anything; the user confirms or corrects it.
 * @property learnedTemplateId set when a learned template read [proposal]: confirming it counts
 *   as one more verification of that template.
 */
data class ReviewItem(
    val message: RawMessage,
    val proposal: ExtractedTransaction?,
    val reasons: Set<ReviewReason>,
    val learnedTemplateId: String? = null,
) {
    /** The message id: one item per message. */
    val id: String get() = message.id
}

/** A confirmed item: the transaction for the ledger and the template it taught, if any. */
data class Confirmation(val captured: CapturedTransaction, val learned: LearnedTemplate?)

/**
 * The review queue's domain logic. Low-confidence readings, readings that failed validation and
 * transaction-like messages nobody could read wait here with their reasons. Confirming one:
 * - turns it into a [CapturedTransaction] at full confidence (marked [ParsedBy.USER] when the
 *   user changed or entered the fields);
 * - teaches a [LearnedTemplate] for the sender's format, or counts one more verification of the
 *   learned template that read it, so the next message in that format needs nobody.
 *
 * Built-in template readings teach nothing: a built-in template already knows the format.
 * An item from an unexpected sender ([ReviewReason.UNEXPECTED_SENDER]) teaches nothing either,
 * unless the user asks to remember the sender: then it teaches a learned template for that sender
 * and format, and learned templates run before the built-in ones, so the sender's next message
 * in that format counts on its own.
 * Dismissing an item means it moved no money. The rough review UI comes with the debug screens.
 * Not thread-safe: the pipeline calls it under its lock.
 */
class ReviewQueue(private val learned: LearnedTemplates, private val zone: TimeZone) {

    private val items = linkedMapOf<String, ReviewItem>()

    /** Waiting items, oldest message first. */
    val pending: List<ReviewItem> get() = items.values.sortedWith(compareBy({ it.message.receivedAt }, { it.id }))

    operator fun get(id: String): ReviewItem? = items[id]

    fun add(item: ReviewItem) {
        items[item.id] = item
    }

    /**
     * Confirms item [id] as proposed, or as [correction] when the user changed or entered the
     * fields. [rememberSender] matters only for an item from an unexpected sender: the user
     * trusts that sender for this format from now on. Throws if there is no such item, or
     * nothing to confirm.
     */
    fun confirm(id: String, correction: ExtractedTransaction? = null, rememberSender: Boolean = false): Confirmation {
        val item = requireNotNull(items[id]) { "no review item $id" }
        val proposal = item.proposal
        val confirmed = when {
            correction != null -> correction.copy(rawMessageId = id, parsedBy = ParsedBy.USER, confidence = 1f)
            proposal != null -> proposal.copy(confidence = 1f)
            else -> throw IllegalArgumentException("review item $id has no proposal: pass the user's fields")
        }
        val receivedOn = item.message.receivedAt.toLocalDateTime(zone).date
        val template = when {
            ReviewReason.UNEXPECTED_SENDER in item.reasons ->
                if (rememberSender) learned.learn(item.message, confirmed, receivedOn) else null

            correction == null && item.learnedTemplateId != null -> learned.verified(item.learnedTemplateId)

            correction == null && confirmed.parsedBy == ParsedBy.TEMPLATE -> null

            else -> learned.learn(item.message, confirmed, receivedOn)
        }
        items.remove(id)
        return Confirmation(CapturedTransaction(item.message, confirmed), template)
    }

    /** Takes item [id] out without a verdict: the pipeline is about to read it again. */
    internal fun remove(id: String): ReviewItem? = items.remove(id)

    /** The user says item [id] moved no money. */
    fun dismiss(id: String): ReviewItem = requireNotNull(items.remove(id)) { "no review item $id" }
}
