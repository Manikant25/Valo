package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.feature.assistant.impl.notify.AnswerNotices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The chat's question being answered, for the whole app (Koin `single`, #292). It runs in the
 * app's [scope], not the chat screen's, so the answer survives the screen going away: Valo
 * swiped from recents, or the activity destroyed in the background, while the process lives on.
 * The chat shows [current], and a chat made again picks a running answer back up.
 *
 * It turns the runtime's events into the answer bubble, saves the answer once it ends (a stopped
 * one too, as far as it got), and tells [answers] when a question starts and ends. An answer that
 * ends while Valo isn't visible is announced, unless the user stopped it, and the model is freed
 * then, as the chat would have done on going to the background. A question still running when the
 * app goes to the background sets [leftRunning], so the chat may offer notifications once back.
 */
internal class ChatQuestions(
    private val runtime: AssistantRuntime,
    private val history: ChatHistory,
    /** The whole app's lifecycle (`ProcessLifecycleOwner`): its stop is the app going to the background. */
    private val appLifecycle: Lifecycle,
    private val answers: AnswerNotices = AnswerNotices.NONE,
    /** Trace sections for the first-token benchmark; the app passes [SystemChatTrace]. */
    private val trace: ChatTrace = ChatTrace.NONE,
    private val scope: CoroutineScope,
) {
    /**
     * The answer being written, or the last one written: [answer] to [asked] in [conversation]
     * (null until that conversation is saved), with the chat's [phase]; [active] while it runs.
     */
    data class Running(
        val asked: String,
        val answer: ChatMessage.FromValo,
        val phase: ChatPhase,
        val active: Boolean,
        val conversation: Long? = null,
    )

    private val mutable = MutableStateFlow<Running?>(null)
    val current: StateFlow<Running?> = mutable.asStateFlow()

    private val mutableLeftRunning = MutableStateFlow(false)
    val leftRunning: StateFlow<Boolean> = mutableLeftRunning.asStateFlow()

    private var job: Job? = null

    val running: Boolean get() = job?.isActive == true

    private val visible: Boolean get() = appLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    init {
        appLifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    if (running) mutableLeftRunning.value = true
                }
            },
        )
    }

    /**
     * Answers [request] into bubble [answerId] of conversation [into] (null: it couldn't be saved),
     * replacing any earlier version of that bubble once it ends (a filter edit).
     */
    fun start(answerId: Long, request: AssistantRequest, numbering: NumberingStyle, into: Deferred<Long?>?) {
        job?.cancel()
        mutable.value = Running(request.question, ChatMessage.FromValo(answerId), ChatPhase.Preparing, active = true)
        answers.working()
        job = scope.launch {
            launch { conversationOf(into)?.let { id -> mutable.update { it?.copy(conversation = id) } } }
            val traced = trace.begin()
            try {
                runtime.ask(request, numbering).collect {
                    traced.on(it)
                    onEvent(it)
                }
            } finally {
                traced.end()
                withContext(NonCancellable) { end(into, request.question) }
            }
        }
    }

    /** The stop button, or the chat leaving the conversation: ends the answer here, keeping what arrived. */
    fun stop() {
        job?.cancel()
    }

    /** The offer to say when an answer is ready was shown, or isn't needed. */
    fun onLeftRunningSeen() {
        mutableLeftRunning.value = false
    }

    private suspend fun end(into: Deferred<Long?>?, asked: String) {
        // Stopped (or failed to finish) before the end: keep what arrived.
        mutable.update { running ->
            running?.let {
                val open = it.answer.streaming
                it.copy(
                    answer = if (open) it.answer.copy(streaming = false, stopped = true) else it.answer,
                    phase = ChatPhase.Idle,
                    active = false,
                )
            }
        }
        val ended = mutable.value ?: return
        val conversation = conversationOf(into)
        mutable.update { it?.copy(conversation = conversation) }
        conversation?.let { runCatching { history.save(it, ChatRecords.of(ended.answer)) } }
        answers.idle()
        if (!visible) {
            if (!ended.answer.stopped) answers.ready(conversation, asked, failed = ended.answer.failure != null)
            runtime.onBackground()
        }
    }

    /** The conversation's id, or null when it couldn't be saved (or its start was cut short). */
    private suspend fun conversationOf(into: Deferred<Long?>?): Long? = runCatching { into?.await() }.getOrNull()

    private fun onEvent(event: AssistantEvent) {
        when (event) {
            AssistantEvent.PreparingModel -> setPhase(ChatPhase.Preparing)

            AssistantEvent.RestartingModel -> {
                // The question starts over on the new process: what came so far goes.
                updateAnswer { it.copy(text = "", toolRuns = emptyList()) }
                setPhase(ChatPhase.Restarting)
            }

            is AssistantEvent.CheckingData -> setPhase(ChatPhase.Checking(event.call.name))

            is AssistantEvent.ToolFinished -> updateAnswer { it.copy(toolRuns = it.toolRuns + event.outcome) }

            is AssistantEvent.AnswerDelta -> {
                setPhase(ChatPhase.Answering)
                updateAnswer { it.copy(text = it.text + event.text) }
            }

            AssistantEvent.AnswerRetracted -> updateAnswer { it.copy(text = "") }

            is AssistantEvent.Answered -> {
                updateAnswer {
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
                updateAnswer { it.copy(guarded = event.verdict, scamHelp = event.help, streaming = false) }
                setPhase(ChatPhase.Idle)
            }

            is AssistantEvent.NoteSaved -> {
                updateAnswer { it.copy(savedNote = event.text, streaming = false) }
                setPhase(ChatPhase.Idle)
            }

            is AssistantEvent.Failed -> {
                updateAnswer { it.copy(failure = event.reason, toolRuns = event.toolRuns, streaming = false) }
                setPhase(ChatPhase.Idle)
            }
        }
    }

    private fun setPhase(phase: ChatPhase) = mutable.update { it?.copy(phase = phase) }

    private fun updateAnswer(change: (ChatMessage.FromValo) -> ChatMessage.FromValo) =
        mutable.update { it?.copy(answer = change(it.answer)) }
}
