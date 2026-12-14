package com.manikant.valo.feature.debug.impl.playground

import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The chat's sessions, as `LlmSession`'s KDoc sets out: one parent holds the system prompt (read
 * once) and never runs a turn; the conversation runs on a fork of it; a cancelled fork is closed
 * and replaced by a new fork of the parent. One operation at a time, under [lock].
 */
internal class ChatSessions(private val ioDispatcher: CoroutineDispatcher) {

    private val lock = Mutex()
    private var parent: LlmSession? = null
    private var parentEngine: LlmEngine? = null
    private var parentPrompt: String? = null
    private var conversation: LlmSession? = null

    /** Every session still held, for closing when the screen goes away. */
    val open: List<LlmSession> get() = listOfNotNull(conversation, parent)

    /**
     * The fork the conversation runs on, opening a parent for [prompt] when the engine or the prompt
     * changed. Second: whether this call read the system prompt into a new parent.
     */
    suspend fun conversation(engine: LlmEngine, prompt: String): Pair<LlmSession, Boolean> = lock.withLock {
        var readPrompt = false
        if (parentEngine !== engine || parentPrompt != prompt || parent?.isUsable != true) {
            close(open)
            conversation = null
            parent = engine.openSession(
                SessionOptions(systemPrompt = prompt.ifBlank { null }, prefillSystemPrompt = prompt.isNotBlank()),
            )
            parentEngine = engine
            parentPrompt = prompt
            readPrompt = prompt.isNotBlank()
        }
        val current = conversation?.takeIf { it.isUsable } ?: run {
            close(listOfNotNull(conversation))
            requireNotNull(parent).fork().also { conversation = it }
        }
        current to readPrompt
    }

    suspend fun tokenCount(session: LlmSession): Int = lock.withLock { session.tokenCount() }

    /**
     * After a stop: closes the conversation if its turn was cancelled and forks the parent again.
     * Returns whether it did.
     */
    suspend fun replaceCancelled(): Boolean = lock.withLock {
        val current = conversation
        if (current == null || current.isUsable) return@withLock false
        close(listOf(current))
        conversation = parent?.takeIf { it.isUsable }?.fork()
        true
    }

    /** Drops the conversation; the next question starts a new fork of the parent. */
    suspend fun reset() = lock.withLock {
        close(listOfNotNull(conversation))
        conversation = null
    }

    /** Closing blocks while a turn is cancelled, so it runs on [ioDispatcher]. */
    private suspend fun close(sessions: List<LlmSession>) {
        if (sessions.isNotEmpty()) withContext(ioDispatcher) { sessions.forEach { it.close() } }
    }
}
