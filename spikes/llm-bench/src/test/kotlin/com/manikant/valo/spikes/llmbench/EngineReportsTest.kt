package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.litertlm.BackendAttempt
import com.manikant.valo.ai.llm.litertlm.BackendAttempt.Outcome
import com.manikant.valo.ai.llm.litertlm.BackendChoice
import com.manikant.valo.ai.llm.litertlm.BackendRecord
import com.manikant.valo.ai.llm.litertlm.InMemoryBackendStore
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineReportsTest {

    @Test
    fun `checks default to every one that leaves the process alive`() {
        assertEquals(EngineCheck.default, EngineCheck.parse(null))
        assertEquals(EngineCheck.default, EngineCheck.parse("all"))
        assertFalse(EngineCheck.CrashArm in EngineCheck.default)
        assertEquals(setOf(EngineCheck.Cancel, EngineCheck.Tokens), EngineCheck.parse("cancel, tokens"))
        assertEquals(setOf(EngineCheck.CrashVerify), EngineCheck.parse("crash-verify"))
        assertThrows(IllegalArgumentException::class.java) { EngineCheck.parse("cancle") }
    }

    @Test
    fun `a choice reports the fallback, each attempt and whether MTP is on`() {
        val choice = BackendChoice(
            backend = LiteRtBackend.Cpu,
            modelPath = "/models/gemma.litertlm",
            attempts = listOf(
                BackendAttempt(LiteRtBackend.Gpu, Outcome.Failed, "LiteRtLmJniException: bad model"),
                BackendAttempt(LiteRtBackend.Cpu, Outcome.Loaded),
            ),
        )
        val config = LiteRtLlmConfig(modelPath = "/models/gemma.litertlm", speculativeDecoding = true)

        val report = ChoiceReport.from(choice, config)

        assertEquals("cpu", report.backend)
        assertEquals("gemma.litertlm", report.modelFile)
        assertTrue(report.fellBack)
        assertFalse(report.speculativeDecoding)
        assertEquals(AttemptReport("gpu", "Failed", "LiteRtLmJniException: bad model"), report.attempts.first())
        assertFalse(report.skippedGpu)
    }

    @Test
    fun `a GPU skipped for an earlier crash counts as skipped`() {
        val choice = BackendChoice(
            backend = LiteRtBackend.Cpu,
            modelPath = "m",
            attempts = listOf(
                BackendAttempt(LiteRtBackend.Gpu, Outcome.CrashedBefore),
                BackendAttempt(LiteRtBackend.Cpu, Outcome.Loaded),
            ),
        )

        assertTrue(ChoiceReport.from(choice, LiteRtLlmConfig(modelPath = "m")).skippedGpu)
    }

    @Test
    fun `a record reads back as backend labels`() {
        val record = BackendRecord(
            chosen = LiteRtBackend.Cpu,
            failed = setOf(LiteRtBackend.Gpu),
            loading = null,
        )

        assertEquals(RecordReport("cpu", listOf("gpu"), null), RecordReport.from(record))
        assertNull(RecordReport.from(null))
    }

    @Test
    fun `the marker watch fires on the loading marker and passes every write through`() {
        val store = InMemoryBackendStore()
        val watch = MarkerWatchStore(store, LiteRtBackend.Gpu)

        watch.write("v", BackendRecord(loading = LiteRtBackend.Cpu))
        assertFalse(watch.markerWritten.isCompleted)

        val marker = BackendRecord(loading = LiteRtBackend.Gpu)
        watch.write("v", marker)
        assertTrue(watch.markerWritten.isCompleted)
        assertEquals(marker, store.read("v"))

        watch.clear("v")
        assertNull(store.read("v"))
    }

    @Test
    fun `cancel summary counts unconfirmed cancels and failed follow-ups`() {
        val cancelled = "CancellationException: Task cancelled"
        fun rep(ms: Double, idle: Boolean = true, followUps: List<String> = listOf(OK, OK, OK), fork: String = OK) =
            CancelRep(
                afterChunks = 5,
                chunksAtCancel = 5,
                cancelToEndMs = ms,
                idleAfterCancel = idle,
                tokenCountAfterCancel = if (idle) 80 else null,
                followUpOk = followUps.first() == OK,
                followUps = followUps,
                forkAfterCancel = fork,
                errors = if (idle && followUps.all { it == OK }) emptyList() else listOf("busy"),
            )

        val summary = CancelSummary.of(
            5,
            listOf(
                rep(30.0),
                rep(10.0, followUps = listOf(cancelled, OK, OK)),
                rep(10_000.0, idle = false, followUps = listOf(cancelled, cancelled, OK), fork = cancelled),
            ),
        )

        assertEquals(Summary(median = 30.0, min = 10.0, max = 10_000.0, n = 3), summary.cancelToEndMs)
        assertEquals(1, summary.notConfirmed)
        assertEquals(2, summary.followUpFailed)
        assertEquals(1, summary.laterFollowUpsFailed)
        assertEquals(1, summary.forkAfterCancelFailed)
        assertEquals(2, summary.repsWithErrors)
        assertNull(CancelSummary.of(20, emptyList()).cancelToEndMs)
    }

    @Test
    fun `token count matches when it grows by the turn's prefill and decode tokens`() {
        val match = TokenCountCase.of(
            "q",
            before = 100,
            after = 150,
            turn = turn(prefill = 30, decode = 20, chunks = 19),
        )
        assertTrue(match.matches)
        assertEquals(150, match.expectedAfter)
        assertEquals(0, match.difference)

        val off = TokenCountCase.of("q", before = 0, after = 52, turn = turn(prefill = 30, decode = 20, chunks = 20))
        assertFalse(off.matches)
        assertEquals(2, off.difference)
    }

    @Test
    fun `token count uses chunks without decode stats, and can't match without prefill stats`() {
        assertTrue(TokenCountCase.of("q", 0, 37, turn(prefill = 30, decode = null, chunks = 7)).matches)

        val unknown = TokenCountCase.of("q", 0, 37, turn(prefill = null, decode = null, chunks = 7))
        assertFalse(unknown.matches)
        assertNull(unknown.expectedAfter)
    }

    private fun turn(prefill: Int?, decode: Int?, chunks: Int) = TurnMeasure(
        label = "t", ttftMs = 1.0, totalMs = 2.0, chunks = chunks, decodeTokensPerSecond = 0.0,
        runtimePrefillTokens = prefill, runtimeDecodeTokens = decode, runtimeTtftMs = null,
        runtimePrefillTokensPerSecond = null, runtimeDecodeTokensPerSecond = null, output = "",
    )
}
