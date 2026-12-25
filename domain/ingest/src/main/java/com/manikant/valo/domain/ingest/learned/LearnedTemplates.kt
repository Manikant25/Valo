package com.manikant.valo.domain.ingest.learned

import com.manikant.valo.core.common.digest.Sha256
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.text.AmountText
import com.manikant.valo.domain.ingest.text.DateText
import com.manikant.valo.domain.ingest.text.MessageCurrencies
import com.manikant.valo.domain.ingest.text.Optional
import com.manikant.valo.domain.ingest.text.Senders
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate

/** A learned template's reading of a message. */
data class LearnedMatch(val template: LearnedTemplate, val extraction: ExtractedTransaction)

/**
 * Templates learned from verified extractions (PROJECT §8: "the LLM teaches the parser"), stored
 * and looked up by sender, so later messages in the same format parse without a model.
 *
 * How one verified extraction becomes a template (ported from the S1 prototype,
 * `evals/spikes/templates.py`): each extracted value is found in the text and replaced by a typed
 * named group; the rest is kept literally, with digit runs (times, helplines) generalised to
 * `\d+`. A later message matches only if the whole of it matches. If any verified value can't be
 * found in the text, nothing is learned: there is nothing safe to generalise.
 *
 * [LearnedTemplate.fieldMap] maps group names to extraction field names (`account` →
 * `account_last4`). The fixed direction and kind are stored there too, under keys that can't be
 * group names: `=direction` and `=kind`. The kind is kept only when the template's literal words
 * give it away (a "refund", "failed", "reversed", "interest", "EMI", "ATM"… wording); otherwise
 * the template says purchase or income and the ledger's KindClassifier decides, because one
 * format carries many kinds (a credit alert is income, a refund or a transfer from yourself).
 *
 * Not thread-safe: the pipeline calls it under its lock.
 */
class LearnedTemplates(
    initial: Collection<LearnedTemplate> = emptyList(),
    private val confidence: Float = DEFAULT_CONFIDENCE,
    /**
     * What the amounts a template reads are in: the currency printed next to them (a template
     * learned from a dollar alert keeps its `$`), else the home currency.
     */
    private val currencies: MessageCurrencies,
    /** The active region packs: their sender scheme keys the templates, their markers find amounts. */
    private val regions: ActiveRegions = ActiveRegions.NONE,
) {
    /** A stored template, ready to match: its regex, and the direction and kind it always reads. */
    private class Compiled(val template: LearnedTemplate, val regex: Regex, val direction: Direction, val kind: TxnKind)

    private val bySender = linkedMapOf<String, MutableList<Compiled>>()

    init {
        initial.forEach(::put)
    }

    /** Every template, by sender, most verified first. */
    val all: List<LearnedTemplate> get() = bySender.values.flatMap { list -> list.map { it.template } }

    /** The template [verified] teaches for [message]'s sender: a new one, or an existing one verified once more. */
    fun learn(message: RawMessage, verified: ExtractedTransaction, receivedOn: LocalDate): LearnedTemplate? {
        val derived = derive(message, verified, receivedOn, regions) ?: return null
        val existing = bySender[derived.senderHeader]?.firstOrNull { it.template.id == derived.id }?.template
        val template = existing?.let { it.copy(verifiedCount = it.verifiedCount + 1) } ?: derived
        put(template)
        return template
    }

    /** The first of the sender's templates (most verified first) that reads the whole message. */
    fun parse(message: RawMessage, receivedOn: LocalDate): LearnedMatch? {
        val text = message.body.trim()
        return bySender[Senders.key(message.sender, regions)].orEmpty().firstNotNullOfOrNull { compiled ->
            compiled.regex.matchEntire(text)?.let { read(compiled, it, message, receivedOn) }
                ?.let { LearnedMatch(compiled.template, it) }
        }
    }

    /** The user (or a later check) confirmed what [templateId] read once more. */
    fun verified(templateId: String): LearnedTemplate? {
        val found = all.firstOrNull { it.id == templateId } ?: return null
        return found.copy(verifiedCount = found.verifiedCount + 1).also(::put)
    }

    /** Drops a template the user says reads messages wrongly. */
    fun forget(templateId: String) {
        bySender.values.forEach { list -> list.removeAll { it.template.id == templateId } }
    }

    /** Stores [template]; one whose direction or kind doesn't read (a corrupted row) is ignored. */
    private fun put(template: LearnedTemplate) {
        val direction = Direction.entries.firstOrNull { it.name == template.fieldMap[DIRECTION_KEY] }
        val kind = TxnKind.entries.firstOrNull { it.name == template.fieldMap[KIND_KEY] }
        val regex = runCatching { Regex(template.pattern) }.getOrNull()
        val list = bySender.getOrPut(template.senderHeader) { mutableListOf() }
        list.removeAll { it.template.id == template.id }
        if (direction != null && kind != null && regex != null) list += Compiled(template, regex, direction, kind)
        list.sortWith(compareByDescending<Compiled> { it.template.verifiedCount }.thenBy { it.template.id })
    }

    private fun read(
        compiled: Compiled,
        match: MatchResult,
        message: RawMessage,
        receivedOn: LocalDate,
    ): ExtractedTransaction? {
        val groups = compiled.template.fieldMap.filterKeys { !it.startsWith(CONSTANT) }
            .entries.associate { (group, field) -> field to match.groups[group] }
        val fields = groups.mapValues { it.value?.value?.trim() }
        val amount = groups[Field.AMOUNT]?.let { money(match.value, it) }?.takeUnless { it.isZero }
        val balanceGroup = groups[Field.BALANCE]
        val balance = if (balanceGroup == null) Optional(null) else money(match.value, balanceGroup)?.let(::Optional)
        val date = Optional.read(fields[Field.DATE]) { DateText.parse(it, receivedOn) }
        if (amount == null || balance == null || date == null) return null
        return ExtractedTransaction(
            rawMessageId = message.id,
            kind = compiled.kind,
            amount = amount,
            direction = compiled.direction,
            accountLast4 = fields[Field.ACCOUNT],
            merchant = fields[Field.MERCHANT]?.ifEmpty { null },
            refNo = fields[Field.REF],
            balance = balance.value,
            date = date.value,
            parsedBy = ParsedBy.LEARNED_TEMPLATE,
            confidence = confidence,
        )
    }

    /** A captured amount in the currency printed next to it in [text]; `null` when that stays ambiguous. */
    private fun money(text: String, group: MatchGroup): Money? =
        currencies.at(text, group.range)?.let { AmountText.parse(group.value.trim(), it) }

    /** Extraction field names, as in the extraction schema. */
    internal object Field {
        const val AMOUNT = "amount"
        const val BALANCE = "balance"
        const val DATE = "date"
        const val ACCOUNT = "account_last4"
        const val MERCHANT = "merchant"
        const val REF = "ref_no"
    }

    companion object {
        const val DEFAULT_CONFIDENCE = 0.9f

        private const val CONSTANT = "="
        const val DIRECTION_KEY = "${CONSTANT}direction"
        const val KIND_KEY = "${CONSTANT}kind"

        private const val ID_PREFIX = "lt-"
        private const val ID_HEX_LENGTH = 24

        /** The template one verified extraction of [message] teaches, or `null` if a value isn't in the text. */
        fun derive(
            message: RawMessage,
            verified: ExtractedTransaction,
            receivedOn: LocalDate,
            regions: ActiveRegions,
        ): LearnedTemplate? {
            val text = message.body.trim()
            val slots = SlotFinder(text, receivedOn, regions.gluedAmountMarkers).find(verified) ?: return null
            val pattern = StringBuilder()
            var position = 0
            slots.forEach { slot ->
                pattern.append(literal(text.substring(position, slot.range.first)))
                pattern.append("(?<${slot.group}>${slot.regex})")
                position = slot.range.last + 1
            }
            pattern.append(literal(text.substring(position)))
            val fixedWords = slots.foldRight(text) { slot, rest -> rest.removeRange(slot.range) }
            val sender = Senders.key(message.sender, regions)
            val source = pattern.toString()
            return LearnedTemplate(
                id = ID_PREFIX + Sha256.hex("$sender\u0000$source").take(ID_HEX_LENGTH),
                senderHeader = sender,
                pattern = source,
                fieldMap = slots.associate { it.group to it.field } + mapOf(
                    DIRECTION_KEY to verified.direction.name,
                    KIND_KEY to KindWords.kindFor(verified.kind, verified.direction, fixedWords).name,
                ),
                verifiedCount = 1,
            )
        }

        private val DIGITS = Regex("""\d+""")

        /** Literal text, with every run of digits generalised (times, helplines, masked prefixes). */
        private fun literal(segment: String): String {
            val out = StringBuilder()
            var position = 0
            DIGITS.findAll(segment).forEach { run ->
                if (run.range.first > position) out.append(Regex.escape(segment.substring(position, run.range.first)))
                out.append("""\d+""")
                position = run.range.last + 1
            }
            if (position < segment.length) out.append(Regex.escape(segment.substring(position)))
            return out.toString()
        }
    }
}
