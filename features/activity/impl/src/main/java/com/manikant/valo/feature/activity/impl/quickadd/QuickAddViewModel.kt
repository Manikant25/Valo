package com.manikant.valo.feature.activity.impl.quickadd

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.quickadd.QuickAddDraft
import com.manikant.valo.core.data.quickadd.QuickAddReader
import com.manikant.valo.core.data.quickadd.QuickAddSaver
import com.manikant.valo.core.data.quickadd.VoiceEvent
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.quickadd.VoiceSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** Where the microphone is. */
internal enum class VoiceStatus {
    IDLE,

    /** Started: waiting for the recognizer, or for the first words. */
    LISTENING,

    /** Words are coming in; the text field shows them as they are heard. */
    HEARING,
}

/** What the sentence reads as. */
internal sealed interface QuickAddPreview {
    /** Nothing typed or said yet. */
    data object Empty : QuickAddPreview

    /** A sentence without an amount: the screen asks for one. */
    data object NoAmount : QuickAddPreview

    /** The draft the user checks before anything is saved. */
    data class Ready(val draft: QuickAddDraft) : QuickAddPreview
}

/** Moments the screen marks with a haptic. */
internal enum class QuickAddFeedback {
    /** The microphone opened. */
    LISTENING,

    /** Said words were read into a draft. */
    HEARD,

    /** Voice didn't work (the screen says why). */
    PROBLEM,
}

internal data class QuickAddUiState(
    /** The sentence: typed, or the transcript so far, and always editable. */
    val text: String = "",
    val voice: VoiceStatus = VoiceStatus.IDLE,
    /** Why voice didn't work; typing always does. */
    val problem: VoiceFailure? = null,
    /** Show why Valo wants the microphone, before the system asks. */
    val askForMic: Boolean = false,
    val preview: QuickAddPreview = QuickAddPreview.Empty,
    /** The checked draft is being saved: Save waits. */
    val saving: Boolean = false,
    /** Saved to the ledger: the screen closes. */
    val saved: Boolean = false,
    /** The day the user picked; `null` keeps the one the sentence named, else today. */
    val date: LocalDate? = null,
)

/**
 * Quick add's text and voice input. Voice goes idle → listening → hearing (partial words, shown
 * live) → idle with the final words, which are read like typed text into a [QuickAddPreview]. The
 * microphone permission is asked for on the first tap, after a rationale; refused, or without an
 * on-device recognizer, the screen explains and typing carries on.
 *
 * Nothing is written to the ledger until the user checks the preview and taps Save ([onSave]).
 */
@Suppress("TooManyFunctions") // One per thing the screen can do: type, voice, permission, save.
internal class QuickAddViewModel(
    private val reader: QuickAddReader,
    private val voice: VoiceInput,
    private val languageTag: () -> String,
    private val saver: QuickAddSaver,
) : ViewModel() {

    private val _state = MutableStateFlow(QuickAddUiState())
    val state: StateFlow<QuickAddUiState> = _state.asStateFlow()

    private val _feedback = Channel<QuickAddFeedback>(Channel.BUFFERED)

    /** One event per moment, for haptics; nothing is dropped while the screen is away. */
    val feedback: Flow<QuickAddFeedback> = _feedback.receiveAsFlow()

    private var session: VoiceSession? = null

    /** Bumped for every session, so a cancelled one's late events are ignored. */
    private var sessionId = 0
    private var reading: Job? = null

    /** The user typed: that wins over listening. */
    fun onTextChange(text: String) {
        cancelListening()
        _state.update { it.copy(text = text, problem = null) }
        read(text)
    }

    /**
     * The mic button, and "Try again" on a problem: stops listening when on, else starts (or asks for
     * the microphone first).
     */
    fun onMicTap(micAllowed: Boolean) {
        when {
            _state.value.voice != VoiceStatus.IDLE -> session?.stop()

            !voice.isAvailable() -> {
                _state.update { it.copy(problem = VoiceFailure.NO_RECOGNIZER) }
                _feedback.trySend(QuickAddFeedback.PROBLEM)
            }

            micAllowed -> listen()

            else -> _state.update { it.copy(askForMic = true, problem = null) }
        }
    }

    /** The rationale closed, whether the user went on to the system prompt or not. */
    fun onMicRationaleClosed() = _state.update { it.copy(askForMic = false) }

    /** The system prompt's answer. */
    fun onMicPermission(granted: Boolean) {
        _state.update { it.copy(askForMic = false) }
        if (granted) {
            listen()
        } else {
            _state.update { it.copy(problem = VoiceFailure.PERMISSION_DENIED) }
            _feedback.trySend(QuickAddFeedback.PROBLEM)
        }
    }

    /** The user picked the day it happened; it stays while they edit the sentence. */
    fun onDate(date: LocalDate) = _state.update { it.copy(date = date) }

    /** Saves the checked draft to the ledger, once, on the day picked; the screen closes when it is in. */
    fun onSave() {
        val read = (_state.value.preview as? QuickAddPreview.Ready)?.draft ?: return
        val picked = _state.value.date
        val draft = if (picked == null) read else read.copy(transaction = read.transaction.copy(date = picked))
        if (_state.value.saving || _state.value.saved) return
        cancelListening()
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            saver.save(draft)
            _state.update { it.copy(saving = false, saved = true) }
        }
    }

    /** The screen went away: let go of the microphone. */
    fun onLeave() = cancelListening()

    override fun onCleared() = cancelListening()

    private fun listen() {
        cancelListening()
        val id = ++sessionId
        _state.update { it.copy(voice = VoiceStatus.LISTENING, problem = null) }
        _feedback.trySend(QuickAddFeedback.LISTENING)
        session = voice.start(languageTag()) { event -> if (id == sessionId) onVoiceEvent(event) }
    }

    private fun cancelListening() {
        session?.cancel()
        forgetSession()
        if (_state.value.voice != VoiceStatus.IDLE) _state.update { it.copy(voice = VoiceStatus.IDLE) }
    }

    private fun onVoiceEvent(event: VoiceEvent) {
        when (event) {
            VoiceEvent.Listening -> _state.update {
                if (it.voice == VoiceStatus.HEARING) it else it.copy(voice = VoiceStatus.LISTENING)
            }

            is VoiceEvent.Partial -> {
                _state.update { it.copy(voice = VoiceStatus.HEARING, text = event.text) }
                read(event.text)
            }

            is VoiceEvent.Final -> {
                forgetSession()
                _state.update { it.copy(voice = VoiceStatus.IDLE, text = event.text) }
                read(event.text, said = true)
            }

            is VoiceEvent.Failed -> {
                forgetSession()
                _state.update {
                    // Words heard before "no match" stay, for the user to fix: no need to say more.
                    val heardSome = it.voice == VoiceStatus.HEARING && it.text.isNotBlank()
                    val problem = event.failure.takeUnless { failure -> heardSome && failure == VoiceFailure.NO_MATCH }
                    it.copy(voice = VoiceStatus.IDLE, problem = problem)
                }
                if (_state.value.problem != null) _feedback.trySend(QuickAddFeedback.PROBLEM)
            }
        }
    }

    /** The session ended or was cancelled: any event it still sends is ignored. */
    private fun forgetSession() {
        sessionId++
        session = null
    }

    /** Reads [text] into the preview; [said] words that make a draft are marked with [QuickAddFeedback.HEARD]. */
    private fun read(text: String, said: Boolean = false) {
        reading?.cancel()
        reading = viewModelScope.launch {
            val preview = if (text.isBlank()) {
                QuickAddPreview.Empty
            } else {
                reader.read(text)?.let(QuickAddPreview::Ready) ?: QuickAddPreview.NoAmount
            }
            _state.update { it.copy(preview = preview) }
            if (said && preview is QuickAddPreview.Ready) _feedback.trySend(QuickAddFeedback.HEARD)
        }
    }
}

/** What the quick-add screen can ask for. */
internal class QuickAddActions(
    val onBack: () -> Unit = {},
    val onDate: (LocalDate) -> Unit = {},
    val onTextChange: (String) -> Unit = {},
    val onMicTap: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onMicContinue: () -> Unit = {},
    val onMicNotNow: () -> Unit = {},
    val onSave: () -> Unit = {},
    /** Opens receipt scanning (#304). */
    val onScanReceipt: () -> Unit = {},
)
