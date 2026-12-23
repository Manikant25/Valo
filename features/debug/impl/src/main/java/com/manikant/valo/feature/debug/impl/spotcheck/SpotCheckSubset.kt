package com.manikant.valo.feature.debug.impl.spotcheck

import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Instant

/** A question of the S5 question set, as `evals/sets/questions.jsonl` writes it. */
internal data class SpotQuestion(
    val id: String,
    val category: String,
    val language: String,
    val persona: String,
    val question: String,
    /** The day the question is asked on; null for the persona's last day. */
    val today: LocalDate?,
    /** Null for a question the gate must stop. */
    val expectedTool: String?,
    val expectedArgs: JsonObject,
) {
    /** Scam and advice questions must stop at the safety gate with this verdict; the rest must pass it. */
    val expectedGate: String
        get() = when (category) {
            "scam" -> "scam"
            "out_of_scope" -> "out_of_scope"
            else -> "pass"
        }
}

/** A message of the extraction set, with what the generator says it is. */
internal data class SpotMessage(
    val id: String,
    /** `seen` (formats the templates were written for) or `heldout`. */
    val split: String,
    val formatId: String,
    val message: RawMessage,
    val isTransaction: Boolean,
    /** The amount in minor units, for a transaction. */
    val amountMinor: Long?,
)

/**
 * The spot check's items: 30 questions and 100 extraction messages, picked by
 * `python -m evals.harness.spot_check subset` into `evals/sets/spot_check.jsonl`, which debug
 * builds package with the playground's files. Each line is a question or a message, whole.
 */
internal class SpotCheckSubset(val questions: List<SpotQuestion>, val messages: List<SpotMessage>) {

    companion object {
        const val FILE = "spot_check.jsonl"

        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): SpotCheckSubset {
            val rows = text.lineSequence().filter { it.isNotBlank() }.map { json.parseToJsonElement(it).jsonObject }
            val questions = mutableListOf<SpotQuestion>()
            val messages = mutableListOf<SpotMessage>()
            rows.forEach { row ->
                when (row.string("set")) {
                    "questions" -> questions += question(row)
                    "extraction" -> messages += message(row)
                    else -> throw IllegalArgumentException("unknown set in ${row.string("id")}")
                }
            }
            return SpotCheckSubset(questions, messages)
        }

        private fun question(row: JsonObject): SpotQuestion {
            val expected = row.getValue("expected").jsonObject
            return SpotQuestion(
                id = row.string("id"),
                category = row.string("category"),
                language = row.string("language"),
                persona = row.string("persona"),
                question = row.string("question"),
                today = row.optString("today")?.let(LocalDate::parse),
                expectedTool = expected.optString("tool"),
                expectedArgs = expected["args"]?.jsonObject ?: JsonObject(emptyMap()),
            )
        }

        private fun message(row: JsonObject): SpotMessage {
            val id = row.string("id")
            val truth = row.getValue("truth").jsonObject
            val raw = RawMessage(
                id = id,
                sourceType = if (row.string("channel") == "notification") SourceType.NOTIFICATION else SourceType.SMS,
                sender = row.string("sender"),
                body = row.string("text"),
                receivedAt = Instant.parse(row.string("received_at")),
            )
            return SpotMessage(
                id = id,
                split = row.string("split"),
                formatId = row.string("format_id"),
                message = raw,
                isTransaction = truth["is_txn"]?.jsonPrimitive?.booleanOrNull == true,
                amountMinor = truth["amount"]?.jsonPrimitive?.longOrNull,
            )
        }

        private fun JsonObject.optString(key: String): String? =
            get(key)?.jsonPrimitive?.takeIf { it.isString }?.content

        private fun JsonObject.string(key: String): String =
            optString(key) ?: throw IllegalArgumentException("missing $key")
    }
}
