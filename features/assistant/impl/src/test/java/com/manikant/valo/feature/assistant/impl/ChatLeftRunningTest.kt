package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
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

/** A question left running when Valo goes to the background or its chat screen goes away (#292). */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatLeftRunningTest {

    private val dispatcher = StandardTestDispatcher()
    private val runtime = FakeChatRuntime()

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

    private fun answering(text: String = "You've spent ₹21,300.") {
        runtime.script = {
            flow { emit(AssistantEvent.Answered(AssistantAnswer(text, emptyList(), TurnContext(TODAY)))) }
        }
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
    fun `the chat screen going away mid-answer doesn't stop it, and a new one picks it up`() = runTest(dispatcher) {
        val done = CompletableDeferred<Unit>()
        runtime.script = {
            flow {
                emit(AssistantEvent.AnswerDelta("Rent, "))
                done.await()
                emit(AssistantEvent.Answered(AssistantAnswer("Rent, mostly.", emptyList(), TurnContext(TODAY))))
            }
        }
        val notices = FakeAnswerNotices()
        val history = ChatHistory.inMemory()
        // One for the app, as Koin gives it; it outlives the chat screens.
        val questions = ChatQuestions(
            runtime = runtime,
            history = history,
            appLifecycle = app.lifecycle,
            answers = notices,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
        )
        val first = ChatViewModel(runtime, app.lifecycle, history, answers = notices, questions = questions)
            .also { testScheduler.advanceUntilIdle() }
        first.ask("Where did it go?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val id = checkNotNull(first.state.value.conversationId)

        // Valo swiped from recents: the app goes to the background and the chat screen is cleared.
        app.registry.currentState = Lifecycle.State.CREATED
        first.viewModelScope.cancel()
        testScheduler.advanceUntilIdle()
        assertTrue(questions.running)

        // Opened again while it still runs: the new chat shows the answer as it is so far.
        app.registry.currentState = Lifecycle.State.RESUMED
        val again = ChatViewModel(runtime, app.lifecycle, history, answers = notices, questions = questions)
        testScheduler.advanceUntilIdle()
        assertEquals(id, again.state.value.conversationId)
        val partial = again.state.value.messages.last() as ChatMessage.FromValo
        assertEquals("Rent, ", partial.text)
        assertTrue(partial.streaming)
        assertTrue(again.state.value.phase.busy)

        done.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals("Rent, mostly.", (again.state.value.messages.last() as ChatMessage.FromValo).text)
        assertEquals(ChatPhase.Idle, again.state.value.phase)
        // Saved once, and nothing stopped it along the way.
        val saved = history.open(id)?.records.orEmpty().mapNotNull(ChatRecords::read)
        assertEquals("Rent, mostly.", (saved.last() as ChatMessage.FromValo).text)
        assertEquals(false, (saved.last() as ChatMessage.FromValo).stopped)
    }

    @Test
    fun `an answer that finishes after its chat screen went away is saved and announced`() = runTest(dispatcher) {
        val done = CompletableDeferred<Unit>()
        runtime.script = {
            flow {
                done.await()
                emit(AssistantEvent.Answered(AssistantAnswer("Rent, mostly.", emptyList(), TurnContext(TODAY))))
            }
        }
        val notices = FakeAnswerNotices()
        val history = ChatHistory.inMemory()
        val questions = ChatQuestions(
            runtime = runtime,
            history = history,
            appLifecycle = app.lifecycle,
            answers = notices,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
        )
        val vm = ChatViewModel(runtime, app.lifecycle, history, answers = notices, questions = questions)
            .also { testScheduler.advanceUntilIdle() }
        vm.ask("Where did it go?", NumberingStyle.Indian)
        testScheduler.advanceUntilIdle()
        val id = checkNotNull(vm.state.value.conversationId)

        app.registry.currentState = Lifecycle.State.CREATED
        vm.viewModelScope.cancel()
        done.complete(Unit)
        testScheduler.advanceUntilIdle()

        assertEquals("ready $id Where did it go? false", notices.calls.last())
        assertEquals(1, runtime.backgrounded)
        val saved = history.open(id)?.records.orEmpty().mapNotNull(ChatRecords::read)
        assertEquals("Rent, mostly.", (saved.last() as ChatMessage.FromValo).text)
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

    /** #243 QA-24: every time the chat comes on screen it looks for a model that arrived meanwhile. */
    @Test
    fun `the chat on screen looks for the model again`() = runTest(dispatcher) {
        runtime.status.value = AssistantStatus.Resting(RestReason.NO_MODEL)
        val vm = viewModel().also { testScheduler.advanceUntilIdle() }

        vm.onScreenShown()
        testScheduler.advanceUntilIdle()

        assertEquals(1, runtime.refreshed)
    }

    private companion object {
        val TODAY = LocalDate(2026, 12, 19)
    }
}
