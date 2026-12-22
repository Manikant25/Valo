package com.manikant.valo.core.database

import com.manikant.valo.core.database.entity.ChatMessageEntity
import com.manikant.valo.core.model.ChatRecord
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** The chat's history (K-01: stored locally, with "Clear chat"), oldest first. */
interface ChatStore {

    suspend fun all(): List<ChatRecord>

    /** Saves [record], replacing a stored one with the same id. */
    suspend fun save(record: ChatRecord)

    suspend fun deleteAll()
}

/** [ChatStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomChatStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ChatStore {

    override suspend fun all(): List<ChatRecord> =
        withContext(ioDispatcher) { database().chatMessageDao().getAll().map { ChatRecord(it.id, it.body) } }

    override suspend fun save(record: ChatRecord) =
        withContext(ioDispatcher) { database().chatMessageDao().upsert(ChatMessageEntity(record.id, record.body)) }

    override suspend fun deleteAll() = withContext(ioDispatcher) { database().chatMessageDao().deleteAll() }
}

/** A [ChatStore] that lasts as long as the process (tests, previews). */
class InMemoryChatStore(initial: List<ChatRecord> = emptyList()) : ChatStore {
    private val records = sortedMapOf<Long, ChatRecord>().apply { initial.forEach { put(it.id, it) } }

    override suspend fun all(): List<ChatRecord> = synchronized(records) { records.values.toList() }

    override suspend fun save(record: ChatRecord) = synchronized(records) { records[record.id] = record }

    override suspend fun deleteAll() = synchronized(records) { records.clear() }
}
