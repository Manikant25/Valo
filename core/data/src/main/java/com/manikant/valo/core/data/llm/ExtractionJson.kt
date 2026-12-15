package com.manikant.valo.core.data.llm

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The model's reply in the S1 schema's shape (`is_txn`, `kind`, `amount`, …) to and from
 * [LlmExtraction]. Parsing is strict about what matters and nothing else: the reply must be one
 * JSON object with a boolean `is_txn`; a `kind` or `direction` outside the schema's values is
 * read as missing, and the pipeline's reader and validator judge the rest.
 */
internal object ExtractionJson {

    private val json = Json { ignoreUnknownKeys = true }

    /** The answer in [raw], or `null` when it isn't the JSON asked for. */
    fun parse(raw: String): LlmExtraction? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        val answer = if (start < 0 || end <= start) {
            null
        } else {
            runCatching { json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject }.getOrNull()
        }
        val isTxn = answer?.get("is_txn")?.primitive()?.booleanOrNull ?: return null
        return LlmExtraction(
            isTxn = isTxn,
            kind = answer.text("kind")?.let { name -> TxnKind.entries.firstOrNull { it.name == name } },
            amount = answer.text("amount"),
            direction = answer.text("direction")?.let { name -> Direction.entries.firstOrNull { it.name == name } },
            accountLast4 = answer.text("account_last4"),
            merchant = answer.text("merchant"),
            refNo = answer.text("ref_no"),
            balance = answer.text("balance"),
            date = answer.text("date"),
        )
    }

    /** [answer] as the model would print it, for storing. */
    fun print(answer: LlmExtraction): String = JsonObject(
        mapOf(
            "is_txn" to JsonPrimitive(answer.isTxn),
            "kind" to JsonPrimitive(answer.kind?.name),
            "amount" to JsonPrimitive(answer.amount),
            "direction" to JsonPrimitive(answer.direction?.name),
            "account_last4" to JsonPrimitive(answer.accountLast4),
            "merchant" to JsonPrimitive(answer.merchant),
            "ref_no" to JsonPrimitive(answer.refNo),
            "balance" to JsonPrimitive(answer.balance),
            "date" to JsonPrimitive(answer.date),
        ),
    ).toString()

    private fun JsonElement.primitive(): JsonPrimitive? = this as? JsonPrimitive

    private fun JsonObject.text(key: String): String? {
        val value = this[key]
        return if (value == null || value is JsonNull) null else value.primitive()?.contentOrNull
    }
}
