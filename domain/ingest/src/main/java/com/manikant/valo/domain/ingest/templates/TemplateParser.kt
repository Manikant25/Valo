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

    /**
     * @property senderVerified `false` when the text is the format's but the SMS came from a
     *   sender the format's pack doesn't expect for it: the reading waits for the user.
     */
    data class Transaction(
        override val formatId: String,
        val extraction: ExtractedTransaction,
        val senderVerified: Boolean = true,
    ) : TemplateMatch

    /** Notices are read from verified senders only. */
    data class Notice(override val formatId: String, val notice: MessageNotice) : TemplateMatch
}

/**
 * Deterministic parsing of the active region packs' formats, keyed by pack, channel and format.
 * A template only matches the whole message, and every field it captures must read cleanly: an
 * amount through [AmountText] (integer [com.manikant.valo.core.common.money.Money], never a
 * float), a date through [DateText]. Anything that doesn't read is no match rather than a guess.
 * A pack's formats are written for its region, so an amount is in the pack's own currency
 * ([com.manikant.valo.domain.regions.RegionDefaults.currencyCode]) unless the format captures a
 * `currency` group (a card spend abroad prints "EUR 42.50"): then it is in that ISO 4217 currency,
 * and an unknown code is no match. The balance stays in the pack's currency (a card's available
 * limit is in its own currency whatever was spent). The user's home currency plays no part.
 *
 * **Sender verification.** An SMS reading counts only from a sender the format's own pack
 * verifies: one its [com.manikant.valo.domain.regions.SenderScheme] reads and lets send alerts,
 * and, for a real bank's format, one of that bank's sender codes as the scheme matches them
 * ([com.manikant.valo.domain.regions.SenderScheme.sentBy]), whatever prefix or suffix it adds.
 * Shared text and app notifications (filtered by posting package) count as verified. When no
 * verified sender's format reads an SMS, a format read from any other sender (a phone number,
 * an unknown ID, a promotional header, another bank's code) is returned with
 * [TemplateMatch.Transaction.senderVerified] `false`: a perfectly formatted "bank" SMS from an
 * unexpected sender is not trusted, it goes to the user. Notices are never read from one.
 *
 * When formats of two packs read one message, that's a tie: no template reads it, and the model
 * or the user decides. With no pack active, nothing matches.
 */
class TemplateParser(private val regions: ActiveRegions, private val confidence: Float = DEFAULT_CONFIDENCE) {
    /** Each pack's own currency, by pack id. */
    private val currencies: Map<String, Currency> =
        regions.packs.associate { it.id to Currency.of(it.defaults.currencyCode) }

    /** The catalogue format ids this parser knows. */
    val formatIds: List<String> get() = regions.packs.flatMap { pack -> pack.formats.map { it.formatId } }

    /** [receivedOn] is the local date the message arrived, for dates printed without a year. */
    fun parse(message: RawMessage, receivedOn: LocalDate): TemplateMatch? {
        val verified = matches(message, receivedOn) { pack, format -> accepts(pack, format, message) }
        if (verified.isNotEmpty() || message.sourceType != SourceType.SMS) return verified.singleOrNull()
        val unverified = matches(message, receivedOn) { pack, format ->
            format.channel == Channel.SMS && format.shape is Shape.Transaction &&
                !verified(pack, format, message.sender)
        }
        return (unverified.singleOrNull() as? TemplateMatch.Transaction)?.copy(senderVerified = false)
    }

    /** Each pack's first format that [accepts] and that reads the message: more than one is a tie. */
    private fun matches(
        message: RawMessage,
        receivedOn: LocalDate,
        accepts: (RegionPack, MessageFormat) -> Boolean,
    ): List<TemplateMatch> {
        val text = message.body.trim()
        return regions.packs.mapNotNull { pack ->
            pack.formats.asSequence()
                .filter { accepts(pack, it) }
                .mapNotNull { format ->
                    format.match(text)?.let { read(format, it, message, receivedOn, currencies.getValue(pack.id)) }
                }
                .firstOrNull()
        }
    }

    private fun accepts(pack: RegionPack, format: MessageFormat, message: RawMessage): Boolean =
        when (message.sourceType) {
            SourceType.SHARE -> true
            SourceType.SMS -> format.channel == Channel.SMS && verified(pack, format, message.sender)
            SourceType.NOTIFICATION -> format.channel == Channel.APP
            SourceType.STATEMENT, SourceType.QUICK_ADD -> false
        }

    /**
     * A sender the pack's scheme reads and lets send alerts, and the format's own bank when the
     * format belongs to one.
     */
    private fun verified(pack: RegionPack, format: MessageFormat, sender: String): Boolean {
        val code = pack.senders.code(sender) ?: return false
        return pack.senders.sendsAlerts(sender) &&
            (format.senders.isEmpty() || pack.senders.sentBy(code, format.senders))
    }

    private fun read(
        template: MessageFormat,
        groups: Groups,
        message: RawMessage,
        receivedOn: LocalDate,
        currency: Currency,
    ): TemplateMatch? = when (val shape = template.shape) {
        is Shape.Transaction -> transaction(shape, groups, message, receivedOn, currency)
            ?.let { TemplateMatch.Transaction(template.formatId, it) }

        Shape.CardStatement -> cardStatement(groups, receivedOn, currency)?.let {
            TemplateMatch.Notice(template.formatId, it)
        }

        Shape.UpcomingMandateDebit -> mandate(groups, receivedOn, currency)?.let {
            TemplateMatch.Notice(template.formatId, it)
        }
    }

    private fun transaction(
        shape: Shape.Transaction,
        groups: Groups,
        message: RawMessage,
        receivedOn: LocalDate,
        currency: Currency,
    ): ExtractedTransaction? {
        // An unknown code reads as no amount, so no match.
        val spentIn = groups["currency"].let { code -> if (code == null) currency else Currency.forCode(code) }
        val amount = spentIn?.let { groups["amount"]?.let { printed -> AmountText.parse(printed, it) } }
            ?.takeUnless { it.isZero }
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

    private fun cardStatement(groups: Groups, receivedOn: LocalDate, currency: Currency): MessageNotice.CardStatement? {
        val total = AmountText.parse(groups.required("total"), currency)
        val min = AmountText.parse(groups.required("min"), currency)
        val due = DateText.parse(groups.required("due"), receivedOn)?.takeIf { it >= receivedOn }
        return if (total != null && min != null && due != null) {
            MessageNotice.CardStatement(groups.required("account"), receivedOn, total, min, due)
        } else {
            null
        }
    }

    private fun mandate(
        groups: Groups,
        receivedOn: LocalDate,
        currency: Currency,
    ): MessageNotice.UpcomingMandateDebit? {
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
