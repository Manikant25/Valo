package com.manikant.valo.core.data.profile

import com.manikant.valo.core.database.ProfileStore
import com.manikant.valo.core.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What Valo knows about the user (APP_SPEC §6): onboarding writes the answers and confirmed facts,
 * the engines and the assistant read them, and "What Valo knows" (K-04) can forget them.
 */
interface UserProfileRepository {

    /** The stored profile ([UserProfile.EMPTY] before any answer), and again whenever it changes. */
    val profile: Flow<UserProfile>

    suspend fun current(): UserProfile

    /** Applies [change] to the stored profile and saves the result; changes never interleave. */
    suspend fun update(change: (UserProfile) -> UserProfile)

    /** "Forget everything about me": the profile goes back to empty; transactions stay. */
    suspend fun forget()
}

/** [UserProfileRepository] over the encrypted database's [ProfileStore], as JSON. */
class DefaultUserProfileRepository(private val store: ProfileStore) : UserProfileRepository {

    private val writes = Mutex()

    override val profile: Flow<UserProfile> = store.profile.map(::decode).distinctUntilChanged()

    override suspend fun current(): UserProfile = decode(store.get())

    override suspend fun update(change: (UserProfile) -> UserProfile) = writes.withLock {
        val before = decode(store.get())
        val after = change(before)
        if (after != before) store.save(UserProfileJson.encode(after))
    }

    override suspend fun forget() = writes.withLock { store.delete() }

    private fun decode(json: String?): UserProfile = json?.let(UserProfileJson::decode) ?: UserProfile.EMPTY
}
