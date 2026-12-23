package com.manikant.valo.core.security

/**
 * Destroys the database key for good (Settings → Delete everything, APP_SPEC T-10): once it is
 * gone, the encrypted database can never be opened again, even if its file lingers on flash.
 */
fun interface DatabaseKeyEraser {
    fun erase()
}

/** Where the database gets its passphrase; [DatabaseKeyStore] in the app. */
fun interface DatabaseKeySource {
    /**
     * Returns a new copy of the passphrase; the caller should clear it (`fill(0)`) once used.
     *
     * With no stored key: creates and stores one if [createIfMissing], else throws
     * [DatabaseKeyException] with [DatabaseKeyException.Reason.NO_STORED_KEY]. Pass `false` when a
     * database already exists, since a new key couldn't open it.
     */
    fun passphrase(createIfMissing: Boolean): ByteArray
}
