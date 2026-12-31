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
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.PromptBuilder
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.data.assistant.ChatThread
import com.manikant.valo.feature.assistant.impl.notify.AnswerNotices
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * K-01 Chat (APP_SPEC §8.3): sends questions to the [AssistantRuntime] one at a time and turns its
 * events into bubbles and Valo's state. The chat is kept on the phone ([history]) as
 * conversations: the screen opens on the last one if it is recent, or on a new chat, which is
 * saved with its first question; each bubble is saved once it's complete. "New chat" starts
 * another, a conversation can be opened from the history, and "Clear chat" deletes the open one.
 * The open conversation's last finished exchanges go back to the model as history, so a
 * follow-up keeps its meaning even days later; their figures may be out of date, so the grounding
 * checker never accepts numbers from them.
 *
 * A question left running when the app goes to the background carries on (#292): [answers] keeps
 * Valo alive meanwhile and says when the answer is ready, and the model is freed once it ends. A
 * conversation opened from that notice ([ChatSwitch.pending]) is opened once the chat is restored.
 */
@Suppress("TooManyFunctions") // One function per thing the chat screen does, plus the event bookkeeping.
internal class ChatViewModel(
    private val runtime: AssistantRuntime,
    /** The whole app's lifecycle (`ProcessLifecycleOwner`): its stop is the app going to the background. */
    private val appLifecycle: Lifecycle = ProcessLifecycleOwner.get().lifecycle,
    private val history: ChatHistory = ChatHistory.inMemory(),
    /** The history screen's requests: open a conversation, or conversations deleted there. */
    private val switch: ChatSwitch = ChatSwitch(),
    /** Trace sections for the first-token benchmark; the app passes [SystemChatTrace]. */
    private val trace: ChatTrace = ChatTrace.NONE,
    /** Keeps a question left running alive, and says when its answer is ready (#292). */
    private val answers: AnswerNotices = AnswerNotices.NONE,
) : ViewModel() {

    private val mutableState = MutableStateFlow(ChatUiState(status = runtime.currentStatus, ready = false))
    val state: StateFlow<ChatUiState> = mutableState.asStateFlow()

    private var question: Job? = null
    private var nextId = 0L

    /** The open conversation's id, once it has been saved; null for a new chat not asked anything yet. */
    private var conversation: Deferred<Long?>? = null

    /**
     * Unloading the model when the app is backgrounded (PROJECT §8): the runtime frees the model,
     * unless extraction is using it. A question still running finishes first (#292); the model is
     * freed when it ends, if the app is still in the background then.
     */
    private val backgroundWatcher = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            if (question?.isActive == true) {
                mutableState.update { it.copy(leftRunning = true) }
            } else {
                viewModelScope.launch { runtime.onBackground() }
            }
        }
    }

    /** Whether Valo is on screen: an answer that ends otherwise is announced. */
    private val visible: Boolean get() = appLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    init {
        // Undispatched: a history that is already at hand is shown before the first frame.
        val restoring = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { restore() }
        // A conversation an "answer ready" notice asked for, once the restored one is shown.
        viewModelScope.launch {
            restoring.join()
            switch.pending.filterNotNull().collect { id ->
                switch.take(id)
                open(id)
            }
        }
        viewModelScope.launch {
            runtime.status.collect { status -> mutableState.update { it.copy(status = status) } }
        }
        viewModelScope.launch {
            switch.events.collect { event ->
                when (event) {
                    is ChatSwitch.Event.Open -> open(event.id)
                    is ChatSwitch.Event.Deleted -> onDeleted(event.ids)
                    ChatSwitch.Event.DeletedAll -> onDeleted(emptySet(), all = true)
                }
            }
        }
        appLifecycle.addObserver(backgroundWatcher)
    }

    private suspend fun restore() {
        val thread = runCatching {
            // Bubbles kept before conversations get their words, for the history's search.
            history.fillMissingText(ChatRecords::words)
            history.resume()
        }.getOrNull()
        nextId = runCatching { history.nextRecordId() }.getOrDefault(0L)
        show(thread)
    }

    /** Shows [thread] (null: a new chat), ready for the next question. */
    private fun show(thread: ChatThread?) {
        val restored = thread?.records.orEmpty().mapNotNull(ChatRecords::read)
        nextId = maxOf(nextId, (restored.maxOfOrNull { it.id } ?: -1L) + 1)
        conversation = thread?.let { CompletableDeferred(it.conversation.id) }
        thread?.let { answers.clear(it.conversation.id) }
        mutableState.update {
            it.copy(
                messages = restored,
                phase = ChatPhase.Idle,
                ready = true,
                conversationId = thread?.conversation?.id,
            )
        }
    }

    /** "New chat": the open conversation stays in the history; the chat starts empty. */
    fun newChat() {
        leave()
        show(null)
    }

    /** Stops the answer running, if any, keeping it in its conversation as stopped. */
    private fun leave() {
        question?.cancel()
        val running = (state.value.messages.lastOrNull() as? ChatMessage.FromValo)?.takeIf { it.streaming }
        val into = conversation
        if (running != null && into != null) {
            val stopped = running.copy(streaming = false, stopped = true)
            viewModelScope.launch { into.await()?.let { runCatching { history.save(it, ChatRecords.of(stopped)) } } }
        }
    }

    /** Opens conversation [id] from the history to continue it. */
    fun open(id: Long) {
        if (id == state.value.conversationId) {
            answers.clear(id)
            return
        }
        leave()
        mutableState.update { it.copy(ready = false) }
        viewModelScope.launch {
            val thread = runCatching { history.open(id) }.getOrNull()
            show(thread)
        }
    }

    /** Conversations deleted from the history: if the open one is among them ([all] of them, or [ids]), start new. */
    fun onDeleted(ids: Set<Long>, all: Boolean = false) {
        val open = state.value.conversationId ?: return
        if (all || open in ids) newChat()
    }

    /** The chat is on screen: the open conversation's "answer ready" notice has been seen (#292). */
    fun onScreenShown() {
        state.value.conversationId?.let(answers::clear)
    }

    /** The offer to say when an answer is ready was shown, or isn't needed (#292). */
    fun onLeftRunningSeen() {
        mutableState.update { it.copy(leftRunning = false) }
    }

    override fun onCleared() {
        appLifecycle.removeObserver(backgroundWatcher)
    }

    fun onInputChange(text: String) {
        val before = state.value
        mutableState.update { it.copy(input = text) }
        // The first letter of a question: get the model and a session ready while the rest is typed (#282).
        val firstLetter = before.input.isBlank() && text.isNotBlank()
        if (firstLetter && !before.resting && !before.phase.busy) {
            viewModelScope.launch { runtime.prepare() }
        }
    }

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
        if (conversation == null) {
            // A new chat is saved with its first question, titled from it.
            val started = viewModelScope.async { runCatching { history.start(text).id }.getOrNull() }
            conversation = started
            viewModelScope.launch {
                val id = started.await()
                mutableState.update { it.copy(conversationId = id) }
            }
        }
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
        val into = conversation
        answers.working()
        question = viewModelScope.launch {
            val traced = trace.begin()
            try {
                runtime.ask(request, numbering).collect {
                    traced.on(it)
                    onEvent(answerId, it)
                }
            } finally {
                traced.end()
                // Stopped (or the screen went away) before the end: keep what arrived.
                finishIfOpen(answerId)
                // The finished answer replaces any earlier version of it (a filter edit).
                withContext(NonCancellable) {
                    saveAnswer(into, answerId)
                    answers.idle()
                    if (!visible) leftRunning(into, answerId, request.question)
                }
            }
        }
    }

    /**
     * Answer [id] ended while Valo was in the background (#292): say so, unless the user stopped
     * it, and free the model as the background watcher would have.
     */
    private suspend fun leftRunning(into: Deferred<Long?>?, id: Long, asked: String) {
        val answer = state.value.messages.firstOrNull { it.id == id } as? ChatMessage.FromValo
        if (answer != null && !answer.stopped) {
            answers.ready(into?.await(), asked, failed = answer.failure != null)
        }
        runtime.onBackground()
    }

    /** The stop button: ends the answer here, keeping the text so far. */
    fun stop() {
        question?.cancel()
    }

    /** "Clear chat": the open conversation goes, on screen and on the phone; the chat starts new. */
    fun clear() {
        question?.cancel()
        val open = conversation
        show(null)
        if (open != null) viewModelScope.launch { open.await()?.let { runCatching { history.delete(it) } } }
    }

    private fun save(message: ChatMessage) {
        val into = conversation ?: return
        viewModelScope.launch { into.await()?.let { runCatching { history.save(it, ChatRecords.of(message)) } } }
    }

    /** Saves answer [id] into conversation [into], if the screen still shows it complete. */
    private suspend fun saveAnswer(into: Deferred<Long?>?, id: Long) {
        val answer = state.value.messages.firstOrNull { it.id == id } as? ChatMessage.FromValo ?: return
        val conversationId = into?.await() ?: return
        if (!answer.streaming) runCatching { history.save(conversationId, ChatRecords.of(answer)) }
    }

    private fun onEvent(id: Long, event: AssistantEvent) {
        when (event) {
            AssistantEvent.PreparingModel -> setPhase(ChatPhase.Preparing)

            AssistantEvent.RestartingModel -> {
                // The question starts over on the new process: what came so far goes.
                updateAnswer(id) { it.copy(text = "", toolRuns = emptyList()) }
                setPhase(ChatPhase.Restarting)
            }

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
                        // An answer with no words would be an empty bubble: it shows the failure's sentence.
                        failure = FailureReason.EMPTY_ANSWER.takeIf { event.answer.text.isBlank() },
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

    /**
     * The open conversation's last finished exchanges, oldest first, for the prompt's "earlier in
     * this chat": as many as the prompt keeps ([PromptBuilder.MAX_HISTORY]).
     */
    private fun turns(messages: List<ChatMessage>): List<ChatTurn> =
        messages.zipWithNext().mapNotNull { (asked, answered) ->
            if (asked is ChatMessage.FromUser && answered is ChatMessage.FromValo && answered.finished) {
                ChatTurn(asked.text, answered.text)
            } else {
                null
            }
        }.takeLast(PromptBuilder.MAX_HISTORY)
}
