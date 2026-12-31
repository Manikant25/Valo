package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.ai.llm.remote.LlmProcessDiedException
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.FakeExtractionModel
import com.manikant.valo.core.data.llm.FakeLlmEngine
import com.manikant.valo.core.data.llm.ModelAvailability
import com.manikant.valo.core.data.llm.TestPrompts
import com.manikant.valo.core.data.pipeline.ModelQueue
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.database.InMemoryNoteStore
import com.manikant.valo.core.database.InMemoryPlanStore
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalPriority
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.ContinuationInterceptor
import kotlin.time.Clock
import kotlin.time.Instant

class OnDeviceAssistantRuntimeTest {

    private val pipeline = MutableStateFlow(PipelineState())
    private val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-12-19T06:30:00Z")
    }

    private val notes = DefaultNoteRepository(InMemoryNoteStore(), clock)
    private val plan = InMemoryPlanStore()

    private fun TestScope.runtime(model: FakeExtractionModel): Pair<OnDeviceAssistantRuntime, ExtractionModelHost> {
        val host = ExtractionModelHost(model, { TestPrompts.s1 }, StandardTestDispatcher(testScheduler))
        val runtime = OnDeviceAssistantRuntime(
            host = host,
            pipeline = pipeline,
            clock = clock,
            toolDispatcher = UnconfinedTestDispatcher(testScheduler),
            notes = notes,
            goals = GoalSource.of(plan),
        )
        return runtime to host
    }

    private suspend fun OnDeviceAssistantRuntime.events(question: String): List<AssistantEvent> =
        ask(AssistantRequest(question), NumberingStyle.Indian).toList()

    @Test
    fun `without a model a question Lite can't answer fails as unavailable and Valo rests`() = runTest {
        val (runtime, host) = runtime(FakeExtractionModel(availability = ModelAvailability.Missing("/models/x")))
        host.refresh()
        testScheduler.advanceUntilIdle()

        assertEquals(AssistantStatus.Resting(RestReason.NO_MODEL), runtime.currentStatus)
        val events = runtime.events("Am I spending more on food than usual?")
        assertEquals(listOf(AssistantEvent.Failed(FailureReason.MODEL_UNAVAILABLE, emptyList())), events)
    }

    /** #243 QA-23: with no model, a plain question gets Valo Lite's answer, written from the tool's result. */
    @Test
    fun `without a model a plain question gets Valo Lite's answer`() = runTest {
        val (runtime, host) = runtime(FakeExtractionModel(availability = ModelAvailability.Missing("/models/x")))
        host.refresh()
        testScheduler.advanceUntilIdle()

        val events = runtime.events("How much did I spend this month?")

        assertTrue(events[0] is AssistantEvent.CheckingData)
        val finished = events[1] as AssistantEvent.ToolFinished
        assertTrue(finished.outcome is ToolOutcome.Done)
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals("I haven't seen any spending this month yet.", answer.text)
        assertEquals(listOf(finished.outcome), answer.toolRuns)
    }

    /** #243 QA-24: a model copied or downloaded while Valo rests is picked up without a restart. */
    @Test
    fun `a model that arrives later wakes Valo when the chat looks again`() = runTest {
        val model = FakeExtractionModel(availability = ModelAvailability.Missing("/models/x"))
        val (runtime, host) = runtime(model)
        host.refresh()
        testScheduler.advanceUntilIdle()
        assertEquals(AssistantStatus.Resting(RestReason.NO_MODEL), runtime.currentStatus)

        model.availability = ModelAvailability.Present
        runtime.refreshModel()
        testScheduler.advanceUntilIdle()

        assertEquals(AssistantStatus.Asleep, runtime.currentStatus)
        assertEquals("looking doesn't load it", 0, model.loads)
    }

    @Test
    fun `the chat loads the shared model once and answers from a tool`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { prompt ->
            if (prompt.contains(
                    "Result of get_owed",
                )
            ) {
                listOf("You owe nothing.")
            } else {
                listOf("""{"tool": "get_owed"}""")
            }
        }
        val (runtime, host) = runtime(model)

        val first = runtime.events("What do I owe?")
        assertEquals(AssistantEvent.PreparingModel, first.first())
        val answer = (first.last() as AssistantEvent.Answered).answer
        assertEquals("You owe nothing.", answer.text)
        assertEquals("get_owed", answer.toolRuns.single().call.name)

        val second = runtime.events("And now?")
        assertTrue(AssistantEvent.PreparingModel !in second)
        assertEquals(1, model.loads)
        assertTrue("the host and the chat share one engine", host.loadedEngine === model.engine)
    }

    @Test
    fun `a question's ledger work runs on the tool dispatcher, not the collector's thread (QA-15)`() = runTest {
        // The chat collects on the main thread: anything built inside the flow ran there before.
        val tools = StandardTestDispatcher(testScheduler, name = "tools")
        val seenOn = mutableListOf<ContinuationInterceptor?>()
        val model = FakeExtractionModel()
        model.engine.reply = { prompt ->
            if (prompt.contains(
                    "Result of get_owed",
                )
            ) {
                listOf("You owe nothing.")
            } else {
                listOf("""{"tool": "get_owed"}""")
            }
        }
        val runtime = OnDeviceAssistantRuntime(
            host = ExtractionModelHost(model, { TestPrompts.s1 }, StandardTestDispatcher(testScheduler)),
            pipeline = pipeline,
            clock = clock,
            toolDispatcher = tools,
            // Read while the tools' ledger is built: a stand-in for every transaction being read.
            goals = GoalSource {
                seenOn += currentCoroutineContext()[ContinuationInterceptor]
                emptyList()
            },
        )

        val events = runtime.events("What do I owe?")

        assertTrue(events.last() is AssistantEvent.Answered)
        assertTrue("the ledger was built", seenOn.isNotEmpty())
        assertTrue("every build ran on the tool dispatcher: $seenOn", seenOn.all { it === tools })
    }

    @Test
    fun `the tools' ledger is built once per pipeline ledger, not per question`() = runTest {
        val (runtime, _) = runtime(FakeExtractionModel())
        val first = runtime.pipelineLedger()
        assertTrue("same ledger, same build", first === runtime.pipelineLedger())

        // A different ledger (the state flow drops an equal one).
        pipeline.value =
            pipeline.value.copy(ledger = pipeline.value.ledger.copy(merchantAliases = mapOf("old" to "new")))
        assertFalse("a new pipeline ledger builds again", first === runtime.pipelineLedger())
    }

    @Test
    fun `typing a question loads the model and opens its session before it is sent`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { prompt ->
            if (prompt.contains(
                    "Result of get_owed",
                )
            ) {
                listOf("You owe nothing.")
            } else {
                listOf("""{"tool": "get_owed"}""")
            }
        }
        val (runtime, host) = runtime(model)

        runtime.prepare()
        testScheduler.advanceUntilIdle()
        assertEquals(1, model.loads)
        assertTrue(host.loadedEngine != null)

        val events = runtime.events("What do I owe?")
        assertTrue("no wake-up after getting ready", AssistantEvent.PreparingModel !in events)
        assertEquals("You owe nothing.", (events.last() as AssistantEvent.Answered).answer.text)
        assertEquals(1, model.loads)
    }

    @Test
    fun `going to the background frees the model, unless extraction is using it`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hello.") }
        val (runtime, host) = runtime(model)

        runtime.events("Hi?")
        pipeline.value = PipelineState(modelQueue = ModelQueue(running = true))
        runtime.onBackground()
        assertTrue("extraction keeps its model", host.loadedEngine != null)
        assertTrue("the chat's sessions are closed", model.engine.opened.all { !it.isUsable })

        pipeline.value = PipelineState()
        runtime.onBackground()
        assertEquals(null, host.loadedEngine)
        assertEquals(1, model.engine.unloads)

        assertTrue(runtime.events("Back?").last() is AssistantEvent.Answered)
        assertEquals(2, model.loads)
    }

    @Test
    fun `a runtime failure ends the question and puts the model in lite mode`() = runTest {
        val model = FakeExtractionModel()
        model.engine.failure = IllegalStateException("GPU lost")
        val (runtime, _) = runtime(model)

        val failed = runtime.events("Hi?").last() as AssistantEvent.Failed
        assertEquals(FailureReason.MODEL_ERROR, failed.reason)
        testScheduler.advanceUntilIdle()
        assertEquals(AssistantStatus.Resting(RestReason.FAILED), runtime.currentStatus)
    }

    @Test
    fun `a model process stopped mid-answer gets the question asked again on a new one`() = runTest {
        // Seen on the Fold4: Android's low-memory killer stopped the model's process mid-question.
        val model = FakeExtractionModel()
        model.engine.reply = { prompt ->
            if (prompt.contains(
                    "Result of get_owed",
                )
            ) {
                listOf("You owe nothing.")
            } else {
                listOf("""{"tool": "get_owed"}""")
            }
        }
        model.engine.failOnce = LlmProcessDiedException()
        val logged = mutableListOf<String>()
        val host = ExtractionModelHost(model, { TestPrompts.s1 }, StandardTestDispatcher(testScheduler))
        val runtime = OnDeviceAssistantRuntime(
            host = host,
            pipeline = pipeline,
            clock = clock,
            toolDispatcher = UnconfinedTestDispatcher(testScheduler),
            log = { error, retried -> logged += "${error.javaClass.simpleName} retried=$retried" },
        )

        val events = runtime.events("What do I owe?")
        assertTrue(AssistantEvent.AnswerRetracted in events)
        assertEquals("You owe nothing.", (events.last() as AssistantEvent.Answered).answer.text)
        assertEquals(listOf("LlmProcessDiedException retried=false"), logged)
        assertEquals(2, model.loads)
        testScheduler.advanceUntilIdle()
        assertTrue(runtime.currentStatus !is AssistantStatus.Resting)
    }

    @Test
    fun `a process that stops again ends the question, once`() = runTest {
        val model = FakeExtractionModel()
        model.engine.failure = LlmProcessDiedException()
        val (runtime, _) = runtime(model)

        val events = runtime.events("What do I owe?")
        assertEquals(FailureReason.MODEL_ERROR, (events.last() as AssistantEvent.Failed).reason)
        assertEquals(1, events.count { it is AssistantEvent.Failed })
    }

    @Test
    fun `a model process killed mid-question loads again and the question is asked once more`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hello.") }
        model.engine.deaths = 1
        val (runtime, _) = runtime(model)

        val events = runtime.events("Hi?")

        assertTrue(AssistantEvent.RestartingModel in events)
        assertEquals("Hello.", (events.last() as AssistantEvent.Answered).answer.text)
        assertEquals(2, model.loads)
        assertEquals(AssistantStatus.Ready, runtime.currentStatus)
    }

    @Test
    fun `a second death ends the question with ask me again, and the next question starts the model`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hello.") }
        model.engine.deaths = 2
        val (runtime, _) = runtime(model)

        val failed = runtime.events("Hi?").last() as AssistantEvent.Failed

        assertEquals(FailureReason.MODEL_ERROR, failed.reason)
        testScheduler.advanceUntilIdle()
        assertFalse("never 'couldn't start'", runtime.currentStatus is AssistantStatus.Resting)
        assertTrue(runtime.events("Again?").last() is AssistantEvent.Answered)
    }

    @Test
    fun `a model process killed while idle comes back as getting ready again`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hello.") }
        val (runtime, _) = runtime(model)
        runtime.events("Hi?")

        model.engine.die() // the system killed the process for memory

        val events = runtime.events("Still there?")
        assertEquals(AssistantEvent.RestartingModel, events.first())
        assertTrue(AssistantEvent.PreparingModel !in events)
        assertTrue(events.last() is AssistantEvent.Answered)
    }

    @Test
    fun `a memory trim frees the idle model, unless extraction is using it`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hello.") }
        val (runtime, host) = runtime(model)
        runtime.events("Hi?")

        pipeline.value = PipelineState(modelQueue = ModelQueue(running = true))
        runtime.trimMemory()
        assertTrue("extraction keeps its model", host.loadedEngine != null)
        assertTrue("the prepared session is closed", model.engine.opened.all { !it.isUsable })

        pipeline.value = PipelineState()
        runtime.trimMemory()
        assertEquals(null, host.loadedEngine)
    }

    @Test
    fun `a memory trim never drops the model mid-question`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hel", "lo.") }
        model.engine.chunkDelayMillis = 1_000
        val (runtime, host) = runtime(model)

        val question = async { runtime.events("Hi?") }
        testScheduler.advanceTimeBy(500)
        testScheduler.runCurrent()
        runtime.trimMemory()

        assertTrue(host.loadedEngine != null)
        assertTrue(question.await().last() is AssistantEvent.Answered)
        assertEquals(0, model.engine.unloads)
    }

    @Test
    fun `remember that saves a note without the model, even in lite mode`() = runTest {
        val model = FakeExtractionModel(availability = ModelAvailability.Missing("/models/x"))
        val (runtime, host) = runtime(model)
        host.refresh()
        testScheduler.advanceUntilIdle()

        val events = runtime.events("Remember that 8,000 to Ramesh is rent")
        val saved = notes.all().single()
        assertEquals(listOf(AssistantEvent.NoteSaved(saved.id, "8,000 to Ramesh is rent")), events)
        assertEquals(clock.now(), saved.createdAt)
        assertEquals(0, model.loads)
    }

    @Test
    fun `a question carries the notes that share a word with it`() = runTest {
        notes.add("8,000 to Ramesh is rent")
        notes.add("Gym is a yearly plan")
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hello.") }
        val (runtime, _) = runtime(model)

        runtime.events("How much rent did I pay?")
        val prompt = model.engine.opened.flatMap { it.prompts }.first()
        assertTrue(prompt, prompt.contains("The user's notes:\n- 8,000 to Ramesh is rent"))
        assertTrue(prompt, !prompt.contains("Gym"))
    }

    @Test
    fun `the safety gate stops scams and advice before notes and the model`() = runTest {
        val model = FakeExtractionModel()
        val (runtime, _) = runtime(model)

        val scam = runtime.events("Should I share my OTP with the delivery person? Remember that").single()
        assertEquals(AssistantEvent.Guarded(GateVerdict.Scam("share-secret-question"), ScamText.GENERIC), scam)
        val advice = runtime.events("Should I invest in gold?").single()
        assertEquals(AssistantEvent.Guarded(GateVerdict.OutOfScope(AdviceTopic.INVESTMENT), ScamText.GENERIC), advice)
        assertEquals(emptyList<Any>(), notes.all())
        assertEquals(0, model.loads)
    }

    @Test
    fun `the chat's snapshot and goal tool see the goals set up in Plan`() = runTest {
        plan.saveGoal(goal("goal-bike", "New bike", 5_000_000L))
        val model = FakeExtractionModel()
        model.engine.reply = { prompt ->
            if (prompt.contains("Result of get_goal_status")) {
                listOf("You're saving for a new bike.")
            } else {
                listOf("""{"tool": "get_goal_status", "args": {"goal_id": "goal-bike"}}""")
            }
        }
        val (runtime, _) = runtime(model)

        val answer = (runtime.events("Am I on track for my bike?").last() as AssistantEvent.Answered).answer
        val prompt = model.engine.opened.first().prompts.first()
        assertTrue(prompt, prompt.contains("Goal ids: goal-bike = New bike"))
        val run = answer.toolRuns.single()
        assertTrue("goal_id resolves: $run", run is ToolOutcome.Done)
        assertTrue(run.json.toString(), run.json.toString().contains("New bike"))
    }

    @Test
    fun `a goal added, changed or removed shows up in the next question`() = runTest {
        val model = FakeExtractionModel()
        model.engine.reply = { listOf("Hello.") }
        val (runtime, _) = runtime(model)
        val lastPrompt = { model.engine.opened.last { it.prompts.isNotEmpty() }.prompts.first() }

        runtime.events("Any goals?")
        assertFalse(lastPrompt(), lastPrompt().contains("Goal ids:"))

        plan.saveGoal(goal("goal-trip", "Hill trip", 3_000_000L))
        runtime.events("Any goals?")
        assertTrue(lastPrompt(), lastPrompt().contains("goal-trip = Hill trip"))

        plan.saveGoal(goal("goal-trip", "Beach trip", 3_000_000L))
        runtime.events("Any goals?")
        assertTrue(lastPrompt(), lastPrompt().contains("goal-trip = Beach trip"))
        assertFalse(lastPrompt(), lastPrompt().contains("Hill trip"))

        plan.deleteGoal("goal-trip")
        runtime.events("Any goals?")
        assertFalse(lastPrompt(), lastPrompt().contains("Goal ids:"))
    }

    @Test
    fun `goals reach the chat in Plan's order, higher priority first`() = runTest {
        plan.saveGoal(goal("goal-a", "Laptop", 1_000_000L, LocalDate(2027, 3, 1)))
        plan.saveGoal(goal("goal-b", "Emergency fund", 2_000_000L, LocalDate(2027, 9, 1), GoalPriority.HIGH))
        plan.saveGoal(goal("goal-c", "Phone", 500_000L, LocalDate(2027, 1, 1)))

        val order = GoalSource.of(plan).goals().map { it.id }

        assertEquals(listOf("goal-b", "goal-c", "goal-a"), order)
    }

    private fun goal(
        id: String,
        name: String,
        targetMinor: Long,
        date: LocalDate = LocalDate(2027, 6, 1),
        priority: GoalPriority = GoalPriority.NORMAL,
    ) = Goal(
        id = id,
        name = name,
        target = Money(targetMinor, Currency.INR),
        targetDate = date,
        tracking = GoalTracking.VIRTUAL_ENVELOPE,
        priority = priority,
    )
}
