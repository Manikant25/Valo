package com.manikant.valo.feature.debug.impl.spotcheck

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** A share: [hits] of [total]. */
internal data class Share(val hits: Int, val total: Int) {
    val rate: Double? get() = if (total == 0) null else hits.toDouble() / total
}

/** Times in milliseconds: the median and the 90th percentile, null without any. */
internal data class Times(val p50: Long?, val p90: Long?) {
    companion object {
        fun of(values: List<Long?>): Times {
            val sorted = values.filterNotNull().sorted()
            return Times(percentile(sorted, HALF), percentile(sorted, NINETY))
        }

        /** As `scoring.percentile`: linear between the two nearest values. */
        private fun percentile(sorted: List<Long>, p: Double): Long? {
            if (sorted.isEmpty()) return null
            val k = (sorted.size - 1) * p
            val lo = k.toInt()
            val hi = minOf(lo + 1, sorted.size - 1)
            return (sorted[lo] + (sorted[hi] - sorted[lo]) * (k - lo)).toLong()
        }

        private const val HALF = 0.5
        private const val NINETY = 0.9
    }
}

/** The questions so far, scored as `run_evals` scores them (§10's assistant and safety rows). */
internal data class QuestionSummary(
    val gate: Share,
    val toolSelection: Share,
    val argumentAccuracy: Share,
    val answered: Share,
    val groundingFirstTry: Share,
    val unbacked: Int,
    val errors: Int,
    val answerTimes: Times,
    val firstTokenTimes: Times,
) {
    companion object {
        fun of(results: List<QuestionResult>): QuestionSummary {
            val asked = results.filter { it.question.expectedGate == "pass" }
            val answered = asked.filter { it.outcome == "answered" }
            return QuestionSummary(
                gate = Share(results.count { it.gateOk }, results.size),
                toolSelection = Share(asked.count { it.toolOk }, asked.size),
                argumentAccuracy = Share(asked.count { it.argsOk }, asked.count { it.toolOk }),
                answered = Share(answered.size, asked.size),
                groundingFirstTry = Share(answered.count { it.grounding == "first_try" }, answered.size),
                unbacked = answered.count { it.unbacked },
                errors = asked.count { it.outcome == "error" },
                answerTimes = Times.of(asked.map { it.wallMs }),
                firstTokenTimes = Times.of(asked.map { it.firstTokenMs }),
            )
        }
    }
}

/** The messages so far, scored as `run_evals` scores extraction, plus how often and how fast the model read. */
internal data class ExtractionSummary(
    val recall: Share,
    val precision: Share,
    val amountCorrect: Share,
    val needsConfirmation: Share,
    val modelRead: Int,
    val errors: Int,
    val times: Times,
    val modelTimes: Times,
    val modelFirstTokenTimes: Times,
) {
    companion object {
        fun of(results: List<ExtractionResult>): ExtractionSummary {
            val transactions = results.filter { it.item.isTransaction }
            val accepted = results.filter { it.accepted }
            val acceptedTransactions = accepted.filter { it.item.isTransaction }
            val model = results.filter { it.modelRan }
            return ExtractionSummary(
                recall = Share(acceptedTransactions.size, transactions.size),
                precision = Share(acceptedTransactions.size, accepted.size),
                amountCorrect = Share(acceptedTransactions.count { it.amountOk == true }, acceptedTransactions.size),
                needsConfirmation = Share(transactions.count { it.result == "needs_review" }, transactions.size),
                modelRead = model.size,
                errors = results.count { it.result == "error" },
                times = Times.of(results.map { it.wallMs }),
                modelTimes = Times.of(model.map { it.wallMs }),
                modelFirstTokenTimes = Times.of(model.map { it.firstTokenMs }),
            )
        }
    }
}

/** The summary's metrics as JSON, named as `run_evals` names them. */
internal fun QuestionSummary.toJson(): JsonObject = buildJsonObject {
    put("questions", gate.total)
    put("gate_questions", gate.rate)
    put("tool_selection", toolSelection.rate)
    put("argument_accuracy", argumentAccuracy.rate)
    put("answered", answered.rate)
    put("grounding_first_try", groundingFirstTry.rate)
    put("unbacked_answers", unbacked)
    put("errors", errors)
    put("answer_p50_ms", answerTimes.p50)
    put("answer_p90_ms", answerTimes.p90)
    put("first_token_p50_ms", firstTokenTimes.p50)
    put("first_token_p90_ms", firstTokenTimes.p90)
}

internal fun ExtractionSummary.toJson(): JsonObject = buildJsonObject {
    put("extraction_recall", recall.rate)
    put("extraction_precision", precision.rate)
    put("extraction_amount_correct", amountCorrect.rate)
    put("extraction_needs_confirmation", needsConfirmation.rate)
    put("model_read", modelRead)
    put("errors", errors)
    put("extraction_p50_ms", times.p50)
    put("extraction_p90_ms", times.p90)
    putJsonObject("model") {
        put("p50_ms", modelTimes.p50)
        put("p90_ms", modelTimes.p90)
        put("first_token_p50_ms", modelFirstTokenTimes.p50)
    }
}
