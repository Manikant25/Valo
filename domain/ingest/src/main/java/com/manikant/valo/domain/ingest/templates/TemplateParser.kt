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
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.regions.RegionPack
import com.manikant.valo.domain.regions.formats.Channel
import com.manikant.valo.domain.regions.formats.Groups
import com.manikant.valo.domain.regions.formats.MessageFormat
import com.manikant.valo.domain.regions.formats.Shape
import kotlinx.datetime.LocalDate

/** What a built-in template read from a message. */
sealed interface TemplateMatch {
    /** The catalogue format id (`evals/formats/catalogue.json`) of the template that matched. */
    val formatId: String

    data class Transaction(override val formatId: String, val extraction: ExtractedTransaction) : TemplateMatch

    data class Notice(override val formatId: String, val notice: MessageNotice) : TemplateMatch
}

/**
 * Deterministic parsing of the active region packs' formats, keyed by pack, channel and format.
 * A template only matches the whole message, and every field it captures must read cleanly: an
 * amount through [AmountText] (integer [com.manikant.valo.core.common.money.Money], never a
 * float), a date through [DateText]. Anything that doesn't read is no match rather than a guess.
 *
 * SMS formats match only messages from a sender the format's own pack recognises (or text the
 * user shared): a perfectly formatted "bank" SMS from a phone number is not trusted. A real
 * bank's format matches only that bank's sender code, whatever prefix or suffix the scheme adds.
 * When formats of two packs read one message, that's a tie: no template reads it, and the model
 * or the user decides. With no pack active, nothing matches.
 */
class TemplateParser(
    private val regions: ActiveRegions,
    private val confidence: Float = DEFAULT_CONFIDENCE,
    private val currency: Currency = Currency.INR,
) {
    /** The catalogue format ids this parser knows. */
    val formatIds: List<String> get() = regions.packs.flatMap { pack -> pack.formats.map { it.formatId } }

    /** [receivedOn] is the local date the message arrived, for dates printed without a year. */
    fun parse(message: RawMessage, receivedOn: LocalDate): TemplateMatch? {
        val text = message.body.trim()
        val byPack = regions.packs.mapNotNull { pack ->
            pack.formats.asSequence()
                .filter { accepts(pack, it, message) }
                .mapNotNull { format -> format.match(text)?.let { read(format, it, message, receivedOn) } }
                .firstOrNull()
        }
        return byPack.singleOrNull()
    }

    private fun accepts(pack: RegionPack, format: MessageFormat, message: RawMessage): Boolean =
        when (message.sourceType) {
            SourceType.SHARE -> true
            SourceType.SMS -> format.channel == Channel.SMS && fromBank(pack, format, message.sender)
            SourceType.NOTIFICATION -> format.channel == Channel.APP
            SourceType.STATEMENT, SourceType.QUICK_ADD -> false
        }

    /** A sender the pack recognises, and the format's own bank when the format belongs to one. */
    private fun fromBank(pack: RegionPack, format: MessageFormat, sender: String): Boolean {
        val code = pack.senders.code(sender) ?: return false
        return format.senders.isEmpty() || code in format.senders
    }

    private fun read(
        template: MessageFormat,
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
