package com.manikant.valo.core.database

import com.manikant.valo.core.database.entity.ModelAnswerEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The on-device model's answers by message id, so stopped LLM work resumes where it was. An
 * answer counts only for the same [fingerprint] (the message, the model file and the prompt): a
 * new model or prompt asks again. Cleared with everything else by [LedgerStore.clearAll].
 */
interface ModelAnswerStore {

    /** The stored answer for [messageId] if it was made with [fingerprint], else `null`. */
    suspend fun answer(messageId: String, fingerprint: String): String?

    suspend fun save(messageId: String, fingerprint: String, answer: String)
}

/** [ModelAnswerStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomModelAnswerStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ModelAnswerStore {

    override suspend fun answer(messageId: String, fingerprint: String): String? = withContext(ioDispatcher) {
        database().modelAnswerDao().get(messageId)?.takeIf { it.fingerprint == fingerprint }?.answer
    }

    override suspend fun save(messageId: String, fingerprint: String, answer: String) = withContext(ioDispatcher) {
        database().modelAnswerDao().upsert(ModelAnswerEntity(messageId, fingerprint, answer))
    }
}

/** A [ModelAnswerStore] that lasts as long as the process (tests, and before the database exists). */
class InMemoryModelAnswerStore : ModelAnswerStore {
    private val answers = ConcurrentHashMap<String, Pair<String, String>>()

    override suspend fun answer(messageId: String, fingerprint: String): String? =
        answers[messageId]?.takeIf { it.first == fingerprint }?.second

    override suspend fun save(messageId: String, fingerprint: String, answer: String) {
        answers[messageId] = fingerprint to answer
    }
}
