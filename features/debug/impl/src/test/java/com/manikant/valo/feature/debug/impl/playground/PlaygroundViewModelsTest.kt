package com.manikant.valo.feature.debug.impl.playground

import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.ModelIntegrityException
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.feature.debug.impl.FakePipelineRepository
import com.manikant.valo.feature.debug.impl.MainDispatcherRule
import com.manikant.valo.feature.debug.impl.TestLedger
import com.manikant.valo.packs.india.IndiaPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PlaygroundViewModelsTest {

    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val assets = PlaygroundAssets { name ->
        when (name) {
            PlaygroundAssets.EXTRACTION_SYSTEM -> "Extract the transaction."
            PlaygroundAssets.EXTRACTION_SCHEMA -> """{"type": "object"}"""
            PlaygroundAssets.TOOLS_SYSTEM -> "You are Valo. Today is {today}.\n{snapshot}\n{tool_list}"
            PlaygroundAssets.QUESTIONS -> SEEDS
            else -> null
        }
    }

    private fun TestScope.dispatcher() = UnconfinedTestDispatcher(testScheduler)

    private fun TestScope.engineFor(runtime: PlaygroundRuntime) = PlaygroundEngine(
        runtime,
        CoroutineScope(dispatcher()),
    )

    private fun modelFile(bytes: ByteArray? = null): File = File(folder.root, "models/model.litertlm").also { file ->
        if (bytes != null) {
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
        }
    }

    // ---------------------------------------------------------------- model

    @Test
    fun `the model screen shows the path, the push command and a missing file`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        val viewModel = ModelViewModel(runtime, engineFor(runtime), dispatcher())

        val state = viewModel.uiState.value
        assertEquals(runtime.modelFile.absolutePath, state.path)
        assertEquals(
            "adb push ~/.cache/valo-models/model.litertlm ${runtime.modelFile.absolutePath}",
            state.pushCommand,
        )
        assertFalse(state.file!!.present)
        assertTrue("the folder exists before the push", runtime.modelFile.parentFile!!.isDirectory)
    }

    @Test
    fun `a missing model file is reported as missing, not as a backend failure`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        runtime.failure = BackendsFailedException(
            listOf(
                AttemptReport("GPU", AttemptOutcome.ModelMissing, "no file"),
                AttemptReport("CPU", AttemptOutcome.ModelMissing, "no file"),
            ),
        )
        val viewModel = ModelViewModel(runtime, engineFor(runtime), dispatcher())

        viewModel.load()

        val engine = viewModel.uiState.value.engine as EngineState.Failed
        assertEquals(LoadProblem.ModelMissing(runtime.modelFile.absolutePath), engine.problem)
    }

    @Test
    fun `verify hashes the file and reports a match with its time`() = runTest {
        val bytes = "a model".toByteArray()
        val runtime = FakePlaygroundRuntime(modelFile(bytes), ModelIntegrity(sha256(bytes), bytes.size.toLong()))
        var now = 0L
        val viewModel = ModelViewModel(runtime, engineFor(runtime), dispatcher(), nanoTime = {
            now.also {
                now +=
                    5_000_000
            }
        })

        viewModel.verify()

        assertEquals(VerifyState.Passed(ms = 5), viewModel.uiState.value.verify)
        assertTrue(viewModel.uiState.value.file!!.sizeMatches)
        assertNotNull("a later load won't hash it again", runtime.verifiedModels.read(runtime.modelFile.absolutePath))
    }

    @Test
    fun `verify reports a wrong size and a wrong hash`() = runTest {
        val bytes = "not the model".toByteArray()
        val wrongSize = FakePlaygroundRuntime(modelFile(bytes), ModelIntegrity("a".repeat(64), 99))
        val sizeModel = ModelViewModel(wrongSize, engineFor(wrongSize), dispatcher())
        sizeModel.verify()
        val size = (sizeModel.uiState.value.verify as VerifyState.Failed).problem as LoadProblem.IntegrityMismatch
        assertEquals(bytes.size.toLong(), size.actualBytes)
        assertNull(size.actualSha256)

        val wrongHash = FakePlaygroundRuntime(modelFile(bytes), ModelIntegrity("a".repeat(64), bytes.size.toLong()))
        val hashModel = ModelViewModel(wrongHash, engineFor(wrongHash), dispatcher())
        hashModel.verify()
        val hash = (hashModel.uiState.value.verify as VerifyState.Failed).problem as LoadProblem.IntegrityMismatch
        assertEquals(sha256(bytes), hash.actualSha256)
    }

    @Test
    fun `an integrity mismatch at load is shown as such`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        val expected = ModelIntegrity("b".repeat(64), 10)
        runtime.failure = ModelIntegrityException(runtime.modelFile.path, expected, 10, "c".repeat(64))
        val viewModel = ModelViewModel(runtime, engineFor(runtime), dispatcher())

        viewModel.load()

        val problem = (viewModel.uiState.value.engine as EngineState.Failed).problem
        assertEquals(LoadProblem.IntegrityMismatch(10, 10, "b".repeat(64), "c".repeat(64)), problem)
    }

    @Test
    fun `a GPU to CPU fallback shows the backend used and each attempt`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        runtime.report = BackendReport(
            backend = "CPU",
            attempts = listOf(
                AttemptReport("GPU", AttemptOutcome.Failed, "LiteRtLmJniException: OpenCL"),
                AttemptReport("CPU", AttemptOutcome.Loaded),
            ),
            speculativeDecoding = false,
        )
        val viewModel = ModelViewModel(runtime, engineFor(runtime), dispatcher())
        viewModel.setMode(BackendMode.Auto)
        viewModel.setSpeculativeDecoding(true)

        viewModel.load()

        val loaded = viewModel.uiState.value.engine as EngineState.Loaded
        assertEquals("CPU", loaded.model.report.backend)
        assertTrue(loaded.model.report.fellBack)
        assertEquals(AttemptOutcome.Failed, loaded.model.report.attempts.first().outcome)
        assertEquals(listOf(BackendSettings(BackendMode.Auto, speculativeDecoding = true)), runtime.loads)
    }

    @Test
    fun `other settings reload the model, and unload frees it`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        val engine = engineFor(runtime)
        val viewModel = ModelViewModel(runtime, engine, dispatcher())
        viewModel.load()
        viewModel.load()
        assertEquals("the same settings load once", 1, runtime.loads.size)

        viewModel.setMode(BackendMode.CpuOnly)
        viewModel.load()

        assertEquals(BackendMode.CpuOnly, runtime.loads.last().mode)
        assertEquals(1, runtime.engine.unloads)
        viewModel.unload()
        assertEquals(EngineState.Unloaded, viewModel.uiState.value.engine)
        assertEquals(2, runtime.engine.unloads)
    }

    // ---------------------------------------------------------------- chat

    @Test
    fun `chat streams the answer and records the turn's numbers`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        runtime.engine.reply = { _, _ -> listOf("You spent", " ₹12,000", ".") }
        val engine = engineFor(runtime)
        engine.load(BackendSettings())
        val viewModel = ChatViewModel(engine, assets, dispatcher())
        viewModel.setSystemPrompt("Be brief.")
        viewModel.setInput("How much did I spend?")

        viewModel.send()

        val turn = viewModel.uiState.value.turns.single()
        assertEquals("You spent ₹12,000.", turn.answer)
        assertEquals(TurnStatus.Done, turn.status)
        val metrics = turn.metrics!!
        assertEquals("GPU", metrics.backend)
        assertEquals(FakeLlmEngine.DECODE_RATE, metrics.tokensPerSecond)
        assertTrue(metrics.readSystemPrompt)
        assertTrue(metrics.contextTokens!! > FakeLlmEngine.PROMPT_TOKENS)
        assertNotNull(metrics.timeToFirstTokenMs)
        val parent = runtime.engine.opened.single()
        assertEquals("Be brief.", parent.options.systemPrompt)
        assertTrue(parent.options.prefillSystemPrompt)
        assertEquals("turns run on a fork, never on the parent", emptyList<String>(), parent.prompts)
        assertEquals(listOf("How much did I spend?"), parent.forks.single().prompts)
    }

    @Test
    fun `a follow-up continues on the same fork`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        val engine = engineFor(runtime)
        engine.load(BackendSettings())
        val viewModel = ChatViewModel(engine, assets, dispatcher())

        viewModel.ask(SeedQuestion("s1", "en", "First?", null))
        viewModel.ask(SeedQuestion("s2", "hinglish", "Aur?", """{"tool":"get_owed"}"""))

        val fork = runtime.engine.opened.single().forks.single()
        assertEquals(listOf("First?", "Aur?"), fork.prompts)
        assertEquals("""{"tool":"get_owed"}""", viewModel.uiState.value.turns.last().expected)
        assertFalse(viewModel.uiState.value.turns.last().metrics!!.readSystemPrompt)
    }

    @Test
    fun `stop cancels the turn, drops its fork and forks the parent again`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        runtime.engine.reply = { _, _ -> List(10) { " word" } }
        runtime.engine.chunkDelayMillis = 100
        val engine = engineFor(runtime)
        engine.load(BackendSettings())
        val viewModel = ChatViewModel(engine, assets, dispatcher())
        viewModel.setInput("Tell me a long story")
        viewModel.send()
        advanceTimeBy(350)
        assertTrue(viewModel.uiState.value.generating)

        viewModel.stop()
        runCurrent()

        val stopped = viewModel.uiState.value.turns.single()
        assertEquals(TurnStatus.Stopped, stopped.status)
        assertEquals(" word word word", stopped.answer)
        assertEquals(ChatNotice.Reforked, viewModel.uiState.value.notice)
        val parent = runtime.engine.opened.single()
        val (cancelled, fresh) = parent.forks
        assertEquals(SessionState.Closed, cancelled.state)
        assertEquals(SessionState.Ready, fresh.state)

        runtime.engine.chunkDelayMillis = 0
        viewModel.setInput("Short one")
        viewModel.send()

        assertEquals(TurnStatus.Done, viewModel.uiState.value.turns.last().status)
        assertEquals(listOf("Short one"), fresh.prompts)
    }

    @Test
    fun `sending with no model loaded says to load it`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        val viewModel = ChatViewModel(engineFor(runtime), assets, dispatcher())
        viewModel.setInput("Hi")

        viewModel.send()

        assertEquals(ChatNotice.NotLoaded, viewModel.uiState.value.notice)
        assertTrue(viewModel.uiState.value.turns.isEmpty())
    }

    @Test
    fun `a runtime error fails the turn without crashing`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        runtime.engine.failure = IllegalStateException("Failed to invoke the compiled model")
        val engine = engineFor(runtime)
        engine.load(BackendSettings())
        val viewModel = ChatViewModel(engine, assets, dispatcher())
        viewModel.setInput("Hi")

        viewModel.send()

        val turn = viewModel.uiState.value.turns.single()
        assertEquals(TurnStatus.Failed, turn.status)
        assertEquals("IllegalStateException: Failed to invoke the compiled model", turn.error)
    }

    @Test
    fun `a new system prompt or a reloaded model opens a new parent`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        val engine = engineFor(runtime)
        engine.load(BackendSettings())
        val viewModel = ChatViewModel(engine, assets, dispatcher())
        viewModel.useToolsPreset()
        assertTrue(viewModel.uiState.value.systemPrompt.startsWith("You are Valo. Today is"))
        viewModel.ask(SeedQuestion("s1", "en", "One", null))

        viewModel.setSystemPrompt("")
        viewModel.ask(SeedQuestion("s1", "en", "Two", null))
        engine.load(BackendSettings(BackendMode.CpuOnly))
        viewModel.ask(SeedQuestion("s1", "en", "Three", null))

        val parents = runtime.engine.opened
        assertEquals(3, parents.size)
        assertNull("an empty prompt has no system prompt", parents[1].options.systemPrompt)
        assertFalse(parents[1].options.prefillSystemPrompt)
        assertEquals(2, viewModel.uiState.value.seeds.size)
    }

    // ---------------------------------------------------------------- extract

    @Test
    fun `extraction runs the S1 prompt with its schema and compares fields with the template and the truth`() =
        runTest {
            val runtime = FakePlaygroundRuntime(modelFile())
            runtime.engine.reply = { _, _ -> MODEL_REPLY.chunked(7) }
            val engine = engineFor(runtime)
            engine.load(BackendSettings())
            val repository = FakePipelineRepository(personaState())
            val viewModel = ExtractViewModel(repository, FakeFixtures(), engine, assets, dispatcher())
            val choice = viewModel.uiState.value.choices.single()
            viewModel.select(choice)

            viewModel.run()

            val state = viewModel.uiState.value
            assertEquals(MODEL_REPLY, state.raw)
            val comparison = state.comparison!!
            assertTrue(comparison.validJson)
            assertEquals(PipelineReading.Read, comparison.reading)
            assertEquals(TemplateOutcome.Transaction("bank_credit_a"), comparison.template)
            val amount = comparison.rows.first { it.field == ExtractField.Amount }
            assertEquals(FieldRow(ExtractField.Amount, "35000.00", "35000.00", "35000.00"), amount)
            val kind = comparison.rows.first { it.field == ExtractField.Kind }
            assertEquals("INCOME", kind.model)
            assertEquals("INTERNAL_TRANSFER", kind.truth)
            assertEquals(8, comparison.modelCorrect)
            assertTrue(state.timing!!.readSystemPrompt)

            val parent = runtime.engine.opened.single()
            assertEquals("Extract the transaction.", parent.options.systemPrompt)
            assertTrue(parent.options.constrainedOutput)
            val fork = parent.forks.single()
            assertEquals("""{"type": "object"}""", fork.generationOptions.single().jsonSchema)
            assertEquals(
                listOf("Sender: BZ-KSTRBK-T", "Channel: sms", "Message:", MESSAGE_TEXT).joinToString("\n"),
                fork.prompts.single(),
            )
            assertEquals("each extraction's fork is closed", SessionState.Closed, fork.state)
            assertTrue("the model's output never reaches the ledger", repository.confirmed.isEmpty())
        }

    @Test
    fun `pasted text has no truth, and a reply that isn't JSON is flagged`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        runtime.engine.reply = { _, _ -> listOf("Sorry, ", "I can't.") }
        val engine = engineFor(runtime)
        engine.load(BackendSettings())
        val viewModel = ExtractViewModel(FakePipelineRepository(), FakeFixtures(), engine, assets, dispatcher())
        viewModel.setSource(ExtractSource.Paste)
        viewModel.setPasted("Rs.120 paid to CHAI POINT via UPI")

        viewModel.run()

        val comparison = viewModel.uiState.value.comparison!!
        assertFalse(comparison.validJson)
        assertFalse(comparison.hasTruth)
        assertNull(comparison.modelCorrect)
        assertNull(comparison.reading)
    }

    @Test
    fun `extraction without a model, or with a failing one, says so`() = runTest {
        val runtime = FakePlaygroundRuntime(modelFile())
        val engine = engineFor(runtime)
        val viewModel = ExtractViewModel(FakePipelineRepository(), FakeFixtures(), engine, assets, dispatcher())
        viewModel.setSource(ExtractSource.Paste)
        viewModel.setPasted("Rs.120 paid")

        viewModel.run()
        assertTrue(viewModel.uiState.value.notLoaded)

        engine.load(BackendSettings())
        runtime.engine.failure = IllegalStateException("boom")
        viewModel.run()

        assertEquals("IllegalStateException: boom", viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.running)
    }

    private fun personaState(): PipelineState {
        val message = RawMessage(
            "sal-m00001",
            SourceType.SMS,
            "BZ-KSTRBK-T",
            MESSAGE_TEXT,
            Instant.parse("2026-01-02T04:34:46Z"),
        )
        val trace = MessageTrace(message, MessageOutcome.ACCEPTED, null, null, origin = MessageOrigin.FIXTURE)
        return PipelineState(
            messages = listOf(trace),
            fixture = TestLedger.truth,
            regions = ActiveRegions(listOf(IndiaPack)),
        )
    }

    private class FakeFixtures : FixtureFiles {
        override fun read(path: String): String? = if (path == "salaried/messages.jsonl") FIXTURE_LINE else null

        override fun exists(path: String): Boolean = read(path) != null
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MESSAGE_TEXT = "KESTREL: A/c XX8367 credited with INR 35,000.00 on 02-Jan-26 by IMPS from " +
            "ARJUN MEHTA. Ref 600210721189. Avl Bal INR 1,67,400.00"

        const val FIXTURE_LINE = """{"id": "sal-m00001", "text": "", "truth": {"is_txn": true, """ +
            """"kind": "INTERNAL_TRANSFER", "amount": 3500000, "direction": "CREDIT", "account_last4": "8367", """ +
            """"merchant": "ARJUN MEHTA", "ref_no": "600210721189", "balance": 16740000, "date": "2026-01-02"}}"""

        const val MODEL_REPLY = """{"is_txn": true, "kind": "INCOME", "amount": "35,000.00", """ +
            """"direction": "CREDIT", "account_last4": "8367", """ +
            """"merchant": "ARJUN MEHTA", "ref_no": "600210721189", """ +
            """"balance": "1,67,400.00", "date": "02-Jan-26"}"""

        val SEEDS = """
            {"id": "seed-1", "language": "en", "question": "How much did I spend this month?", "expected": {"tool": "get_total_spend"}}
            {"id": "seed-2", "language": "hinglish", "question": "Is mahine kitna kharcha kiya?", "expected": {"tool": "get_total_spend"}}
        """.trimIndent()
    }
}
