package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.data.speech.ReadAloudSetting
import com.manikant.valo.core.data.speech.SpeechEvent
import com.manikant.valo.core.data.speech.SpeechFailure
import com.manikant.valo.core.data.speech.SpeechOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatReadAloudViewModelTest {

    private class FakeSpeech : SpeechOutput {
        val spoken = mutableListOf<Pair<String, String>>()
        private val listeners = mutableListOf<(SpeechEvent) -> Unit>()
        var stops = 0
        var releases = 0

        override fun speak(text: String, languageTag: String, onEvent: (SpeechEvent) -> Unit) {
            spoken += text to languageTag
            listeners += onEvent
        }

        override fun stop() {
            stops++
        }

        override fun release() {
            releases++
        }

        fun send(event: SpeechEvent) = listeners.last()(event)

        fun sendTo(index: Int, event: SpeechEvent) = listeners[index](event)
    }

    private class FakeSetting(initial: Boolean = false) : ReadAloudSetting {
        override val enabled = MutableStateFlow(initial)

        override suspend fun setEnabled(enabled: Boolean) {
            this.enabled.value = enabled
        }
    }

    private val speech = FakeSpeech()
    private val setting = FakeSetting()
    private lateinit var viewModel: ChatReadAloudViewModel

    private val state get() = viewModel.state.value

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = ChatReadAloudViewModel(speech, setting, languageTag = { "en-IN" })
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the speaker reads an answer as words in the phone's English`() {
        viewModel.onToggle(7, "You've spent **₹21,300** this month.")

        assertEquals(listOf("You've spent 21,300 rupees this month." to "en-IN"), speech.spoken)
        assertEquals(7L, state.speakingId)
    }

    @Test
    fun `the same speaker again stops it, and it goes quiet when done`() {
        viewModel.onToggle(7, "One.")
        viewModel.onToggle(7, "One.")
        assertNull(state.speakingId)
        assertTrue(speech.stops > 0)

        viewModel.onToggle(8, "Two.")
        speech.send(SpeechEvent.Started)
        assertEquals(8L, state.speakingId)
        speech.send(SpeechEvent.Done)
        assertNull(state.speakingId)
    }

    @Test
    fun `another answer's speaker switches to it and the old one's events are ignored`() {
        viewModel.onToggle(7, "One.")
        viewModel.onToggle(8, "Two.")

        speech.sendTo(0, SpeechEvent.Done)

        assertEquals(8L, state.speakingId)
    }

    @Test
    fun `no offline voice says so and stops showing as reading`() {
        viewModel.onToggle(7, "One.")

        speech.send(SpeechEvent.Failed(SpeechFailure.NO_OFFLINE_VOICE))

        assertNull(state.speakingId)
        assertEquals(SpeechFailure.NO_OFFLINE_VOICE, state.problem)
        viewModel.onDismissProblem()
        assertNull(state.problem)
    }

    @Test
    fun `an answer with nothing to say isn't sent to the voice`() {
        viewModel.onToggle(7, "**  **")

        assertTrue(speech.spoken.isEmpty())
        assertNull(state.speakingId)
    }

    @Test
    fun `with the switch on, the answer to a spoken question is read when it finishes`() {
        viewModel.onAutoReadChange(true)
        viewModel.onQuestionSent(spoken = true, lastId = 3)

        viewModel.onAnswerFinished(3, "An older answer.")
        assertTrue(speech.spoken.isEmpty())
        viewModel.onAnswerFinished(5, "The answer.")

        assertEquals(listOf("The answer." to "en-IN"), speech.spoken)
        assertEquals(5L, state.speakingId)
    }

    @Test
    fun `it reads only once, not again when the chat is reopened`() {
        viewModel.onAutoReadChange(true)
        viewModel.onQuestionSent(spoken = true, lastId = 3)
        viewModel.onAnswerFinished(5, "The answer.")
        speech.send(SpeechEvent.Done)

        viewModel.onAnswerFinished(5, "The answer.")

        assertEquals(1, speech.spoken.size)
    }

    @Test
    fun `typed questions and a switched-off setting aren't read by themselves`() {
        viewModel.onAutoReadChange(true)
        viewModel.onQuestionSent(spoken = false, lastId = 3)
        viewModel.onAnswerFinished(5, "Typed.")

        viewModel.onAutoReadChange(false)
        viewModel.onQuestionSent(spoken = true, lastId = 5)
        viewModel.onAnswerFinished(7, "Spoken, switch off.")

        assertTrue(speech.spoken.isEmpty())
    }

    @Test
    fun `stopping before the answer finishes means it isn't read`() {
        viewModel.onAutoReadChange(true)
        viewModel.onQuestionSent(spoken = true, lastId = 3)

        viewModel.stop()
        viewModel.onAnswerFinished(5, "The answer.")

        assertTrue(speech.spoken.isEmpty())
    }

    @Test
    fun `a new question stops the answer being read`() {
        viewModel.onToggle(7, "One.")

        viewModel.onQuestionSent(spoken = false, lastId = 7)

        assertNull(state.speakingId)
        assertTrue(speech.stops > 0)
    }

    @Test
    fun `the switch is stored and follows the stored value`() {
        assertFalse(state.autoRead)

        viewModel.onAutoReadChange(true)
        assertTrue(setting.enabled.value)

        setting.enabled.value = false
        assertFalse(state.autoRead)
    }
}
