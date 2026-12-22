package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.ChatTurn
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.ChatHistory
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * K-01 Chat (APP_SPEC §8.3): sends questions to the [AssistantRuntime] one at a time and turns its
 * events into bubbles and Valo's state. The chat is kept on the phone ([history]): it is read back
 * when the screen opens, each bubble is saved once it's complete, and "Clear chat" deletes it.
 * Only this visit's exchanges go back to the model as history: an old answer's figures may be out
 * of date, and the grounding checker accepts numbers from the chat so far.
 */
@Suppress("TooManyFunctions") // One function per thing the chat screen does, plus the event bookkeeping.
internal class ChatViewModel(
    private val runtime: AssistantRuntime,
    /** The whole app's lifecycle (`ProcessLifecycleOwner`): its stop is the app going to the background. */
    private val appLifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle,
    private val history: ChatHistory = ChatHistory.inMemory(),
) : ViewModel() {

    private val mutableState = MutableStateFlow(ChatUiState(status = runtime.currentStatus, ready = false))
    val state: StateFlow<ChatUiState> = mutableState.asStateFlow()

    private var question: Job? = null
    private var nextId = 0L

    /** The first id of this visit; bubbles below it were read back from [history]. */
    private var sessionStart = 0L

    /**
     * Unloading the model when the app is backgrounded (PROJECT §8): stop the answer and let the
     * runtime free the model, unless extraction is using it.
     */
    private val backgroundWatcher = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            question?.cancel()
            viewModelScope.launch { runtime.onBackground() }
        }
    }

    init {
        // Undispatched: a history that is already at hand is shown before the first frame.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { restore() }
        viewModelScope.launch {
            runtime.status.collect { status -> mutableState.update { it.copy(status = status) } }
        }
        appLifecycle.addObserver(backgroundWatcher)
    }

    private suspend fun restore() {
        val restored = runCatching { history.load() }.getOrDefault(emptyList()).mapNotNull(ChatRecords::read)
        nextId = (restored.maxOfOrNull { it.id } ?: -1L) + 1
        sessionStart = nextId
        mutableState.update { it.copy(messages = restored, ready = true) }
    }

    override fun onCleared() {
        appLifecycle.removeObserver(backgroundWatcher)
    }

    fun onInputChange(text: String) = mutableState.update { it.copy(input = text) }

    /** Sends what was typed. */
    fun send(numbering: NumberingStyle) {
        val text = state.value.input.trim()
        if (state.value.canSend && text.isNotEmpty()) ask(text, numbering)
    }

    /** Asks [text] directly: a suggested question. */
    fun ask(text: String, numbering: NumberingStyle) {
        val current = state.value
        if (!current.ready || current.resting || current.phase.busy) return
        val earlier = turns(current.messages)
        val asked = ChatMessage.FromUser(nextId, text)
        val answerId = nextId + 1
        save(asked)
        mutableState.update {
            it.copy(
                messages = it.messages + asked + ChatMessage.FromValo(answerId),
                input = "",
                phase = ChatPhase.Preparing,
            )
        }
        nextId += 2
        run(answerId, AssistantRequest(text, earlier), numbering)
    }

    /**
     * The filter chip's edit (K-01): works the last answer out again with [excluded] taken out of
     * the term [concept], keeping the other terms' edits. The new answer replaces the old one.
     */
    fun editFilter(answerId: Long, concept: String, excluded: Set<String>, numbering: NumberingStyle) {
        val current = state.value
        if (current.editableAnswerId != answerId) return
        val answer = current.messages.last() as ChatMessage.FromValo
        val asked = current.messages.getOrNull(current.messages.lastIndex - 1) as? ChatMessage.FromUser ?: return
        val edits = answer.terms.associate { it.concept to it.excluded } + (concept to excluded)
        val earlier = turns(current.messages.dropLast(2))
        mutableState.update {
            it.copy(messages = it.messages.dropLast(1) + ChatMessage.FromValo(answerId), phase = ChatPhase.Preparing)
        }
        run(answerId, AssistantRequest(asked.text, earlier, termEdits = edits), numbering)
    }

    private fun run(answerId: Long, request: AssistantRequest, numbering: NumberingStyle) {
        question = viewModelScope.launch {
            try {
                runtime.ask(request, numbering).collect { onEvent(answerId, it) }
            } finally {
                // Stopped (or the screen went away) before the end: keep what arrived.
                finishIfOpen(answerId)
                // The finished answer replaces any earlier version of it (a filter edit).
                withContext(NonCancellable) { saveAnswer(answerId) }
            }
        }
    }

    /** The stop button: ends the answer here, keeping the text so far. */
    fun stop() {
        question?.cancel()
    }

    /** "Clear chat": the bubbles go, on screen and on the phone. */
    fun clear() {
        question?.cancel()
        mutableState.update { it.copy(messages = emptyList(), phase = ChatPhase.Idle) }
        viewModelScope.launch { runCatching { history.clear() } }
    }

    private fun save(message: ChatMessage) {
        viewModelScope.launch { runCatching { history.save(ChatRecords.of(message)) } }
    }

    private suspend fun saveAnswer(id: Long) {
        val answer = state.value.messages.firstOrNull { it.id == id } as? ChatMessage.FromValo ?: return
        if (!answer.streaming) runCatching { history.save(ChatRecords.of(answer)) }
    }

    private fun onEvent(id: Long, event: AssistantEvent) {
        when (event) {
            AssistantEvent.PreparingModel -> setPhase(ChatPhase.Preparing)

            is AssistantEvent.CheckingData -> setPhase(ChatPhase.Checking(event.call.name))

            is AssistantEvent.ToolFinished -> updateAnswer(id) { it.copy(toolRuns = it.toolRuns + event.outcome) }

            is AssistantEvent.AnswerDelta -> {
                setPhase(ChatPhase.Answering)
                updateAnswer(id) { it.copy(text = it.text + event.text) }
            }

            AssistantEvent.AnswerRetracted -> updateAnswer(id) { it.copy(text = "") }

            is AssistantEvent.Answered -> {
                updateAnswer(id) {
                    it.copy(
                        text = event.answer.text,
                        toolRuns = event.answer.toolRuns,
                        terms = event.answer.context.terms.terms,
                        grounding = event.answer.grounding,
                        streaming = false,
                    )
                }
                setPhase(ChatPhase.Idle)
            }

            is AssistantEvent.Guarded -> {
                updateAnswer(id) { it.copy(guarded = event.verdict, scamHelp = event.help, streaming = false) }
                setPhase(ChatPhase.Idle)
            }

            is AssistantEvent.NoteSaved -> {
                updateAnswer(id) { it.copy(savedNote = event.text, streaming = false) }
                setPhase(ChatPhase.Idle)
            }

            is AssistantEvent.Failed -> {
                updateAnswer(id) { it.copy(failure = event.reason, toolRuns = event.toolRuns, streaming = false) }
                setPhase(ChatPhase.Idle)
            }
        }
    }

    private fun finishIfOpen(id: Long) {
        mutableState.update { state ->
            val open = state.messages.any { it is ChatMessage.FromValo && it.id == id && it.streaming }
            if (!open) return@update state
            state.copy(
                messages = state.messages.map {
                    if (it is ChatMessage.FromValo && it.id == id) it.copy(streaming = false, stopped = true) else it
                },
                phase = ChatPhase.Idle,
            )
        }
    }

    private fun setPhase(phase: ChatPhase) = mutableState.update { it.copy(phase = phase) }

    private fun updateAnswer(id: Long, change: (ChatMessage.FromValo) -> ChatMessage.FromValo) =
        mutableState.update { state ->
            state.copy(
                messages = state.messages.map {
                    if (it is ChatMessage.FromValo &&
                        it.id == id
                    ) {
                        change(it)
                    } else {
                        it
                    }
                },
            )
        }

    /** This visit's finished exchanges, oldest first, for the prompt's "earlier in this chat". */
    private fun turns(messages: List<ChatMessage>): List<ChatTurn> =
        messages.filter { it.id >= sessionStart }.zipWithNext().mapNotNull { (asked, answered) ->
            if (asked is ChatMessage.FromUser && answered is ChatMessage.FromValo && answered.finished) {
                ChatTurn(asked.text, answered.text)
            } else {
                null
            }
        }
}
