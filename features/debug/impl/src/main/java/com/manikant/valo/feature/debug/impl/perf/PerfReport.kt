package com.manikant.valo.feature.debug.impl.perf

import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.feature.debug.impl.spotcheck.QuestionResult
import com.manikant.valo.feature.debug.impl.spotcheck.QuestionSummary
import com.manikant.valo.feature.debug.impl.spotcheck.SpotQuestion
import com.manikant.valo.feature.debug.impl.spotcheck.TimedTurn
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The questions a perf run asks: the subset's questions that reach the model, in order, [count]
 * of them, starting over when they run out.
 */
internal object PerfQuestions {
    fun pick(questions: List<SpotQuestion>, count: Int): List<SpotQuestion> {
        val asked = questions.filter { it.expectedGate == "pass" }
        if (asked.isEmpty()) return emptyList()
        return List(count) { asked[it % asked.size] }
    }
}

/** One question of a perf run: its speeds, whether it picked the right tool, and the phone's heat around it. */
internal data class PerfRow(
    /** 1-based place in the run: the thermal curve's x axis. */
    val index: Int,
    val result: QuestionResult,
    val before: ThermalSample,
    val after: ThermalSample,
) {
    val question: SpotQuestion get() = result.question
    val turns: List<TimedTurn> get() = result.turns

    /** Time to the first token of the question's first model turn (the tool pick). */
    val ttftMs: Long? get() = result.firstTokenMs
    val totalMs: Long? get() = result.wallMs
    val prefillTokens: Int? get() = turns.mapNotNull { it.stats?.prefillTokens }.takeIf { it.isNotEmpty() }?.sum()
    val decodeTokens: Int? get() = turns.mapNotNull { it.stats?.decodeTokens }.takeIf { it.isNotEmpty() }?.sum()

    /**
     * Decode speed over all the question's turns, weighted by time: their decode tokens over the
     * time the runtime says they took. Null without the runtime's counters.
     */
    val decodeTokensPerSecond: Double?
        get() {
            val measured = turns.mapNotNull { it.stats }.filter { it.decodeTokens > 0 && it.decodeTokensPerSecond > 0 }
            if (measured.isEmpty()) return null
            val seconds = measured.sumOf { it.decodeTokens / it.decodeTokensPerSecond }
            return measured.sumOf { it.decodeTokens } / seconds
        }

    /**
     * Where the question's time went (#282): the engine's stages ([QuestionTimings.breakdown]) and
     * the time before the engine got it (`setup_ms`: the host loading the model on a cold run).
     */
    val stages: Map<String, Number>
        get() = buildMap {
            result.timings?.breakdown()?.let { putAll(it) }
            result.setupMs?.let { put("setup_ms", it) }
            result.examplesMs?.let { put("examples_ms", it) }
            result.snapshotMs?.let { put("snapshot_build_ms", it) }
        }

    fun toJson(): JsonObject = buildJsonObject {
        put("index", index)
        put("id", question.id)
        put("category", question.category)
        put("language", question.language)
        put("outcome", result.outcome)
        put("tool_ok", result.toolOk)
        put("args_ok", result.argsOk)
        put("expected_tool", question.expectedTool)
        put("ttft_ms", ttftMs)
        put("first_answer_ms", result.row["first_answer_ms"].let { (it as? JsonPrimitive)?.content?.toLongOrNull() })
        put("total_ms", totalMs)
        put("model_turns", turns.size)
        put("prefill_tokens", prefillTokens)
        put("decode_tokens", decodeTokens)
        put("decode_tok_s", decodeTokensPerSecond?.round1())
        put("thermal_before", before.status)
        put("thermal_after", after.status)
        put("headroom_before", before.headroom?.toDouble()?.round2())
        put("headroom_after", after.headroom?.toDouble()?.round2())
        put("battery_temp_before_c", before.batteryTempC)
        put("battery_temp_after_c", after.batteryTempC)
        put("battery_pct", after.batteryPercent)
        put("plugged", after.plugged)
        // Each model turn on its own: the runtime's prefill time (its tokens over its rate) next
        // to the time to first token measured around `generate`, to see where a slow start goes.
        putJsonArray("turns") {
            turns.forEach { turn ->
                addJsonObject {
                    put("constrained", turn.constrained)
                    put("ttft_ms", turn.firstTokenMs)
                    put("wall_ms", turn.wallMs)
                    put("prefill_tokens", turn.stats?.prefillTokens)
                    put("prefill_tok_s", turn.stats?.prefillTokensPerSecond?.round1())
                    put("prefill_ms", turn.stats?.prefillMillis()?.round1())
                    put("decode_tokens", turn.stats?.decodeTokens)
                    put("decode_tok_s", turn.stats?.decodeTokensPerSecond?.round1())
                }
            }
        }
        putJsonObject("stages") { stages.forEach { (key, value) -> put(key, value) } }
        result.timings?.let { timings ->
            put("session_ready", timings.sessionReady)
            putJsonArray("turn_kinds") { timings.turns.forEach { add(it.kind.key) } }
        }
        // The spot check's own line, so `spot_check.py score` can read a perf run too.
        put("spot", result.row)
    }

    fun csvValues(): List<Any?> = listOf(
        index, question.id, question.category, question.language, result.outcome, result.toolOk, result.argsOk,
        ttftMs, totalMs, turns.size, prefillTokens, decodeTokens, decodeTokensPerSecond?.round1(),
        before.status, after.status, before.headroom?.toDouble()?.round2(), after.headroom?.toDouble()?.round2(),
        before.batteryTempC, after.batteryTempC, after.batteryPercent, after.plugged,
    )

    companion object {
        val CSV_HEADER = listOf(
            "index", "id", "category", "language", "outcome", "tool_ok", "args_ok",
            "ttft_ms", "total_ms", "model_turns", "prefill_tokens", "decode_tokens", "decode_tok_s",
            "thermal_before", "thermal_after", "headroom_before", "headroom_after",
            "battery_temp_before_c", "battery_temp_after_c", "battery_pct", "plugged",
        )
    }
}

/** The rows as CSV: a header, then one line per question. */
internal fun List<PerfRow>.toCsv(): String = buildString {
    appendLine(PerfRow.CSV_HEADER.joinToString(","))
    this@toCsv.forEach { row -> appendLine(row.csvValues().joinToString(",") { csvCell(it) }) }
}

private fun csvCell(value: Any?): String {
    val text = value?.toString() ?: return ""
    return if (text.any { it == ',' || it == '"' || it == '\n' }) "\"" + text.replace("\"", "\"\"") + "\"" else text
}

/**
 * A perf run's summary: speeds as medians and 90th percentiles, tool selection as the spot check
 * scores it, and how the phone's heat moved across the run. `slowdown` compares the last five
 * questions with the first five: decode speed and total time, as a ratio (last / first).
 */
internal data class PerfSummary(val rows: List<PerfRow>, val start: ThermalSample?) {

    fun toJson(): JsonObject = buildJsonObject {
        val questions = QuestionSummary.of(rows.map { it.result })
        put("questions", rows.size)
        put("answered", rows.count { it.result.outcome == "answered" })
        put("errors", rows.count { it.result.outcome == "error" })
        put("tool_selection", questions.toolSelection.rate)
        put("argument_accuracy", questions.argumentAccuracy.rate)
        put("ttft_p50_ms", percentile(rows.mapNotNull { it.ttftMs?.toDouble() }, HALF)?.toLong())
        put("ttft_p90_ms", percentile(rows.mapNotNull { it.ttftMs?.toDouble() }, NINETY)?.toLong())
        put("total_p50_ms", percentile(rows.mapNotNull { it.totalMs?.toDouble() }, HALF)?.toLong())
        put("total_p90_ms", percentile(rows.mapNotNull { it.totalMs?.toDouble() }, NINETY)?.toLong())
        put("total_sum_ms", rows.mapNotNull { it.totalMs }.sum())
        put("decode_tok_s_p50", percentile(rows.mapNotNull { it.decodeTokensPerSecond }, HALF)?.round1())
        put("decode_tok_s_min", rows.mapNotNull { it.decodeTokensPerSecond }.minOrNull()?.round1())
        putJsonObject("stages") {
            stageKeys(rows).forEach { key ->
                val values = rows.mapNotNull { it.stages[key]?.toDouble() }
                putJsonObject(key) {
                    put("n", values.size)
                    put("p50", percentile(values, HALF)?.round1())
                    put("p90", percentile(values, NINETY)?.round1())
                }
            }
        }
        putJsonObject("slowdown") {
            put("decode_tok_s_last5_over_first5", ratio(rows.map { it.decodeTokensPerSecond }))
            put("total_ms_last5_over_first5", ratio(rows.map { it.totalMs?.toDouble() }))
        }
        val samples = listOfNotNull(start) + rows.map { it.after }
        putJsonObject("thermal") {
            put("status_start", samples.firstOrNull()?.status)
            put("status_max", samples.maxOfOrNull { it.status })
            put("status_end", samples.lastOrNull()?.status)
            put("first_throttled_question", rows.firstOrNull { it.after.status >= THROTTLING }?.index)
            put("headroom_start", samples.firstNotNullOfOrNull { it.headroom }?.toDouble()?.round2())
            put("headroom_max", samples.mapNotNull { it.headroom }.maxOrNull()?.toDouble()?.round2())
            put("headroom_end", samples.lastOrNull { it.headroom != null }?.headroom?.toDouble()?.round2())
            put("battery_temp_start_c", samples.firstNotNullOfOrNull { it.batteryTempC })
            put("battery_temp_max_c", samples.mapNotNull { it.batteryTempC }.maxOrNull())
            put("battery_temp_end_c", samples.lastOrNull { it.batteryTempC != null }?.batteryTempC)
            put("battery_pct_start", samples.firstNotNullOfOrNull { it.batteryPercent })
            put("battery_pct_end", samples.lastOrNull { it.batteryPercent != null }?.batteryPercent)
            put("plugged_any", samples.any { it.plugged })
        }
    }

    companion object {
        private const val HALF = 0.5
        private const val NINETY = 0.9
        private const val WINDOW = 5

        /** `PowerManager.THERMAL_STATUS_MODERATE`: the system has started to limit performance. */
        private const val THROTTLING = 2

        /** As `scoring.percentile`: linear between the two nearest values. */
        fun percentile(values: List<Double>, p: Double): Double? {
            val sorted = values.sorted()
            if (sorted.isEmpty()) return null
            val k = (sorted.size - 1) * p
            val lo = k.toInt()
            val hi = minOf(lo + 1, sorted.size - 1)
            return sorted[lo] + (sorted[hi] - sorted[lo]) * (k - lo)
        }

        /** Every stage key the rows have, in the order they first appear. */
        fun stageKeys(rows: List<PerfRow>): List<String> = rows.flatMap { it.stages.keys }.distinct()

        /** Mean of the last [WINDOW] values over the mean of the first [WINDOW]; null with too few. */
        fun ratio(values: List<Double?>): Double? {
            val first = values.take(WINDOW).filterNotNull()
            val last = values.takeLast(WINDOW).filterNotNull()
            val usable = values.size >= 2 * WINDOW && first.isNotEmpty() && last.isNotEmpty() && first.average() != 0.0
            return if (usable) (last.average() / first.average()).round2() else null
        }
    }
}

/** The runtime's prefill time for the turn; null when it reports no rate. */
private fun GenerationStats.prefillMillis(): Double? =
    if (prefillTokensPerSecond > 0) prefillTokens / prefillTokensPerSecond * MILLIS_PER_SECOND else null

private const val MILLIS_PER_SECOND = 1_000.0
private const val TENTHS = 10.0
private const val HUNDREDTHS = 100.0

private fun Double.round1(): Double = Math.round(this * TENTHS) / TENTHS

private fun Double.round2(): Double = Math.round(this * HUNDREDTHS) / HUNDREDTHS
