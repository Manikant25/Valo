package com.manikant.valo.feature.debug.impl.spotcheck

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.domain.ingest.Classification
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The export writes results as `tools-cli` does (its Encoding.kt), so the Python side scores a
// phone run and a desktop run with the same code. Amounts are minor units, never formatted.

internal fun ToolOutcome.toExportJson(): JsonObject = buildJsonObject {
    put(
        "status",
        when (this@toExportJson) {
            is ToolOutcome.Done -> "done"
            is ToolOutcome.Rejected -> "rejected"
        },
    )
    put("call", call.toJson())
    put("result", json)
}

internal fun ExtractedTransaction.toExportJson(): JsonObject = buildJsonObject {
    put("kind", kind.name)
    put("direction", direction.name)
    put("amount", amount.toExportJson())
    put("account_last4", accountLast4)
    put("merchant", merchant)
    put("ref_no", refNo)
    put("balance", balance?.toExportJson() ?: JsonNull)
    put("date", date?.toString())
    put("parsed_by", parsedBy.name)
    put("confidence", confidence)
}

private fun Money.toExportJson(): JsonObject = buildJsonObject {
    put("minor", minor)
    put("currency", currency.code)
}

internal fun IngestResult.kindName(): String = when (this) {
    is IngestResult.Accepted -> "accepted"
    is IngestResult.Notice -> "notice"
    is IngestResult.NeedsReview -> "needs_review"
    is IngestResult.Dropped -> "dropped"
    is IngestResult.Duplicate -> "duplicate"
}

internal fun IngestResult.classification(): Classification? = when (this) {
    is IngestResult.Accepted -> classification
    is IngestResult.Notice -> classification
    is IngestResult.NeedsReview -> classification
    is IngestResult.Dropped -> classification
    is IngestResult.Duplicate -> null
}

/**
 * Whether a question's first call picked the expected tool, and its first call that ran had the
 * expected arguments: `scoring.py`'s `score_answer`, for the screen's summary. The Mac's scoring
 * of the export is the one that counts.
 */
internal class ToolScore(val toolOk: Boolean, val argsOk: Boolean) {

    companion object {
        /** Arguments that change no figure: how many rows a list shows; the home currency named outright. */
        private const val LIMIT = "limit"
        private const val CURRENCY = "currency"
        private const val HOME_CURRENCY = "INR"
        private const val INSTRUMENT = "instrument"

        fun of(question: SpotQuestion, runs: List<ToolOutcome>, ids: Map<String, String>): ToolScore {
            val tool = question.expectedTool ?: return ToolScore(toolOk = false, argsOk = false)
            val toolOk = runs.firstOrNull()?.call?.name == tool
            val firstDone = runs.firstOrNull { it is ToolOutcome.Done }?.call
            val argsOk = toolOk && firstDone != null && firstDone.name == tool &&
                normalise(firstDone.args) == normalise(expected(question.expectedArgs, ids))
            return ToolScore(toolOk, argsOk)
        }

        private fun expected(args: JsonObject, ids: Map<String, String>): JsonObject {
            val instrument = (args[INSTRUMENT] as? JsonPrimitive)?.content ?: return args
            return JsonObject(args + (INSTRUMENT to JsonPrimitive(ids[instrument] ?: instrument)))
        }

        /** `normalise_args`: filter lists in any order, without `limit` and the home currency. */
        fun normalise(args: JsonObject): JsonObject = JsonObject(
            args.filterNot { (key, value) ->
                key == LIMIT || (key == CURRENCY && (value as? JsonPrimitive)?.content == HOME_CURRENCY)
            }.mapValues { (_, value) -> if (value is JsonObject) sortedLists(value) else value },
        )

        private fun sortedLists(value: JsonObject): JsonObject = JsonObject(
            value.mapValues { (_, inner) ->
                if (inner is JsonArray) JsonArray(inner.sortedBy(JsonElement::toString)) else inner
            },
        )
    }
}
