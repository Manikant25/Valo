package com.manikant.valo.core.data.profile

/**
 * The user's own names, as the ledger reads them to tell a transfer to their own account at a
 * bank Valo doesn't read from a payment to someone else (#294): the profile's name, when given.
 */
fun interface OwnerNameSource {
    suspend fun ownerNames(): List<String>

    companion object {
        val NONE = OwnerNameSource { emptyList() }

        /** The name in [profile], if the user gave one. */
        fun of(profile: UserProfileRepository) = OwnerNameSource { listOfNotNull(profile.current().displayName) }
    }
}
