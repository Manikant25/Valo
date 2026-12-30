package com.manikant.valo.feature.activity.impl.quickadd

import com.manikant.valo.core.data.quickadd.QuickAddDraft
import com.manikant.valo.core.data.quickadd.QuickAddReader
import com.manikant.valo.core.data.quickadd.QuickAddSaver
import com.manikant.valo.core.data.quickadd.VoiceEvent
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.quickadd.VoiceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickAddViewModelTest {

    /** Reads any sentence with a digit as [previewDraft] with that text; anything else has no amount. */
    private class FakeReader : QuickAddReader {
        val read = mutableListOf<String>()

        override suspend fun read(text: String): QuickAddDraft? {
            read += text
            return if (text.any(Char::isDigit)) previewDraft().copy(purpose = text) else null
        }
    }

    private class FakeVoice(var available: Boolean = true) : VoiceInput {
        val languages = mutableListOf<String>()
        var onEvent: ((VoiceEvent) -> Unit)? = null
        var stops = 0
        var cancels = 0

        override fun isAvailable() = available

        override fun start(languageTag: String, onEvent: (VoiceEvent) -> Unit): VoiceSession {
            languages += languageTag
            this.onEvent = onEvent
            return object : VoiceSession {
                override fun stop() {
                    stops++
                }

                override fun cancel() {
                    cancels++
                }
            }
        }

        fun send(event: VoiceEvent) = checkNotNull(onEvent) { "not listening" }(event)
    }

    private val saved = mutableListOf<QuickAddDraft>()
    private val saver = QuickAddSaver { saved += it }
    private val reader = FakeReader()
    private val voice = FakeVoice()
    private lateinit var viewModel: QuickAddViewModel

    private val state get() = viewModel.state.value

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = QuickAddViewModel(reader, voice, languageTag = { "en-GB" }, saver = saver)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a day the user picks is saved with the draft, and stays while the sentence changes`() {
        viewModel.onTextChange("paid 40 to Sam")
        val picked = LocalDate(2026, 12, 20)
        viewModel.onDate(picked)
        viewModel.onTextChange("paid 40 to Sam for lunch")
        assertEquals(picked, state.date)

        viewModel.onSave()

        assertEquals(picked, saved.single().transaction.date)
        assertEquals(
            "the rest is as read",
            (state.preview as QuickAddPreview.Ready).draft.transaction.amount,
            saved.single().transaction.amount,
        )
    }

    @Test
    fun `save puts the checked draft in the ledger once, then the screen closes`() {
        viewModel.onSave()
        assertTrue("nothing to save without a draft", saved.isEmpty())

        viewModel.onTextChange("paid 40 to Sam for lunch")
        val draft = (state.preview as QuickAddPreview.Ready).draft
        viewModel.onSave()
        viewModel.onSave()

        assertEquals(listOf(draft), saved)
        assertTrue(state.saved)
        assertFalse(state.saving)
    }

    @Test
    fun `starts idle with nothing to check`() {
        assertEquals(QuickAddUiState(), state)
    }

    @Test
    fun `voice goes idle, listening, partial, final, then reads the words`() {
        viewModel.onMicTap(micAllowed = true)
        assertEquals(VoiceStatus.LISTENING, state.voice)
        assertEquals(listOf("en-GB"), voice.languages)

        voice.send(VoiceEvent.Listening)
        assertEquals(VoiceStatus.LISTENING, state.voice)

        voice.send(VoiceEvent.Partial("paid 40"))
        assertEquals(VoiceStatus.HEARING, state.voice)
        assertEquals("paid 40", state.text)

        voice.send(VoiceEvent.Partial("paid 40 to Sam"))
        assertEquals("paid 40 to Sam", state.text)

        voice.send(VoiceEvent.Final("paid 40 to Sam for lunch"))
        assertEquals(VoiceStatus.IDLE, state.voice)
        assertEquals("paid 40 to Sam for lunch", state.text)
        val preview = state.preview as QuickAddPreview.Ready
        assertEquals("paid 40 to Sam for lunch", preview.draft.purpose)
        assertNull(state.problem)
    }

    @Test
    fun `the transcript stays editable and typing reads it again`() {
        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Final("paid 14 for lunch"))

        viewModel.onTextChange("paid 40 for lunch")

        assertEquals("paid 40 for lunch", state.text)
        assertEquals("paid 40 for lunch", (state.preview as QuickAddPreview.Ready).draft.purpose)
        assertEquals("paid 40 for lunch", reader.read.last())
    }

    @Test
    fun `typing while listening stops the microphone and keeps the typed text`() {
        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Partial("paid"))

        viewModel.onTextChange("paid 40")

        assertEquals(1, voice.cancels)
        assertEquals(VoiceStatus.IDLE, state.voice)
        voice.send(VoiceEvent.Final("something else"))
        assertEquals("paid 40", state.text)
    }

    @Test
    fun `a second tap stops listening and waits for the final words`() {
        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Partial("paid 40"))

        viewModel.onMicTap(micAllowed = true)

        assertEquals(1, voice.stops)
        assertEquals(VoiceStatus.HEARING, state.voice)
        voice.send(VoiceEvent.Final("paid 40"))
        assertEquals(VoiceStatus.IDLE, state.voice)
    }

    @Test
    fun `a sentence without an amount asks for one`() {
        viewModel.onTextChange("lunch with Sam")
        assertEquals(QuickAddPreview.NoAmount, state.preview)

        viewModel.onTextChange("  ")
        assertEquals(QuickAddPreview.Empty, state.preview)
    }

    @Test
    fun `without an on-device recognizer it explains and never listens`() {
        voice.available = false

        viewModel.onMicTap(micAllowed = true)

        assertEquals(VoiceFailure.NO_RECOGNIZER, state.problem)
        assertEquals(VoiceStatus.IDLE, state.voice)
        assertTrue(voice.languages.isEmpty())
        assertFalse(state.askForMic)
    }

    @Test
    fun `asks for the microphone with a rationale first`() {
        viewModel.onMicTap(micAllowed = false)

        assertTrue(state.askForMic)
        assertTrue(voice.languages.isEmpty())

        viewModel.onMicRationaleClosed()
        viewModel.onMicPermission(granted = true)

        assertFalse(state.askForMic)
        assertEquals(VoiceStatus.LISTENING, state.voice)
        assertEquals(1, voice.languages.size)
    }

    @Test
    fun `a refused microphone keeps typing available`() {
        viewModel.onMicTap(micAllowed = false)
        viewModel.onMicRationaleClosed()

        viewModel.onMicPermission(granted = false)

        assertEquals(VoiceFailure.PERMISSION_DENIED, state.problem)
        assertEquals(VoiceStatus.IDLE, state.voice)
        assertTrue(voice.languages.isEmpty())
        viewModel.onTextChange("paid 40")
        assertTrue(state.preview is QuickAddPreview.Ready)
        assertNull(state.problem)
    }

    @Test
    fun `nothing heard says so and offers another try`() {
        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Listening)

        voice.send(VoiceEvent.Failed(VoiceFailure.NO_MATCH))

        assertEquals(VoiceFailure.NO_MATCH, state.problem)
        assertEquals(VoiceStatus.IDLE, state.voice)

        viewModel.onMicTap(micAllowed = true)
        assertNull(state.problem)
        assertEquals(VoiceStatus.LISTENING, state.voice)
        assertEquals(2, voice.languages.size)
    }

    @Test
    fun `words heard before no match stay without a problem`() {
        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Partial("paid 40 for"))

        voice.send(VoiceEvent.Failed(VoiceFailure.NO_MATCH))

        assertNull(state.problem)
        assertEquals("paid 40 for", state.text)
        assertTrue(state.preview is QuickAddPreview.Ready)
    }

    @Test
    fun `a busy recognizer says so`() {
        viewModel.onMicTap(micAllowed = true)

        voice.send(VoiceEvent.Failed(VoiceFailure.BUSY))

        assertEquals(VoiceFailure.BUSY, state.problem)
        assertEquals(VoiceStatus.IDLE, state.voice)
    }

    @Test
    fun `a recognizer that loses the permission or the language says so`() {
        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Failed(VoiceFailure.PERMISSION_DENIED))
        assertEquals(VoiceFailure.PERMISSION_DENIED, state.problem)

        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Failed(VoiceFailure.LANGUAGE_UNAVAILABLE))
        assertEquals(VoiceFailure.LANGUAGE_UNAVAILABLE, state.problem)
    }

    @Test
    fun `leaving the screen lets go of the microphone and ignores late words`() {
        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Partial("paid 40"))

        viewModel.onLeave()

        assertEquals(1, voice.cancels)
        assertEquals(VoiceStatus.IDLE, state.voice)
        voice.send(VoiceEvent.Final("paid 400"))
        assertEquals("paid 40", state.text)
    }

    @Test
    fun `a synchronous failure on start leaves the screen idle`() {
        val failing = object : VoiceInput {
            override fun isAvailable() = true

            override fun start(languageTag: String, onEvent: (VoiceEvent) -> Unit): VoiceSession {
                onEvent(VoiceEvent.Failed(VoiceFailure.NO_RECOGNIZER))
                return VoiceSession.NONE
            }
        }
        val viewModel = QuickAddViewModel(reader, failing, languageTag = { "en" }, saver = saver)

        viewModel.onMicTap(micAllowed = true)

        assertEquals(VoiceStatus.IDLE, viewModel.state.value.voice)
        assertEquals(VoiceFailure.NO_RECOGNIZER, viewModel.state.value.problem)
    }

    @Test
    fun `marks listening, said words read and voice problems for haptics`() = runTest(UnconfinedTestDispatcher()) {
        val feedback = mutableListOf<QuickAddFeedback>()
        backgroundScope.launch { viewModel.feedback.toList(feedback) }

        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Partial("paid 40"))
        voice.send(VoiceEvent.Final("paid 40 to Sam"))
        assertEquals(listOf(QuickAddFeedback.LISTENING, QuickAddFeedback.HEARD), feedback)

        viewModel.onTextChange("paid 50 to Sam")
        assertEquals("typing is not marked", 2, feedback.size)

        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Failed(VoiceFailure.BUSY))
        viewModel.onMicTap(micAllowed = false)
        viewModel.onMicPermission(granted = false)
        voice.available = false
        viewModel.onMicTap(micAllowed = true)
        assertEquals(
            listOf(
                QuickAddFeedback.LISTENING,
                QuickAddFeedback.HEARD,
                QuickAddFeedback.LISTENING,
                QuickAddFeedback.PROBLEM,
                QuickAddFeedback.PROBLEM,
                QuickAddFeedback.PROBLEM,
            ),
            feedback,
        )
    }

    @Test
    fun `said words without an amount are not marked as read`() = runTest(UnconfinedTestDispatcher()) {
        val feedback = mutableListOf<QuickAddFeedback>()
        backgroundScope.launch { viewModel.feedback.toList(feedback) }

        viewModel.onMicTap(micAllowed = true)
        voice.send(VoiceEvent.Final("lunch with Sam"))

        assertEquals(listOf(QuickAddFeedback.LISTENING), feedback)
        assertEquals(QuickAddPreview.NoAmount, state.preview)
    }
}
