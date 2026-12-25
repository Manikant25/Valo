package com.manikant.valo.feature.debug.impl.playground

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.llm.LlmExtractionReader
import com.manikant.valo.domain.ingest.templates.TemplateMatch
import com.manikant.valo.domain.ingest.text.AmountText
import com.manikant.valo.domain.ingest.text.DateText
import com.manikant.valo.domain.ingest.text.MessageCurrencies
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.util.Locale
import kotlin.math.absoluteValue

/** The S1 extraction schema's fields, in its order. */
internal enum class ExtractField(val key: String) {
    IsTxn("is_txn"),
    Kind("kind"),
    Amount("amount"),
    Direction("direction"),
    AccountLast4("account_last4"),
    Merchant("merchant"),
    RefNo("ref_no"),
    Balance("balance"),
    Date("date"),
}

/**
 * One field from the model, the template parser and the generator's truth, each normalised the
 * same way (amounts in rupees with paise, dates as ISO), so equal values mean the same thing.
 */
internal data class FieldRow(val field: ExtractField, val model: String?, val template: String?, val truth: String?)

/** What the pipeline's reader (`LlmExtractionReader`) would make of the model's answer. */
internal sealed interface PipelineReading {
    data object Read : PipelineReading

    data object NotTransaction : PipelineReading

    data class Unreadable(val field: String) : PipelineReading
}

/** What the template parser did with the message. */
internal sealed interface TemplateOutcome {
    data class Transaction(val formatId: String) : TemplateOutcome

    /** A statement or AutoPay notice: no money moved. */
    data class Notice(val formatId: String) : TemplateOutcome

    data object NoMatch : TemplateOutcome
}

internal data class ExtractionComparison(
    /** The model's reply is a JSON object. */
    val validJson: Boolean,
    val rows: List<FieldRow>,
    val reading: PipelineReading?,
    val template: TemplateOutcome,
    val hasTruth: Boolean,
) {
    /** Fields where the model agrees with the truth; null without truth. */
    val modelCorrect: Int? get() = if (hasTruth) rows.count { it.model == it.truth } else null

    val templateCorrect: Int? get() =
        if (hasTruth && template !is TemplateOutcome.NoMatch) rows.count { it.template == it.truth } else null

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Compares the model's [raw] reply for [message] with the template parser's [template] match
         * and, for a generator message, its [truth] (amounts in paise, dates ISO).
         */
        fun compare(
            raw: String,
            message: RawMessage,
            receivedOn: LocalDate,
            template: TemplateMatch?,
            truth: JsonObject?,
        ): ExtractionComparison {
            val answer = parseObject(raw)
            val templateFields = when (template) {
                is TemplateMatch.Transaction -> fields(template.extraction)
                is TemplateMatch.Notice -> mapOf(ExtractField.IsTxn to "false")
                null -> emptyMap()
            }
            val rows = ExtractField.entries.map { field ->
                FieldRow(
                    field = field,
                    model = answer?.let { modelValue(field, it[field.key], receivedOn) },
                    template = templateFields[field],
                    truth = truth?.let { truthValue(field, it[field.key]) },
                )
            }
            return ExtractionComparison(
                validJson = answer != null,
                rows = rows,
                reading = answer?.let { reading(it, message, receivedOn) },
                template = when (template) {
                    is TemplateMatch.Transaction -> TemplateOutcome.Transaction(template.formatId)
                    is TemplateMatch.Notice -> TemplateOutcome.Notice(template.formatId)
                    null -> TemplateOutcome.NoMatch
                },
                hasTruth = truth != null,
            )
        }

        /** The reply as a JSON object, or null. Constrained decoding should always give one. */
        fun parseObject(raw: String): JsonObject? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return runCatching { json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject }.getOrNull()
        }

        private fun modelValue(field: ExtractField, value: JsonElement?, receivedOn: LocalDate): String? {
            val primitive = value.primitiveOrNull() ?: return null
            val text = primitive.content.trim()
            return when (field) {
                ExtractField.IsTxn -> primitive.booleanOrNull?.toString() ?: text
                ExtractField.Amount, ExtractField.Balance -> AmountText.parse(text)?.let(::rupees) ?: text
                ExtractField.Date -> DateText.parse(text, receivedOn)?.toString() ?: text
                else -> text
            }
        }

        private fun truthValue(field: ExtractField, value: JsonElement?): String? {
            val primitive = value.primitiveOrNull() ?: return null
            return when (field) {
                ExtractField.Amount, ExtractField.Balance -> primitive.longOrNull?.let(::rupees) ?: primitive.content
                else -> primitive.content.trim()
            }
        }

        private fun fields(extraction: ExtractedTransaction): Map<ExtractField, String?> = mapOf(
            ExtractField.IsTxn to "true",
            ExtractField.Kind to extraction.kind.name,
            ExtractField.Amount to rupees(extraction.amount),
            ExtractField.Direction to extraction.direction.name,
            ExtractField.AccountLast4 to extraction.accountLast4,
            ExtractField.Merchant to extraction.merchant,
            ExtractField.RefNo to extraction.refNo,
            ExtractField.Balance to extraction.balance?.let(::rupees),
            ExtractField.Date to extraction.date?.toString(),
        )

        private fun reading(answer: JsonObject, message: RawMessage, receivedOn: LocalDate): PipelineReading {
            fun text(key: String) = answer[key].primitiveOrNull()?.content
            val extraction = LlmExtraction(
                isTxn = answer[ExtractField.IsTxn.key].primitiveOrNull()?.booleanOrNull == true,
                kind = text("kind")?.let { name -> TxnKind.entries.firstOrNull { it.name == name } },
                amount = text("amount"),
                direction = text("direction")?.let { name -> Direction.entries.firstOrNull { it.name == name } },
                accountLast4 = text("account_last4"),
                merchant = text("merchant"),
                refNo = text("ref_no"),
                balance = text("balance"),
                date = text("date"),
            )
            return when (
                val result = LlmExtractionReader.read(
                    message,
                    extraction,
                    receivedOn,
                    READER_CONFIDENCE,
                    READER_CURRENCIES,
                )
            ) {
                is LlmExtractionReader.Result.Read -> PipelineReading.Read
                LlmExtractionReader.Result.NotTransaction -> PipelineReading.NotTransaction
                is LlmExtractionReader.Result.Unreadable -> PipelineReading.Unreadable(result.field)
            }
        }

        private fun JsonElement?.primitiveOrNull(): JsonPrimitive? =
            if (this == null || this is JsonNull) null else this as? JsonPrimitive

        private fun rupees(money: Money): String = rupees(money.minor)

        private fun rupees(paise: Long): String =
            String.format(Locale.ROOT, "%d.%02d", paise / PAISE_PER_RUPEE, (paise % PAISE_PER_RUPEE).absoluteValue)

        private const val PAISE_PER_RUPEE = 100L

        /** Only stored on the reading, which the playground never keeps. */
        private const val READER_CONFIDENCE = 0.5f

        /** The extraction set's truth is in rupees: an amount printed without a currency is read as one. */
        private val READER_CURRENCIES = MessageCurrencies(Currency.INR, ActiveRegions.NONE)
    }
}

/** The user turn the S1 extraction eval sent (`evals/spikes/extraction.py`, `user_turn`). */
internal fun extractionTurn(message: RawMessage): String {
    val channel = if (message.sourceType == SourceType.NOTIFICATION) "notification" else "sms"
    return """
        |Sender: ${message.sender}
        |Channel: $channel
        |Message:
        |
    """.trimMargin() + message.body
}
