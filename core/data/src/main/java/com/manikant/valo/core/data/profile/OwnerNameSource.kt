package com.manikant.valo.core.data.profile

import com.manikant.valo.core.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/**
 * What the ledger knows about the user's own names (#294), to tell a transfer to their own account
 * at a bank Valo doesn't read from a payment to someone else.
 */
data class OwnerNames(
    /** The profile's name: a full name matches as banks print it; a one-word name is a first name only. */
    val profile: List<String> = emptyList(),
    /** Payees (names or UPI IDs) the user said are themselves. */
    val confirmed: Set<String> = emptySet(),
    /** Payees the user said are not themselves. */
    val refused: Set<String> = emptySet(),
) {
    companion object {
        val NONE = OwnerNames()
    }
}

/** Reads the user's [OwnerNames] and keeps their answers about payees. */
interface OwnerNameSource {
    /** The current names, then each change. */
    val names: Flow<OwnerNames>

    suspend fun current(): OwnerNames

    /** Remembers the user's answer: [payee] (as printed) is, or is not, themselves. */
    suspend fun decide(payee: String, isOwn: Boolean)

    companion object {
        val NONE: OwnerNameSource = object : OwnerNameSource {
            override val names: Flow<OwnerNames> = emptyFlow()

            override suspend fun current() = OwnerNames.NONE

            override suspend fun decide(payee: String, isOwn: Boolean) = Unit
        }

        /** The names in [profile]: its name, and the payees the user answered about. */
        fun of(profile: UserProfileRepository): OwnerNameSource = ProfileOwnerNames(profile)
    }
}

private class ProfileOwnerNames(private val profile: UserProfileRepository) : OwnerNameSource {

    override val names: Flow<OwnerNames> = profile.profile.map(::namesOf).distinctUntilChanged()

    override suspend fun current() = namesOf(profile.current())

    override suspend fun decide(payee: String, isOwn: Boolean) {
        val printed = payee.trim().takeIf { it.isNotEmpty() } ?: return
        profile.update {
            if (isOwn) {
                it.copy(ownNames = it.ownNames + printed, notOwnNames = it.notOwnNames - printed)
            } else {
                it.copy(ownNames = it.ownNames - printed, notOwnNames = it.notOwnNames + printed)
            }
        }
    }

    private fun namesOf(p: UserProfile) = OwnerNames(listOfNotNull(p.displayName), p.ownNames, p.notOwnNames)
}
