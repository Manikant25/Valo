package com.manikant.valo.domain.ingest.templates

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ingest.MessageNotice
import com.manikant.valo.domain.ingest.text.AmountText
import com.manikant.valo.domain.ingest.text.DateText
import com.manikant.valo.domain.ingest.text.Optional
import com.manikant.valo.domain.ingest.text.Senders
import kotlinx.datetime.LocalDate

/** What a built-in template read from a message. */
sealed interface TemplateMatch {
    /** The catalogue format id (`evals/formats/catalogue.json`) of the template that matched. */
    val formatId: String

    data class Transaction(override val formatId: String, val extraction: ExtractedTransaction) : TemplateMatch

    data class Notice(override val formatId: String, val notice: MessageNotice) : TemplateMatch
}

/**
 * Deterministic parsing of the known formats ([BuiltInTemplates]), keyed by channel and format.
 * A template only matches the whole message, and every field it captures must read cleanly: an
 * amount through [AmountText] (integer [com.manikant.valo.core.common.money.Money], never a
 * float), a date through [DateText]. Anything that doesn't read is no match rather than a guess.
 *
 * SMS formats match only messages from a registered sender header (or text the user shared):
 * a perfectly formatted "bank" SMS from a phone number is not trusted. A real bank's format
 * matches only that bank's header, whatever operator prefix or type suffix it carries.
 */
class TemplateParser(
    private val confidence: Float = DEFAULT_CONFIDENCE,
    private val currency: Currency = Currency.INR,
) {
    /** The catalogue format ids this parser knows. */
    val formatIds: List<String> get() = BuiltInTemplates.ALL.map { it.formatId }

    /** [receivedOn] is the local date the message arrived, for dates printed without a year. */
    fun parse(message: RawMessage, receivedOn: LocalDate): TemplateMatch? {
        val text = message.body.trim()
        return BuiltInTemplates.ALL.asSequence()
            .filter { accepts(it, message) }
            .mapNotNull { template -> template.match(text)?.let { read(template, it, message, receivedOn) } }
            .firstOrNull()
    }

    private fun accepts(template: BuiltInTemplate, message: RawMessage): Boolean = when (message.sourceType) {
        SourceType.SHARE -> true
        SourceType.SMS -> template.channel == Channel.SMS && fromBank(template, message.sender)
        SourceType.NOTIFICATION -> template.channel == Channel.APP
        SourceType.STATEMENT, SourceType.QUICK_ADD -> false
    }

    /** A registered header, and the format's own bank when the format belongs to one. */
    private fun fromBank(template: BuiltInTemplate, sender: String): Boolean {
        val code = Senders.headerCode(sender) ?: return false
        return template.senders.isEmpty() || code in template.senders
    }

    private fun read(
        template: BuiltInTemplate,
        groups: Groups,
        message: RawMessage,
        receivedOn: LocalDate,
    ): TemplateMatch? = when (val shape = template.shape) {
        is Shape.Transaction -> transaction(shape, groups, message, receivedOn)
            ?.let { TemplateMatch.Transaction(template.formatId, it) }

        Shape.CardStatement -> cardStatement(groups, receivedOn)?.let {
            TemplateMatch.Notice(template.formatId, it)
        }

        Shape.UpcomingMandateDebit -> mandate(groups, receivedOn)?.let {
            TemplateMatch.Notice(template.formatId, it)
        }
    }

    private fun transaction(
        shape: Shape.Transaction,
        groups: Groups,
        message: RawMessage,
        receivedOn: LocalDate,
    ): ExtractedTransaction? {
        val amount = groups["amount"]?.let { AmountText.parse(it, currency) }?.takeUnless { it.isZero }
        val balance = Optional.read(groups["balance"]) { AmountText.parse(it, currency) }
        val date = Optional.read(groups["date"]) { DateText.parse(it, receivedOn) }
        if (amount == null || balance == null || date == null) return null
        return ExtractedTransaction(
            rawMessageId = message.id,
            kind = shape.kind(groups),
            amount = amount,
            direction = shape.direction,
            accountLast4 = groups["account"],
            merchant = groups["merchant"]?.ifEmpty { null },
            refNo = groups["ref"],
            balance = balance.value,
            date = date.value,
            parsedBy = ParsedBy.TEMPLATE,
            confidence = confidence,
        )
    }

    private fun cardStatement(groups: Groups, receivedOn: LocalDate): MessageNotice.CardStatement? {
        val total = AmountText.parse(groups.required("total"), currency)
        val min = AmountText.parse(groups.required("min"), currency)
        val due = DateText.parse(groups.required("due"), receivedOn)?.takeIf { it >= receivedOn }
        return if (total != null && min != null && due != null) {
            MessageNotice.CardStatement(groups.required("account"), receivedOn, total, min, due)
        } else {
            null
        }
    }

    private fun mandate(groups: Groups, receivedOn: LocalDate): MessageNotice.UpcomingMandateDebit? {
        val amount = AmountText.parse(groups.required("amount"), currency)
        val due = DateText.parse(groups.required("due"), receivedOn)
        return if (amount != null && due != null) {
            val (account, payee, ref) = listOf("account", "merchant", "mandate").map(groups::required)
            MessageNotice.UpcomingMandateDebit(amount, account, payee, due, ref)
        } else {
            null
        }
    }

    companion object {
        const val DEFAULT_CONFIDENCE = 0.95f
    }
}
