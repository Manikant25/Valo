package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.data.quickadd.VoiceEvent
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.quickadd.VoiceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatVoiceViewModelTest {

    private class FakeVoice(var available: Boolean = true) : VoiceInput {
        val languages = mutableListOf<String>()
        private val listeners = mutableListOf<(VoiceEvent) -> Unit>()
        var stops = 0
        var cancels = 0

        override fun isAvailable() = available

        override fun start(languageTag: String, onEvent: (VoiceEvent) -> Unit): VoiceSession {
            languages += languageTag
            listeners += onEvent
            return object : VoiceSession {
                override fun stop() {
                    stops++
                }

                override fun cancel() {
                    cancels++
                }
            }
        }

        /** Sends [event] to the latest session. */
        fun send(event: VoiceEvent) = listeners.last()(event)

        /** Sends [event] to the session started [index]th (0 = first). */
        fun sendTo(index: Int, event: VoiceEvent) = listeners[index](event)
    }

    private val voice = FakeVoice()
    private lateinit var viewModel: ChatVoiceViewModel

    private val state get() = viewModel.state.value

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = ChatVoiceViewModel(voice, languageTag = { "en-GB" })
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Collects the field's text as it is pushed, for the rest of the test. */
    private fun TestScope.questions(): List<String> {
        val seen = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.question.collect { seen += it } }
        return seen
    }

    private fun TestScope.feedback(): List<ChatVoiceFeedback> {
        val seen = mutableListOf<ChatVoiceFeedback>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.feedback.toList(seen) }
        return seen
    }

    @Test
    fun `a tap with the mic allowed listens in the phone's English`() = runTest {
        val feedback = feedback()

        viewModel.onMicTap(micAllowed = true, input = "")

        assertEquals(listOf("en-GB"), voice.languages)
        assertEquals(ChatVoiceStatus.LISTENING, state.status)
        assertEquals(listOf(ChatVoiceFeedback.LISTENING), feedback)
    }

    @Test
    fun `words fill the question field as they arrive and stay when it ends`() = runTest {
        val questions = questions()
        val feedback = feedback()
        viewModel.onMicTap(micAllowed = true, input = "")

        voice.send(VoiceEvent.Listening)
        voice.send(VoiceEvent.Partial("how much did I"))
        assertEquals(ChatVoiceStatus.HEARING, state.status)
        voice.send(VoiceEvent.Final("how much did I spend on food"))

        assertEquals(listOf("how much did I", "how much did I spend on food"), questions)
        assertEquals(ChatVoiceStatus.IDLE, state.status)
        assertEquals(listOf(ChatVoiceFeedback.LISTENING, ChatVoiceFeedback.HEARD), feedback)
    }

    @Test
    fun `what is said goes after what was typed`() = runTest {
        val questions = questions()
        viewModel.onMicTap(micAllowed = true, input = "Compare ")

        voice.send(VoiceEvent.Final("this month and last month"))

        assertEquals(listOf("Compare this month and last month"), questions)
    }

    @Test
    fun `a second tap stops listening and keeps what was heard`() = runTest {
        viewModel.onMicTap(micAllowed = true, input = "")
        voice.send(VoiceEvent.Partial("my balance"))

        viewModel.onMicTap(micAllowed = true, input = "my balance")

        assertEquals(1, voice.stops)
        assertEquals(0, voice.cancels)
    }

    @Test
    fun `typing cancels listening and later words are ignored`() = runTest {
        val questions = questions()
        viewModel.onMicTap(micAllowed = true, input = "")

        viewModel.onTyped()
        voice.send(VoiceEvent.Final("too late"))

        assertEquals(1, voice.cancels)
        assertEquals(ChatVoiceStatus.IDLE, state.status)
        assertTrue(questions.isEmpty())
    }

    @Test
    fun `sending cancels listening so a late result can't refill the field`() = runTest {
        val questions = questions()
        viewModel.onMicTap(micAllowed = true, input = "")
        voice.send(VoiceEvent.Partial("what did I"))

        viewModel.cancel()
        voice.send(VoiceEvent.Final("what did I spend"))

        assertEquals(listOf("what did I"), questions)
        assertFalse(state.listening)
    }

    @Test
    fun `an old session's events are ignored after a new one starts`() = runTest {
        val questions = questions()
        viewModel.onMicTap(micAllowed = true, input = "")
        viewModel.cancel()
        viewModel.onMicTap(micAllowed = true, input = "")

        voice.sendTo(0, VoiceEvent.Final("old"))
        voice.sendTo(1, VoiceEvent.Final("new"))

        assertEquals(listOf("new"), questions)
    }

    @Test
    fun `without the permission the rationale shows first, then the system prompt decides`() = runTest {
        val questions = questions()
        viewModel.onMicTap(micAllowed = false, input = "Spent on")
        assertTrue(state.askForMic)
        assertTrue(voice.languages.isEmpty())

        viewModel.onMicRationaleClosed()
        viewModel.onMicPermission(granted = true)
        voice.send(VoiceEvent.Final("travel"))

        assertFalse(state.askForMic)
        assertEquals(listOf("Spent on travel"), questions)
    }

    @Test
    fun `a refused permission says so and doesn't listen`() = runTest {
        val feedback = feedback()
        viewModel.onMicTap(micAllowed = false, input = "")

        viewModel.onMicPermission(granted = false)

        assertEquals(VoiceFailure.PERMISSION_DENIED, state.problem)
        assertTrue(voice.languages.isEmpty())
        assertEquals(listOf(ChatVoiceFeedback.PROBLEM), feedback)
    }

    @Test
    fun `a phone without on-device speech is told so and never listens`() = runTest {
        voice.available = false

        viewModel.onMicTap(micAllowed = true, input = "")

        assertEquals(VoiceFailure.NO_RECOGNIZER, state.problem)
        assertTrue(voice.languages.isEmpty())
    }

    @Test
    fun `nothing heard shows a problem`() = runTest {
        viewModel.onMicTap(micAllowed = true, input = "")

        voice.send(VoiceEvent.Failed(VoiceFailure.NO_MATCH))

        assertEquals(VoiceFailure.NO_MATCH, state.problem)
        assertEquals(ChatVoiceStatus.IDLE, state.status)
    }

    @Test
    fun `no match after some words keeps them without a problem`() = runTest {
        viewModel.onMicTap(micAllowed = true, input = "")
        voice.send(VoiceEvent.Partial("rent this"))

        voice.send(VoiceEvent.Failed(VoiceFailure.NO_MATCH))

        assertNull(state.problem)
    }

    @Test
    fun `other failures show even after some words`() = runTest {
        viewModel.onMicTap(micAllowed = true, input = "")
        voice.send(VoiceEvent.Partial("rent this"))

        voice.send(VoiceEvent.Failed(VoiceFailure.BUSY))

        assertEquals(VoiceFailure.BUSY, state.problem)
    }

    @Test
    fun `typing, dismissing or a new tap clear the problem`() = runTest {
        voice.available = false
        viewModel.onMicTap(micAllowed = true, input = "")
        viewModel.onTyped()
        assertNull(state.problem)

        viewModel.onMicTap(micAllowed = true, input = "")
        viewModel.onDismissProblem()
        assertNull(state.problem)

        viewModel.onMicTap(micAllowed = true, input = "")
        voice.available = true
        viewModel.onMicTap(micAllowed = true, input = "")
        assertNull(state.problem)
        assertEquals(ChatVoiceStatus.LISTENING, state.status)
    }

    @Test
    fun `spoken words join typed text with one space`() {
        assertEquals("hello", joinSpoken("", " hello "))
        assertEquals("hi there", joinSpoken("hi  ", "there"))
        assertEquals("hi", joinSpoken("hi", ""))
        assertEquals("", joinSpoken("", ""))
    }
}
