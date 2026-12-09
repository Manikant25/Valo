package com.manikant.valo.core.security

/**
 * The database key can't be produced. The message never contains key material, so it is safe to
 * log the reason; callers still log only the type, as for every other startup failure.
 */
class DatabaseKeyException(val reason: Reason, cause: Throwable? = null) :
    Exception("Database key unavailable: $reason", cause) {

    enum class Reason {
        /** No wrapped key on disk, and the caller didn't ask to create one (the database already exists). */
        NO_STORED_KEY,

        /** A wrapped key is on disk, but the Keystore key that unwraps it is gone. */
        WRAPPING_KEY_MISSING,

        /** The stored blob is damaged, from an unknown format, or wrapped by a different key. */
        UNREADABLE,
    }
}
