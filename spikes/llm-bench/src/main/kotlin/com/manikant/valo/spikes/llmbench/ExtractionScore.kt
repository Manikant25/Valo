package com.manikant.valo.spikes.llmbench

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToLong

/**
 * Scores one model extraction against the generator's ground truth. Truth amounts are paise; the
 * prompt asks the model for rupees, so amounts are compared after converting. This is a sanity
 * check for the device run (a handful of messages), not the S1 Track A accuracy eval.
 */
object ExtractionScore {

    @Serializable
    data class Result(val validJson: Boolean, val fieldsCorrect: Int, val fieldsTotal: Int, val wrong: List<String>)

    private val json = Json { ignoreUnknownKeys = true }

    val FIELDS =
        listOf("is_txn", "kind", "amount", "direction", "account_last4", "merchant", "ref_no", "balance", "date")

    fun score(output: String, truth: JsonObject): Result {
        val parsed = parseObject(output) ?: return Result(false, 0, FIELDS.size, FIELDS)
        val wrong = FIELDS.filterNot { field -> matches(field, parsed[field], truth[field]) }
        return Result(true, FIELDS.size - wrong.size, FIELDS.size, wrong)
    }

    /** The first `{...}` block in [text] as a JSON object, tolerating code fences around it. */
    fun parseObject(text: String): JsonObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { json.parseToJsonElement(text.substring(start, end + 1)).jsonObject }.getOrNull()
    }

    private fun matches(field: String, got: JsonElement?, want: JsonElement?): Boolean {
        val g = got.orNull()
        val w = want.orNull()
        return when {
            g == null || w == null -> g == null && w == null
            field == "amount" || field == "balance" -> rupeesToPaise(g) == (w as? JsonPrimitive)?.longOrNull
            field == "is_txn" -> (g as? JsonPrimitive)?.booleanOrNull == (w as? JsonPrimitive)?.booleanOrNull
            else -> normalize(g) == normalize(w)
        }
    }

    private fun JsonElement?.orNull(): JsonElement? = if (this == null || this is JsonNull) null else this

    private fun rupeesToPaise(value: JsonElement): Long? =
        (value as? JsonPrimitive)?.doubleOrNull?.let { (it * PAISE_PER_RUPEE).roundToLong() }

    private fun normalize(value: JsonElement): String =
        ((value as? JsonPrimitive)?.content ?: value.toString()).trim().lowercase()

    private const val PAISE_PER_RUPEE = 100
}
