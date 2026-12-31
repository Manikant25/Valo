package com.manikant.valo.feature.debug.impl.perf

import com.manikant.valo.core.data.llm.ExtractionOutcome
import com.manikant.valo.core.data.llm.ExtractionTimings
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** #298: a perf run's extractions, each on its own line and summed up. */
class ExtractionPerfTest {

    private fun timings(i: Int, outcome: ExtractionOutcome = ExtractionOutcome.PARSED) = ExtractionTimings(
        parentOpenMs = if (i == 1) 900 else 0,
        forkIndex = i,
        forkMs = 100L * i,
        firstTokenMs = 1_000L * i,
        turnMs = 1_500L * i,
        pieces = 10,
        stats = null,
        parseMs = 1,
        closeMs = 5,
        totalMs = 2_000L * i,
        promptChars = 180,
        examples = 0,
        replyChars = 160,
        outcome = outcome,
    )

    @Test
    fun `summary has each part's percentiles, the outcomes and the slowdown`() {
        val rows = (1..10).map {
            ExtractionRow(
                it,
                "m$it",
                timings(
                    it,
                    if (it ==
                        4
                    ) {
                        ExtractionOutcome.TIMEOUT
                    } else {
                        ExtractionOutcome.PARSED
                    },
                ),
            )
        }

        val json = ExtractionSummary(rows).toJson()

        assertEquals(10, json.int("extractions"))
        val outcomes = json.getValue("outcomes").jsonObject
        assertEquals(9 to 1, outcomes.int("parsed") to outcomes.int("timeout"))
        val stages = json.getValue("stages").jsonObject
        assertEquals(550.0, stages.getValue("fork_ms").jsonObject.double("p50"), 1e-9)
        assertEquals(5_500.0, stages.getValue("ttft_ms").jsonObject.double("p50"), 1e-9)
        assertEquals(10, stages.getValue("parent_open_ms").jsonObject.int("n"))
        assertFalse("no runtime counters, no prefill", "prefill_ms" in stages)
        // Forks 6–10 over forks 1–5: (8 × 100) / (3 × 100).
        assertEquals(2.67, json.getValue("slowdown").jsonObject.double("fork_ms_last5_over_first5"), 1e-9)
    }

    @Test
    fun `a row carries its message, its parts and the heat after it`() {
        val row = ExtractionRow(3, "m3", timings(3), ThermalSample(1, 0.8456f, 36.5, 80, plugged = false))

        val json = row.toJson()

        assertEquals("m3", json.getValue("id").jsonPrimitive.content)
        assertEquals("parsed", json.getValue("outcome").jsonPrimitive.content)
        assertEquals(1_500, json.getValue("stages").jsonObject.int("decode_ms"))
        assertEquals(0.85, json.double("headroom_after"), 1e-9)
        assertNull(ExtractionRow(1, null, timings(1)).toJson()["thermal_after"])
    }
}

private fun kotlinx.serialization.json.JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
private fun kotlinx.serialization.json.JsonObject.double(key: String) = getValue(key).jsonPrimitive.double
