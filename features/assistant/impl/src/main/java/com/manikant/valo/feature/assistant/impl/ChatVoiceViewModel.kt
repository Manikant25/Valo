package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.ViewModel
import com.manikant.valo.core.data.quickadd.VoiceEvent
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.quickadd.VoiceSession
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

/** Where the chat's microphone is. */
internal enum class ChatVoiceStatus {
    /** Off: the mic button is quiet. */
    IDLE,

    /** Open, nothing made out yet. */
    LISTENING,

    /** Words are arriving in the question field. */
    HEARING,
}

internal data class ChatVoiceUiState(
    val status: ChatVoiceStatus = ChatVoiceStatus.IDLE,
    /** Why voice didn't work; typing always does. */
    val problem: VoiceFailure? = null,
    /** Show why Valo wants the microphone, before the system asks. */
    val askForMic: Boolean = false,
) {
    val listening: Boolean get() = status != ChatVoiceStatus.IDLE
}

/** What the chat's voice parts do: the mic, its rationale and its problem banner. */
internal class ChatVoiceActions(
    val onMicTap: () -> Unit = {},
    val onMicContinue: () -> Unit = {},
    val onMicNotNow: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onDismissProblem: () -> Unit = {},
)

/** Moments the screen marks with a haptic. */
internal enum class ChatVoiceFeedback {
    /** The microphone opened. */
    LISTENING,

    /** What was said is in the question field. */
    HEARD,

    /** Voice didn't work (the screen says why). */
    PROBLEM,
}

/**
 * Voice questions in the chat (#304, phase 1). Speech becomes text on the phone only ([VoiceInput]
 * has no network recognizer), and it goes into the question field, never straight to Valo: the
 * user reads it, fixes a misheard figure, and sends it themselves.
 *
 * What is heard is added after whatever was already typed, and [question] carries the field's
 * whole text as it grows. Typing, sending or leaving the chat stops listening and drops what the
 * recognizer still had. The microphone permission is asked for on the first tap, after a
 * rationale; refused, or on a phone without on-device speech, the user types.
 */
@Suppress("TooManyFunctions") // One per thing the screen can do with the mic, plus the session bookkeeping.
internal class ChatVoiceViewModel(private val voice: VoiceInput, private val languageTag: () -> String) :
    ViewModel() {

    private val mutableState = MutableStateFlow(ChatVoiceUiState())
    val state: StateFlow<ChatVoiceUiState> = mutableState.asStateFlow()

    private val questionChannel = Channel<String>(Channel.CONFLATED)

    /** The question field's new text while words arrive; only the latest matters. */
    val question: Flow<String> = questionChannel.receiveAsFlow()

    private val feedbackChannel = Channel<ChatVoiceFeedback>(Channel.BUFFERED)

    /** One event per moment, for haptics. */
    val feedback: Flow<ChatVoiceFeedback> = feedbackChannel.receiveAsFlow()

    private var session: VoiceSession? = null

    /** Bumped for every session, so a cancelled one's late events are ignored. */
    private var sessionId = 0

    /** What the field held when listening started: spoken words go after it. */
    private var typed = ""

    /** Whether the current session has put words in the field. */
    private var heardSome = false

    /**
     * The mic button, and "Try again" on a problem: stops listening when on (keeping what was heard),
     * else starts after the field's [input] (or asks for the microphone first).
     */
    fun onMicTap(micAllowed: Boolean, input: String) {
        when {
            mutableState.value.listening -> session?.stop()

            !voice.isAvailable() -> fail(VoiceFailure.NO_RECOGNIZER)

            micAllowed -> listen(input)

            else -> {
                typed = input
                mutableState.update { it.copy(askForMic = true, problem = null) }
            }
        }
    }

    /** The rationale closed, whether the user went on to the system prompt or not. */
    fun onMicRationaleClosed() = mutableState.update { it.copy(askForMic = false) }

    /** The system prompt's answer; granted, listening starts after what was typed before the rationale. */
    fun onMicPermission(granted: Boolean) {
        mutableState.update { it.copy(askForMic = false) }
        if (granted) listen(typed) else fail(VoiceFailure.PERMISSION_DENIED)
    }

    /** The user typed: that wins over listening, and over a voice problem still showing. */
    fun onTyped() = cancel()

    /** The problem banner was closed. */
    fun onDismissProblem() = mutableState.update { it.copy(problem = null) }

    /**
     * The question went (send, a suggestion), a chat opened or was cleared, or the screen stopped:
     * let go of the microphone and drop what it still had, with any voice problem or rationale showing.
     */
    fun cancel() {
        session?.cancel()
        forgetSession()
        mutableState.value = ChatVoiceUiState()
    }

    override fun onCleared() = cancel()

    private fun listen(input: String) {
        cancel()
        typed = input
        heardSome = false
        val id = ++sessionId
        mutableState.update { it.copy(status = ChatVoiceStatus.LISTENING, problem = null) }
        feedbackChannel.trySend(ChatVoiceFeedback.LISTENING)
        session = voice.start(languageTag()) { event -> if (id == sessionId) onVoiceEvent(event) }
    }

    private fun onVoiceEvent(event: VoiceEvent) {
        when (event) {
            VoiceEvent.Listening -> mutableState.update {
                if (it.status == ChatVoiceStatus.HEARING) it else it.copy(status = ChatVoiceStatus.LISTENING)
            }

            is VoiceEvent.Partial -> {
                heardSome = true
                mutableState.update { it.copy(status = ChatVoiceStatus.HEARING) }
                questionChannel.trySend(joined(event.text))
            }

            is VoiceEvent.Final -> {
                forgetSession()
                mutableState.update { it.copy(status = ChatVoiceStatus.IDLE) }
                questionChannel.trySend(joined(event.text))
                feedbackChannel.trySend(ChatVoiceFeedback.HEARD)
            }

            is VoiceEvent.Failed -> {
                val heard = heardSome
                forgetSession()
                mutableState.update { it.copy(status = ChatVoiceStatus.IDLE) }
                // Words heard before "no match" stay in the field for the user to fix: no need to say more.
                if (!(heard && event.failure == VoiceFailure.NO_MATCH)) fail(event.failure)
            }
        }
    }

    private fun fail(failure: VoiceFailure) {
        mutableState.update { it.copy(problem = failure) }
        feedbackChannel.trySend(ChatVoiceFeedback.PROBLEM)
    }

    /** The session ended or was cancelled: any event it still sends is ignored. */
    private fun forgetSession() {
        sessionId++
        session = null
    }

    private fun joined(heard: String): String = joinSpoken(typed, heard)
}

/** [heard] after what was [typed], with one space between them; either may be empty. */
internal fun joinSpoken(typed: String, heard: String): String {
    val before = typed.trimEnd()
    val said = heard.trim()
    return when {
        before.isEmpty() -> said
        said.isEmpty() -> before
        else -> "$before $said"
    }
}
