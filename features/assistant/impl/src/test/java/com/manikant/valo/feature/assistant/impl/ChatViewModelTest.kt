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
import com.manikant.valo.feature.assistant.impl.notify.AnswerNotices
import kotlinx.coroutines.CompletableDeferred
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
    fun `an answer with no words shows the failure's sentence, never an empty bubble`() = runTest(dispatcher) {
        runtime.script = {
            flow {
                emit(AssistantEvent.AnswerDelta("Here's "))
                emit(AssistantEvent.AnswerRetracted)
                emit(AssistantEvent.Answered(AssistantAnswer(" ", emptyList(), TurnContext(TODAY))))
            }
        }
        val vm = viewModel()
        vm.ask("Show my spending as a table", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        val answer = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals(FailureReason.EMPTY_ANSWER, answer.failure)
        assertEquals(false, answer.streaming)
    }

    @Test
    fun `the first letter typed gets the model ready, once per question`() = runTest(dispatcher) {
        val vm = viewModel()
        testScheduler.advanceUntilIdle()
        vm.onInputChange("H")
        vm.onInputChange("Ho")
        vm.onInputChange("How much")
        testScheduler.advanceUntilIdle()
        assertEquals(1, runtime.prepared)

        vm.onInputChange("")
        vm.onInputChange("W")
        testScheduler.advanceUntilIdle()
        assertEquals("typing again after clearing gets ready again", 2, runtime.prepared)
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
    fun `the app going to the background with no question frees the model at once`() = runTest(dispatcher) {
        viewModel()
        app.registry.currentState = Lifecycle.State.CREATED
        testScheduler.advanceUntilIdle()
        assertEquals(1, runtime.backgrounded)
    }

    @Test
    fun `a question left running finishes in the background, says so, then frees the model`() = runTest(dispatcher) {
        val done = CompletableDeferred<Unit>()
        runtime.script = {
            flow {
                emit(AssistantEvent.AnswerDelta("Most of it"))
                done.await()
                emit(
                    AssistantEvent.Answered(
                        AssistantAnswer("Most of it went on rent.", emptyList(), TurnContext(TODAY)),
                    ),
                )
            }
        }
        val notices = FakeAnswerNotices()
        val history = ChatHistory.inMemory()
        val vm = ChatViewModel(runtime, app.lifecycle, history, answers = notices)
            .also { testScheduler.advanceUntilIdle() }
        vm.ask("Where did it go?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("working"), notices.calls)

        app.registry.currentState = Lifecycle.State.CREATED
        testScheduler.advanceUntilIdle()
        // Still running: the model stays for it.
        assertEquals(0, runtime.backgrounded)
        assertTrue((vm.state.value.messages.last() as ChatMessage.FromValo).streaming)

        done.complete(Unit)
        testScheduler.advanceUntilIdle()
        val answer = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals("Most of it went on rent.", answer.text)
        val id = checkNotNull(vm.state.value.conversationId)
        assertEquals(listOf("working", "idle", "ready $id Where did it go? false"), notices.calls)
        assertEquals(1, runtime.backgrounded)
        // Saved, so the notification's thread opens at it.
        assertEquals(2, history.open(id)?.records?.size)
    }

    @Test
    fun `an answer that ends while the chat is visible posts nothing`() = runTest(dispatcher) {
        answering()
        val notices = FakeAnswerNotices()
        val vm = ChatViewModel(runtime, app.lifecycle, answers = notices).also { testScheduler.advanceUntilIdle() }
        vm.ask("How much?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("working", "idle"), notices.calls)
        assertEquals(0, runtime.backgrounded)
    }

    @Test
    fun `an answer that fails in the background says so kindly`() = runTest(dispatcher) {
        val done = CompletableDeferred<Unit>()
        runtime.script = {
            flow {
                done.await()
                emit(AssistantEvent.Failed(FailureReason.MODEL_UNAVAILABLE, emptyList()))
            }
        }
        val notices = FakeAnswerNotices()
        val vm = ChatViewModel(runtime, app.lifecycle, ChatHistory.inMemory(), answers = notices)
            .also { testScheduler.advanceUntilIdle() }
        vm.ask("How much?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        app.registry.currentState = Lifecycle.State.CREATED
        done.complete(Unit)
        testScheduler.advanceUntilIdle()
        val id = checkNotNull(vm.state.value.conversationId)
        assertEquals("ready $id How much? true", notices.calls.last())
    }

    @Test
    fun `an answer the user stopped before leaving posts nothing`() = runTest(dispatcher) {
        runtime.script = {
            flow {
                emit(AssistantEvent.AnswerDelta("Most"))
                awaitCancellation()
            }
        }
        val notices = FakeAnswerNotices()
        val vm = ChatViewModel(runtime, app.lifecycle, answers = notices).also { testScheduler.advanceUntilIdle() }
        vm.ask("Why?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        app.registry.currentState = Lifecycle.State.CREATED
        vm.stop()
        testScheduler.advanceUntilIdle()
        assertTrue(notices.calls.none { it.startsWith("ready") })
        assertEquals(1, runtime.backgrounded)
    }

    @Test
    fun `a notification opens its conversation once the chat is restored, and clears`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        val switch = ChatSwitch()
        answering()
        // An earlier session's chat, with its own switch (it is gone by the cold start).
        val first = ChatViewModel(runtime, app.lifecycle, history).also { testScheduler.advanceUntilIdle() }
        first.ask("Rent?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val rent = checkNotNull(first.state.value.conversationId)
        first.newChat()
        first.ask("Food?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        // A cold start: the notification's link arrives before the chat exists.
        switch.opener.open(rent)
        val notices = FakeAnswerNotices()
        val vm = ChatViewModel(runtime, app.lifecycle, history, switch, answers = notices)
        testScheduler.advanceUntilIdle()

        assertEquals(rent, vm.state.value.conversationId)
        assertEquals("Rent?", (vm.state.value.messages.first() as ChatMessage.FromUser).text)
        assertEquals(null, switch.pending.value)
        assertEquals("clear $rent", notices.calls.last())
    }

    @Test
    fun `the chat on screen clears its conversation's notice`() = runTest(dispatcher) {
        answering()
        val notices = FakeAnswerNotices()
        val vm = ChatViewModel(runtime, app.lifecycle, ChatHistory.inMemory(), answers = notices)
            .also { testScheduler.advanceUntilIdle() }
        vm.ask("Rent?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        vm.onScreenShown()
        assertEquals("clear ${vm.state.value.conversationId}", notices.calls.last())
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

    private fun answering(text: String = "You've spent ₹21,300.") {
        runtime.script = {
            flow { emit(AssistantEvent.Answered(AssistantAnswer(text, emptyList(), TurnContext(TODAY)))) }
        }
    }

    private fun TestScope.chat(history: ChatHistory): ChatViewModel =
        ChatViewModel(runtime, app.lifecycle, history).also { testScheduler.advanceUntilIdle() }

    private suspend fun ChatHistory.texts(id: Long): List<String?> = open(id)?.records.orEmpty().map { it.text }

    @Test
    fun `the chat is kept on the phone as a conversation titled from its first question`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        answering()
        val vm = chat(history)
        assertEquals(null, vm.state.value.conversationId)
        vm.ask("How much did I spend?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        val saved = history.conversations().single()
        assertEquals("How much did I spend?", saved.conversation.title)
        assertEquals(saved.conversation.id, vm.state.value.conversationId)
        assertEquals(listOf("How much did I spend?", "You've spent ₹21,300."), history.texts(saved.conversation.id))
    }

    @Test
    fun `a recent conversation comes back, and its earlier exchange goes back to the model`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        answering()
        chat(history).ask("How much did I spend?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        val second = chat(history)
        val restored = second.state.value.messages
        assertEquals("How much did I spend?", (restored[0] as ChatMessage.FromUser).text)
        assertEquals("You've spent ₹21,300.", (restored[1] as ChatMessage.FromValo).text)

        second.ask("And last month?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val sent = runtime.requests.last().history
        assertEquals(listOf("How much did I spend?"), sent.map { it.question })
        assertEquals(listOf("You've spent ₹21,300."), sent.map { it.answer })
        val id = history.conversations().single().conversation.id
        assertEquals(listOf(0L, 1L, 2L, 3L), history.open(id)?.records?.map { it.id })
    }

    @Test
    fun `a continued conversation sends its last two exchanges, and a new chat none`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        answering()
        val vm = chat(history)
        listOf("Rent?", "Fuel?", "Food?").forEach {
            vm.ask(it, NumberingStyle.Indian)
            testScheduler.advanceUntilIdle()
        }
        val rent = checkNotNull(vm.state.value.conversationId)
        vm.newChat()
        vm.ask("Hi?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList<Any>(), runtime.requests.last().history)

        vm.open(rent)
        testScheduler.advanceUntilIdle()
        vm.ask("And last month?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("Fuel?", "Food?"), runtime.requests.last().history.map { it.question })
    }

    @Test
    fun `new chat starts another conversation and keeps the first`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        answering()
        val vm = chat(history)
        vm.ask("Rent?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        vm.newChat()
        assertEquals(emptyList<Any>(), vm.state.value.messages)
        assertEquals(null, vm.state.value.conversationId)
        vm.ask("Fuel?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("Fuel?", "Rent?"), history.conversations().map { it.conversation.title })
        // Ids stay unique across conversations.
        assertEquals(listOf(2L, 3L), vm.state.value.messages.map { it.id })
    }

    @Test
    fun `a conversation opened from the history continues`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        answering()
        val vm = chat(history)
        vm.ask("Rent?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val rent = checkNotNull(vm.state.value.conversationId)
        vm.newChat()
        vm.ask("Fuel?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        vm.open(rent)
        testScheduler.advanceUntilIdle()
        assertEquals(rent, vm.state.value.conversationId)
        assertEquals("Rent?", (vm.state.value.messages.first() as ChatMessage.FromUser).text)
        vm.ask("And last month?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        assertEquals(4, history.open(rent)?.records?.size)
        assertEquals(rent, history.conversations().first().conversation.id)
    }

    @Test
    fun `clear chat deletes the open conversation only`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        answering("Hello.")
        val vm = chat(history)
        vm.ask("Hi?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        vm.newChat()
        vm.ask("Rent?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        vm.clear()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("Hi?"), history.conversations().map { it.conversation.title })
        assertEquals(emptyList<Any>(), vm.state.value.messages)
        assertEquals(null, vm.state.value.conversationId)
    }

    @Test
    fun `deleting the open conversation from the history starts a new chat`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        answering()
        val vm = chat(history)
        vm.ask("Rent?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val open = checkNotNull(vm.state.value.conversationId)

        vm.onDeleted(setOf(open + 1))
        assertEquals(open, vm.state.value.conversationId)
        vm.onDeleted(setOf(open))
        assertEquals(null, vm.state.value.conversationId)
        assertEquals(emptyList<Any>(), vm.state.value.messages)
    }

    @Test
    fun `the history screen opens a conversation in the chat, and deleting it there starts new`() =
        runTest(dispatcher) {
            val history = ChatHistory.inMemory()
            val switch = ChatSwitch()
            answering()
            val vm = ChatViewModel(runtime, app.lifecycle, history, switch).also { testScheduler.advanceUntilIdle() }
            vm.ask("Rent?", NumberingStyle.Indian)
            testScheduler.advanceUntilIdle()
            val rent = checkNotNull(vm.state.value.conversationId)
            vm.newChat()

            switch.open(rent)
            testScheduler.advanceUntilIdle()
            assertEquals(rent, vm.state.value.conversationId)
            assertEquals(2, vm.state.value.messages.size)

            switch.deletedAll()
            testScheduler.advanceUntilIdle()
            assertEquals(null, vm.state.value.conversationId)
            assertEquals(emptyList<Any>(), vm.state.value.messages)
        }

    @Test
    fun `leaving a running answer keeps it, stopped, in its conversation`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        runtime.script = {
            flow {
                emit(AssistantEvent.AnswerDelta("You've spent"))
                awaitCancellation()
            }
        }
        val vm = chat(history)
        vm.ask("How much?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val open = checkNotNull(vm.state.value.conversationId)

        vm.newChat()
        testScheduler.advanceUntilIdle()

        val kept = history.open(open)?.records.orEmpty().mapNotNull(ChatRecords::read)
        val answer = kept.last() as ChatMessage.FromValo
        assertEquals("You've spent", answer.text)
        assertTrue(answer.stopped)
    }

    @Test
    fun `a chat kept before conversations gets its words and title when the chat opens`() = runTest(dispatcher) {
        val history = ChatHistory.inMemory()
        val old = history.start("")
        history.save(old.id, ChatRecords.of(ChatMessage.FromUser(0, "Did rent go out?")).copy(text = null))
        history.save(old.id, ChatRecords.of(ChatMessage.FromValo(1, "Yes.", streaming = false)).copy(text = null))

        val vm = chat(history)

        assertEquals(2, vm.state.value.messages.size)
        assertEquals("Did rent go out?", history.conversations().single().conversation.title)
        assertEquals("Yes.", history.conversations().single().preview)
        assertEquals(listOf(old.id), history.search("rent").map { it.conversation.id })
    }

    @Test
    fun `a restarted model shows getting ready again, and the question starts over`() = runTest(dispatcher) {
        val run = AssistantPreviewData.spendRun
        val restarted = CompletableDeferred<Unit>()
        runtime.script = {
            flow {
                emit(AssistantEvent.ToolFinished(run))
                emit(AssistantEvent.AnswerDelta("You've spent "))
                emit(AssistantEvent.AnswerRetracted)
                emit(AssistantEvent.RestartingModel)
                restarted.await()
                emit(AssistantEvent.ToolFinished(run))
                emit(AssistantEvent.Answered(AssistantAnswer("You've spent ₹21,300.", listOf(run), TurnContext(TODAY))))
            }
        }
        val vm = viewModel()
        vm.onInputChange("How much did I spend?")
        vm.send(NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()

        assertEquals(ChatPhase.Restarting, vm.state.value.phase)
        val waiting = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals("", waiting.text)
        assertEquals(emptyList<Any>(), waiting.toolRuns)

        restarted.complete(Unit)
        testScheduler.advanceUntilIdle()
        val answer = vm.state.value.messages.last() as ChatMessage.FromValo
        assertEquals(ChatPhase.Idle, vm.state.value.phase)
        assertEquals(listOf(run), answer.toolRuns)
        assertEquals("You've spent ₹21,300.", answer.text)
    }

    private class FakeAnswerNotices : AnswerNotices {
        val calls = mutableListOf<String>()

        override fun working() {
            calls += "working"
        }

        override fun idle() {
            calls += "idle"
        }

        override fun ready(conversationId: Long?, question: String, failed: Boolean) {
            calls += "ready $conversationId $question $failed"
        }

        override fun clear(conversationId: Long) {
            calls += "clear $conversationId"
        }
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

        var prepared = 0

        override suspend fun prepare() {
            prepared++
        }
    }

    private companion object {
        val TODAY = LocalDate(2026, 12, 19)
    }
}
