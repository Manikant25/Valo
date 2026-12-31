package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.feature.assistant.api.ChatThreadOpener
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the chat history screen tells the chat, which stays open behind it: open a conversation,
 * or the conversations deleted (so the chat starts new if it was showing one of them). One for
 * the app (Koin `single`).
 *
 * A conversation to open from outside the chat (an "answer ready" notification, #292) waits in
 * [pending] until the chat has restored itself and takes it, so a cold start doesn't lose it.
 */
internal class ChatSwitch {

    sealed interface Event {
        data class Open(val id: Long) : Event

        data class Deleted(val ids: Set<Long>) : Event

        data object DeletedAll : Event
    }

    private val mutableEvents = MutableSharedFlow<Event>(extraBufferCapacity = BUFFER)
    val events: SharedFlow<Event> = mutableEvents.asSharedFlow()

    private val mutablePending = MutableStateFlow<Long?>(null)
    val pending: StateFlow<Long?> = mutablePending.asStateFlow()

    fun open(id: Long) {
        mutableEvents.tryEmit(Event.Open(id))
    }

    /** For the shell, from a notification: the conversation is kept until the chat takes it ([take]). */
    val opener = ChatThreadOpener { conversationId -> mutablePending.value = conversationId }

    /** The chat opened [id]: it no longer waits. */
    fun take(id: Long) {
        mutablePending.compareAndSet(id, null)
    }

    fun deleted(id: Long) {
        mutableEvents.tryEmit(Event.Deleted(setOf(id)))
    }

    fun deletedAll() {
        mutableEvents.tryEmit(Event.DeletedAll)
    }

    private companion object {
        const val BUFFER = 8
    }
}
