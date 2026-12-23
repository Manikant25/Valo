package com.manikant.valo.feature.assistant.impl

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * What the chat history screen tells the chat, which stays open behind it: open a conversation,
 * or the conversations deleted (so the chat starts new if it was showing one of them). One for
 * the app (Koin `single`).
 */
internal class ChatSwitch {

    sealed interface Event {
        data class Open(val id: Long) : Event

        data class Deleted(val ids: Set<Long>) : Event

        data object DeletedAll : Event
    }

    private val mutableEvents = MutableSharedFlow<Event>(extraBufferCapacity = BUFFER)
    val events: SharedFlow<Event> = mutableEvents.asSharedFlow()

    fun open(id: Long) {
        mutableEvents.tryEmit(Event.Open(id))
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
