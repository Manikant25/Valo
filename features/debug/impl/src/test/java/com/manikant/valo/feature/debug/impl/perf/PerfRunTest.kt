package com.manikant.valo.feature.debug.impl.perf

import com.manikant.valo.ai.assistant.QuestionTimings
import com.manikant.valo.ai.assistant.Stage
import com.manikant.valo.ai.assistant.StageTime
import com.manikant.valo.ai.assistant.TurnKind
import com.manikant.valo.ai.assistant.TurnTime
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.feature.debug.impl.spotcheck.QuestionResult
import com.manikant.valo.feature.debug.impl.spotcheck.SpotQuestion
import com.manikant.valo.feature.debug.impl.spotcheck.TimedTurn
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfRunTest {

    @Test
    fun `config reads the driver's extras`() {
        val config = PerfRunConfig.parse(
            mapOf(
                "out" to "sweep-gpu-run1",
                "count" to "30",
                "backend" to "GPU,cpu",
                "model" to "other-model.litertlm",
                "mtp" to "off",
                "delayS" to "60",
                "coolS" to "120",
                "gapMs" to "500",
            ),
        )
        assertEquals(
            PerfRunConfig(
                out = "sweep-gpu-run1",
                count = 30,
                backends = listOf("gpu", "cpu"),
                modelFile = "other-model.litertlm",
                speculativeDecoding = false,
                delaySeconds = 60,
                coolSeconds = 120,
                gapMillis = 500,
            ),
            config,
        )
        assertEquals("gpu+cpu", config.backendLabel)
        assertEquals(ModelOverride(listOf("gpu", "cpu"), "other-model.litertlm", false), config.override)
    }

    @Test
    fun `config defaults to 20 questions on the app's own setup`() {
        val config = PerfRunConfig.parse(mapOf("backend" to "auto"))
        assertEquals(PerfRunConfig(out = "perf-auto"), config)
        assertEquals(ModelOverride(), config.override)
        assertEquals("perf-npu", PerfRunConfig.parse(mapOf("backend" to "npu")).out)
    }

    @Test
    fun `config reads how questions start, the grammar and the backlog`() {
        val config = PerfRunConfig.parse(mapOf("start" to "NoSession", "grammar" to "off", "backlog" to "on"))
        assertEquals(PerfRunConfig.Start.NO_SESSION, config.start)
        assertFalse(config.grammar)
        assertTrue(config.backlog)
        assertEquals(PerfRunConfig.Start.COLD, PerfRunConfig.parse(mapOf("start" to "cold")).start)
        assertEquals(PerfRunConfig.Path.PLAYGROUND, PerfRunConfig.parse(mapOf("path" to "playground")).path)
        assertEquals(PerfRunConfig.Path.BARE, PerfRunConfig.parse(mapOf("path" to "bare")).path)
        assertEquals(3_000L, PerfRunConfig.parse(mapOf("warmupMs" to "3000")).warmupMillis)
        val defaults = PerfRunConfig.parse(emptyMap())
        assertEquals(PerfRunConfig.Start.WARM, defaults.start)
        assertTrue(defaults.grammar)
        assertFalse(defaults.backlog)
        assertEquals(PerfRunConfig.Path.CHAT, defaults.path)
        assertEquals(PerfRunConfig.Mode.QUESTIONS, defaults.mode)
        assertEquals(PerfRunConfig.Mode.EXTRACT, PerfRunConfig.parse(mapOf("mode" to "Extract")).mode)
    }

    @Test
    fun `summary has each stage's percentiles, over the questions that went through it`() {
        val rows = (1..4).map { i ->
            val stages = buildList {
                add(StageTime(Stage.CONTEXT, 0, 10L * i))
                add(StageTime(Stage.TURN, 10, 1_000L * i, TurnTime(TurnKind.PICK, true, 500L * i, 20)))
                if (i % 2 == 0) add(StageTime(Stage.TURN, 3_000, 700, TurnTime(TurnKind.RETRY_GROUNDING, false, 50, 5)))
            }
            val timings = QuestionTimings(stages, firstAnswerMs = 2_000L * i, totalMs = 3_000L * i)
            PerfRow(
                i,
                result(question("q$i"), emptyList()).copy(timings = timings, setupMs = 5),
                sample(0, null),
                sample(0, null),
            )
        }
        assertEquals(500L, rows[0].stages["pick_ttft_ms"])
        assertEquals(5L, rows[0].stages["setup_ms"])

        val stages = PerfSummary(rows, start = null).toJson().getValue("stages").jsonObject
        val pick = stages.getValue("pick_ttft_ms").jsonObject
        assertEquals(4, pick.int("n"))
        assertEquals(1_250.0, pick.double("p50"), 1e-9)
        assertEquals(1_850.0, pick.double("p90"), 1e-9)
        assertEquals(5_000.0, stages.getValue("first_answer_ms").jsonObject.double("p50"), 1e-9)
        assertEquals(0.5, stages.getValue("retry_turns").jsonObject.double("p50"), 1e-9)
        val json = rows[1].toJson()
        assertEquals(700, json.getValue("stages").jsonObject.int("retry_ms"))
    }

    @Test
    fun `config refuses what it can't run`() {
        listOf(
            mapOf("backend" to "tpu"),
            mapOf("backend" to "cpu,cpu"),
            mapOf("count" to "0"),
            mapOf("count" to "many"),
            mapOf("mtp" to "maybe"),
            mapOf("model" to "../outside.litertlm"),
            mapOf("out" to "a/b"),
            mapOf("delayS" to "-1"),
            mapOf("start" to "lukewarm"),
            mapOf("grammar" to "maybe"),
            mapOf("backlog" to "yes"),
            mapOf("path" to "fast"),
            mapOf("mode" to "both"),
        ).forEach { extras ->
            assertThrows(IllegalArgumentException::class.java) { PerfRunConfig.parse(extras) }
        }
    }

    @Test
    fun `a run asks only questions that reach the model, starting over past the end`() {
        val picked = PerfQuestions.pick(listOf(question("q1"), question("s1", "scam"), question("q2")), 5)
        assertEquals(listOf("q1", "q2", "q1", "q2", "q1"), picked.map { it.id })
        assertEquals(emptyList<SpotQuestion>(), PerfQuestions.pick(listOf(question("s1", "scam")), 3))
    }

    @Test
    fun `decode speed is weighted by each turn's time`() {
        // 20 tokens at 10 tok/s (2 s) and 60 at 30 tok/s (2 s): 80 tokens in 4 s.
        val row = row(1, turns = listOf(turn(20, 10.0), turn(60, 30.0)))
        assertEquals(20.0, row.decodeTokensPerSecond!!, 1e-9)
        assertEquals(80, row.decodeTokens)
        assertEquals(200, row.prefillTokens)
        assertNull(row(1, turns = listOf(TimedTurn(100, 50, stats = null, constrained = true))).decodeTokensPerSecond)
    }

    @Test
    fun `questions run back to back with one heat sample between each`() = runTest {
        val samples = ArrayDeque(listOf(sample(1, 0.5f), sample(2, 0.8f), sample(3, null)))
        val asked = mutableListOf<String>()
        val run = PerfRun(
            ask = { q ->
                asked += q.id
                result(q, listOf(turn(10, 20.0)))
            },
            probe = { samples.removeFirst() },
            pause = { error("no pause without a gap") },
        )
        val rows = run.questions(listOf(question("a"), question("b"), question("c")), start = sample(0, 0.2f))

        assertEquals(listOf("a", "b", "c"), asked)
        assertEquals(listOf(0, 1, 2), rows.map { it.before.status })
        assertEquals(listOf(1, 2, 3), rows.map { it.after.status })
        assertEquals(listOf(1, 2, 3), rows.map { it.index })
    }

    @Test
    fun `cool-down waits for status 0 but not past its limit`() = runTest {
        var paused = 0L
        val statuses = ArrayDeque(listOf(2, 1, 0))
        val cooled = PerfRun({ error("unused") }, { sample(statuses.removeFirst(), null) }, { paused += it })
            .coolDown(seconds = 60)
        assertEquals(0, cooled.status)
        assertEquals(10_000L, paused)

        paused = 0
        val headrooms = ArrayDeque(listOf(1.05f, 0.9f, 0.7f))
        val warm = PerfRun({ error("unused") }, { sample(0, headrooms.removeFirst()) }, { paused += it })
            .coolDown(seconds = 60)
        assertEquals(0.7f, warm.headroom)
        assertEquals(10_000L, paused)

        paused = 0
        val hot = PerfRun({ error("unused") }, { sample(3, null) }, { paused += it }).coolDown(seconds = 12)
        assertEquals(3, hot.status)
        assertEquals(15_000L, paused)
    }

    @Test
    fun `summary has the speeds, the tool score and the heat curve`() {
        val rows = (1..10).map { i ->
            row(
                i,
                turns = listOf(turn(40, if (i <= 5) 30.0 else 15.0)),
                toolOk = i != 3,
                after = sample(if (i >= 8) 2 else 0, 0.1f * i, tempC = 30.0 + i),
                totalMs = 1_000L * i,
                ttftMs = 100L * i,
            )
        }
        val json = PerfSummary(rows, start = sample(0, 0.05f, tempC = 30.0)).toJson()

        assertEquals(10, json.int("questions"))
        assertEquals(0.9, json.double("tool_selection"), 1e-9)
        assertEquals(550, json.int("ttft_p50_ms"))
        assertEquals(22.5, json.double("decode_tok_s_p50"), 1e-9)
        assertEquals(15.0, json.double("decode_tok_s_min"), 1e-9)
        val slowdown = json.getValue("slowdown").jsonObject
        assertEquals(0.5, slowdown.double("decode_tok_s_last5_over_first5"), 1e-9)
        assertEquals(2.67, slowdown.double("total_ms_last5_over_first5"), 1e-9)
        val thermal = json.getValue("thermal").jsonObject
        assertEquals(0, thermal.int("status_start"))
        assertEquals(2, thermal.int("status_max"))
        assertEquals(8, thermal.int("first_throttled_question"))
        assertEquals(1.0, thermal.double("headroom_max"), 1e-9)
        assertEquals(40.0, thermal.double("battery_temp_max_c"), 1e-9)
    }

    @Test
    fun `csv has one line per question under the header`() {
        val csv = listOf(row(1, turns = listOf(turn(10, 20.0)))).toCsv().lines()
        assertTrue(csv[0].startsWith("index,id,category,language,outcome,tool_ok,args_ok,ttft_ms"))
        assertEquals(PerfRow.CSV_HEADER.size, csv[1].split(",").size)
        assertTrue(csv[1].startsWith("1,q1,total_picture,en,answered,true,"))
    }

    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int

    private fun JsonObject.double(key: String) = getValue(key).jsonPrimitive.double

    private fun question(id: String, category: String = "total_picture") = SpotQuestion(
        id = id,
        category = category,
        language = "en",
        persona = "p1",
        question = "How much did I spend?",
        today = null,
        expectedTool = if (category == "scam") null else "total_spent",
        expectedArgs = JsonObject(emptyMap()),
    )

    private fun turn(decodeTokens: Int, rate: Double) = TimedTurn(
        wallMs = 1_000,
        firstTokenMs = 100,
        stats = GenerationStats(
            prefillTokens = 100,
            decodeTokens = decodeTokens,
            timeToFirstTokenMs = 100.0,
            prefillTokensPerSecond = 500.0,
            decodeTokensPerSecond = rate,
        ),
        constrained = false,
    )

    private fun result(
        question: SpotQuestion,
        turns: List<TimedTurn>,
        toolOk: Boolean = true,
        totalMs: Long = 1_000,
        ttftMs: Long = 100,
    ) = QuestionResult(
        question = question,
        gate = "pass",
        outcome = "answered",
        row = JsonObject(emptyMap()),
        toolOk = toolOk,
        argsOk = toolOk,
        wallMs = totalMs,
        firstTokenMs = ttftMs,
        turns = turns,
    )

    @Suppress("LongParameterList")
    private fun row(
        index: Int,
        turns: List<TimedTurn>,
        toolOk: Boolean = true,
        after: ThermalSample = sample(0, null),
        totalMs: Long = 1_000,
        ttftMs: Long = 100,
    ) = PerfRow(index, result(question("q$index"), turns, toolOk, totalMs, ttftMs), sample(0, null), after)

    private fun sample(status: Int, headroom: Float?, tempC: Double? = 30.0) =
        ThermalSample(status, headroom, tempC, batteryPercent = 80, plugged = false)
}
