package com.manikant.valo.feature.debug.impl.perf

import com.manikant.valo.core.data.llm.ExtractionOutcome
import com.manikant.valo.core.data.llm.ExtractionTimings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * One extraction of a perf run (#298): which synthetic message, its parts as the extractor timed
 * them, and the phone's heat after it (null for the backlog's, read next to the questions).
 */
internal data class ExtractionRow(
    /** 1-based place in the run. */
    val index: Int,
    /** The spot-check message's id; null when the extractor's caller didn't say. */
    val id: String?,
    val timings: ExtractionTimings,
    val after: ThermalSample? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("index", index)
        put("id", id)
        put("outcome", timings.outcome.key)
        putJsonObject("stages") { timings.breakdown().forEach { (key, value) -> put(key, value) } }
        after?.let {
            put("thermal_after", it.status)
            put("headroom_after", it.headroom?.let { headroom -> Math.round(headroom * HUNDREDTHS) / HUNDREDTHS })
            put("battery_temp_after_c", it.batteryTempC)
        }
    }

    private companion object {
        const val HUNDREDTHS = 100.0
    }
}

/**
 * The extractions' summary: how they ended, each part's median and 90th percentile, and whether
 * later messages took longer than the first ones (last five over first five, as a ratio): forks of
 * one long-lived parent got slower (#161, #298); fresh sessions shouldn't.
 */
internal data class ExtractionSummary(val rows: List<ExtractionRow>) {

    fun toJson(): JsonObject = buildJsonObject {
        put("extractions", rows.size)
        putJsonObject("outcomes") {
            ExtractionOutcome.entries.forEach { outcome ->
                put(outcome.key, rows.count { it.timings.outcome == outcome })
            }
        }
        putJsonObject("stages") {
            rows.flatMap { it.timings.breakdown().keys }.distinct().forEach { key ->
                val values = rows.mapNotNull { it.timings.breakdown()[key]?.toDouble() }
                putJsonObject(key) {
                    put("n", values.size)
                    put("p50", PerfSummary.percentile(values, HALF)?.round1())
                    put("p90", PerfSummary.percentile(values, NINETY)?.round1())
                }
            }
        }
        putJsonObject("slowdown") {
            SLOWDOWN_KEYS.forEach { key ->
                put("${key}_last5_over_first5", PerfSummary.ratio(rows.map { it.timings.breakdown()[key]?.toDouble() }))
            }
        }
    }

    private companion object {
        const val HALF = 0.5
        const val NINETY = 0.9
        const val TENTHS = 10.0
        val SLOWDOWN_KEYS = listOf("total_ms", "session_open_ms", "ttft_ms", "decode_ms")

        fun Double.round1(): Double = Math.round(this * TENTHS) / TENTHS
    }
}
