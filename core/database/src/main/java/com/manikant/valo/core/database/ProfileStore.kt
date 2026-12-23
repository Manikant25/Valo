package com.manikant.valo.core.database

import com.manikant.valo.core.database.entity.UserProfileEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The user profile (APP_SPEC §6) as stored JSON, in the encrypted database: the data layer turns
 * it into a profile. Kept apart from the ledger, so a rebuild never touches it. `null` is no
 * profile yet.
 */
interface ProfileStore {

    /** The stored profile JSON, and again whenever it changes. */
    val profile: Flow<String?>

    suspend fun get(): String?

    suspend fun save(json: String)

    /** "Forget everything about me": the profile goes; transactions stay. */
    suspend fun delete()
}

/** [ProfileStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomProfileStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    ProfileStore {

    override val profile: Flow<String?> =
        flow { emitAll(database().userProfileDao().observe()) }
            .map { it?.body }
            .flowOn(ioDispatcher)

    override suspend fun get(): String? = withContext(ioDispatcher) { database().userProfileDao().get()?.body }

    override suspend fun save(json: String) =
        withContext(ioDispatcher) { database().userProfileDao().upsert(UserProfileEntity(body = json)) }

    override suspend fun delete() = withContext(ioDispatcher) { database().userProfileDao().delete() }
}

/** A [ProfileStore] that lasts as long as the process (tests, previews). */
class InMemoryProfileStore(initial: String? = null) : ProfileStore {
    private val state = MutableStateFlow(initial)

    override val profile: Flow<String?> = state.asStateFlow()

    override suspend fun get(): String? = state.value

    override suspend fun save(json: String) {
        state.value = json
    }

    override suspend fun delete() {
        state.value = null
    }
}
