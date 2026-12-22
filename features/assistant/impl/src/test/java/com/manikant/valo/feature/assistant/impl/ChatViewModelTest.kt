package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.AssistantAnswer
import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.ai.assistant.TurnContext
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.data.assistant.RestReason
import com.manikant.valo.domain.tools.QuestionTerms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val runtime = FakeRuntime()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val app = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private fun TestScope.viewModel(): ChatViewModel =
        ChatViewModel(runtime, app.lifecycle).also { testScheduler.advanceUntilIdle() }

    @Test
    fun `a question streams into Valo's bubble and ends with its tool runs`() = runTest(dispatcher) {
        val run = AssistantPreviewData.spendRun
        runtime.script = {
            flow {
                emit(AssistantEvent.CheckingData(run.call))
                emit(AssistantEvent.ToolFinished(run))
                emit(AssistantEvent.AnswerDelta("You've spent "))
                emit(AssistantEvent.AnswerDelta("₹21,300."))
                emit(AssistantEvent.Answered(AssistantAnswer("You've spent ₹21,300.", listOf(run), TurnContext(TODAY))))
            }
        }
        val vm = viewModel()
        vm.onInputChange("How much did I spend?")
        vm.send(NumberingStyle.Indian)
        assertEquals(ChatPhase.Preparing, vm.state.value.phase)
        assertEquals("", vm.state.value.input)
        testScheduler.advanceUntilIdle()

        val state = vm.state.value
        assertEquals(ChatPhase.Idle, state.phase)
        val answer = state.messages.last() as ChatMessage.FromValo
        assertEquals("You've spent ₹21,300.", answer.text)
        assertEquals(false, answer.streaming)
        assertEquals(listOf(run), answer.toolRuns)
        assertEquals(42, answer.basis.transactions)
        assertEquals(NumberingStyle.Indian, runtime.numbering)
    }

    @Test
    fun `finished exchanges go back as history, failed ones don't`() = runTest(dispatcher) {
        var answers = 0
        runtime.script = {
            flow {
                answers++
                if (answers == 2) {
                    emit(AssistantEvent.Failed(FailureReason.MALFORMED_REPLY, emptyList()))
                } else {
                    emit(AssistantEvent.Answered(AssistantAnswer("Answer $answers.", emptyList(), TurnContext(TODAY))))
                }
            }
        }
        val vm = viewModel()
        listOf("First?", "Second?", "Third?").forEach {
            vm.ask(it, NumberingStyle.Indian)
            testScheduler.advanceUntilIdle()
        }
        assertEquals(listOf("First?"), runtime.requests.last().history.map { it.question })
        assertEquals(FailureReason.MALFORMED_REPLY, (vm.state.value.messages[3] as ChatMessage.FromValo).failure)
    }

    @Test
    fun `stop keeps the text so far and frees the chat`() = runTest(dispatcher) {
        runtime.script = {
            flow {
                emit(AssistantEvent.AnswerDelta("Most of it went on "))
                awaitCancellation()
            }
        }
        val vm = viewModel()
        vm.ask("Why is my balance low?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(ChatPhase.Answering, vm.state.value.phase)

        vm.stop()
        testScheduler.advanceUntilIdle()
        val answer = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals("Most of it went on ", answer.text)
        assertTrue(answer.stopped)
        assertEquals(ChatPhase.Idle, vm.state.value.phase)
    }

    @Test
    fun `while resting nothing is asked`() = runTest(dispatcher) {
        runtime.status.value = AssistantStatus.Resting(RestReason.NO_MODEL)
        val vm = viewModel()
        vm.ask("Hi?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.messages.isEmpty())
        assertTrue(runtime.requests.isEmpty())
    }

    @Test
    fun `clear empties the chat`() = runTest(dispatcher) {
        runtime.script =
            { flow { emit(AssistantEvent.Answered(AssistantAnswer("Hi.", emptyList(), TurnContext(TODAY)))) } }
        val vm = viewModel()
        vm.ask("Hi?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        vm.clear()
        assertTrue(vm.state.value.messages.isEmpty())
    }

    @Test
    fun `the app going to the background stops the answer and frees the model`() = runTest(dispatcher) {
        runtime.script = {
            flow {
                emit(AssistantEvent.AnswerDelta("Most of it"))
                awaitCancellation()
            }
        }
        val vm = viewModel()
        vm.ask("Why?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        app.registry.currentState = Lifecycle.State.CREATED
        testScheduler.advanceUntilIdle()
        assertEquals(1, runtime.backgrounded)
        assertTrue((vm.state.value.messages.last() as ChatMessage.FromValo).stopped)
    }

    @Test
    fun `editing the filter asks again with the edit and replaces the answer`() = runTest(dispatcher) {
        val run = AssistantPreviewData.foodRun
        val term = AssistantPreviewData.foodTerm
        val context = TurnContext(TODAY, terms = QuestionTerms("food?", listOf(term)))
        runtime.script = {
            flow { emit(AssistantEvent.Answered(AssistantAnswer("₹6,300 on food.", listOf(run), context))) }
        }
        val vm = viewModel()
        vm.ask("How much on food?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val first = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals(listOf(term), first.filterTerms)
        assertEquals(first.id, vm.state.value.editableAnswerId)

        val edited = term.copy(excluded = setOf("groceries"))
        runtime.script = {
            flow {
                val terms = QuestionTerms("", listOf(edited))
                val answer = AssistantAnswer("₹4,000 on food.", listOf(run), context.copy(terms = terms))
                emit(AssistantEvent.Answered(answer))
            }
        }
        vm.editFilter(first.id, "food", setOf("groceries"), NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        val request = runtime.requests.last()
        assertEquals("How much on food?", request.question)
        assertEquals(mapOf("food" to setOf("groceries")), request.termEdits)
        val messages = vm.state.value.messages
        assertEquals(2, messages.size)
        val answer = messages.last() as ChatMessage.FromValo
        assertEquals("₹4,000 on food.", answer.text)
        assertEquals(setOf("groceries"), answer.filterTerms.single().excluded)
    }

    @Test
    fun `only the last finished answer can be edited`() = runTest(dispatcher) {
        runtime.script = {
            flow { emit(AssistantEvent.Answered(AssistantAnswer("Hi.", emptyList(), TurnContext(TODAY)))) }
        }
        val vm = viewModel()
        vm.ask("One?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        vm.ask("Two?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        vm.editFilter(1, "food", setOf("groceries"), NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(2, runtime.requests.size)
        assertEquals(3L, vm.state.value.editableAnswerId)
    }

    @Test
    fun `a note to remember is confirmed, and is not history for the next question`() = runTest(dispatcher) {
        runtime.script = { flow { emit(AssistantEvent.NoteSaved("n1", "8,000 to Ramesh is rent")) } }
        val vm = viewModel()
        vm.ask("Remember that 8,000 to Ramesh is rent", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        val saved = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals("8,000 to Ramesh is rent", saved.savedNote)
        assertEquals(false, saved.streaming)
        assertEquals(ChatPhase.Idle, vm.state.value.phase)
        assertEquals(null, vm.state.value.editableAnswerId)

        runtime.script = { flow {} }
        vm.ask("How much rent did I pay?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList<Any>(), runtime.requests.last().history)
    }

    @Test
    fun `a message the gate stops ends with its verdict and is not history`() = runTest(dispatcher) {
        val verdict = GateVerdict.OutOfScope(AdviceTopic.TAX)
        runtime.script = { flow { emit(AssistantEvent.Guarded(verdict, ScamText.GENERIC)) } }
        val vm = viewModel()
        vm.ask("How can I save tax?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        val stopped = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals(verdict, stopped.guarded)
        assertEquals(ChatPhase.Idle, vm.state.value.phase)
        runtime.script = { flow {} }
        vm.ask("And food?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList<Any>(), runtime.requests.last().history)
    }

    @Test
    fun `the chat is kept on the phone, comes back, and only this visit goes back to the model`() =
        runTest(dispatcher) {
            val history = ChatHistory.inMemory()
            runtime.script = {
                flow {
                    emit(
                        AssistantEvent.Answered(
                            AssistantAnswer("You've spent ₹21,300.", emptyList(), TurnContext(TODAY)),
                        ),
                    )
                }
            }
            val first = ChatViewModel(runtime, app.lifecycle, history).also { testScheduler.advanceUntilIdle() }
            first.ask("How much did I spend?", NumberingStyle.Indian)
            testScheduler.advanceUntilIdle()
            assertEquals(2, history.load().size)

            val second = ChatViewModel(runtime, app.lifecycle, history).also { testScheduler.advanceUntilIdle() }
            val restored = second.state.value.messages
            assertEquals("How much did I spend?", (restored[0] as ChatMessage.FromUser).text)
            assertEquals("You've spent ₹21,300.", (restored[1] as ChatMessage.FromValo).text)

            second.ask("And last month?", NumberingStyle.Indian)
            testScheduler.advanceUntilIdle()
            assertEquals(emptyList<Any>(), runtime.requests.last().history)
            assertEquals(listOf(0L, 1L, 2L, 3L), history.load().map { it.id })
        }

    @Test
    fun `clear chat deletes the stored chat too`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        runtime.script = {
            flow { emit(AssistantEvent.Answered(AssistantAnswer("Hello.", emptyList(), TurnContext(TODAY)))) }
        }
        val vm = ChatViewModel(runtime, app.lifecycle, history).also { testScheduler.advanceUntilIdle() }
        vm.ask("Hi?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        vm.clear()
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList<Any>(), history.load())
        assertEquals(emptyList<Any>(), vm.state.value.messages)
    }

    private class FakeRuntime : AssistantRuntime {
        override val status = MutableStateFlow<AssistantStatus>(AssistantStatus.Ready)
        override val currentStatus: AssistantStatus get() = status.value
        var script: () -> Flow<AssistantEvent> = { flow {} }
        val requests = mutableListOf<AssistantRequest>()
        var numbering: NumberingStyle? = null

        override fun ask(request: AssistantRequest, numbering: NumberingStyle): Flow<AssistantEvent> {
            requests += request
            this.numbering = numbering
            return script()
        }

        var backgrounded = 0

        override suspend fun onBackground() {
            backgrounded++
        }
    }

    private companion object {
        val TODAY = LocalDate(2026, 12, 19)
    }
}
