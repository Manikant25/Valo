package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.database.ChatStore
import com.manikant.valo.core.database.InMemoryChatStore
import com.manikant.valo.core.model.ChatRecord

/**
 * The chat's history on the phone (K-01: "History: stored locally; Clear chat is available"). Each
 * bubble is kept under its chat id once it is complete; "Clear chat" deletes them all. The
 * encrypted database holds it, so it is never backed up and goes with the ledger's reset.
 */
interface ChatHistory {

    /** The stored chat, oldest first. */
    suspend fun load(): List<ChatRecord>

    /** Keeps [record], replacing an earlier version of the same bubble. */
    suspend fun save(record: ChatRecord)

    suspend fun clear()

    companion object {
        /** Nothing kept beyond the screen (tests, previews). */
        fun inMemory(initial: List<ChatRecord> = emptyList()): ChatHistory =
            StoredChatHistory(InMemoryChatStore(initial))
    }
}

/** [ChatHistory] over the database's [ChatStore]. */
class StoredChatHistory(private val store: ChatStore) : ChatHistory {

    override suspend fun load(): List<ChatRecord> = store.all()

    override suspend fun save(record: ChatRecord) = store.save(record)

    override suspend fun clear() = store.deleteAll()
}
