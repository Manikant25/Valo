package com.manikant.valo.core.security

import com.manikant.valo.core.security.DatabaseKeyException.Reason
import java.security.SecureRandom

/**
 * The database passphrase: [KEY_BYTES] random bytes, made once per install.
 *
 * At rest it exists only wrapped by [wrapper] (AES-GCM under a Keystore key), in [storage]; the
 * plaintext lives in memory just long enough to open the database. It is never logged, and it is
 * not tied to user authentication: background capture must be able to write while the app is
 * locked. The app lock gates the UI instead.
 *
 * Each phone makes its own key; moving to a new phone re-encrypts the data (APP_SPEC D-01), so the
 * wrapped key never needs to leave the device.
 */
class DatabaseKeyStore(
    private val storage: WrappedKeyStorage,
    private val wrapper: AesGcmKeyWrapper,
    private val random: SecureRandom,
) : DatabaseKeySource,
    DatabaseKeyEraser {

    @Synchronized
    override fun passphrase(createIfMissing: Boolean): ByteArray {
        val stored = storage.read()
        return when {
            stored != null -> wrapper.unwrap(stored, PURPOSE)
            createIfMissing -> create()
            else -> throw DatabaseKeyException(Reason.NO_STORED_KEY)
        }
    }

    /** The Keystore key first (the real shredding: it never leaves the hardware), then the blob it wrapped. */
    @Synchronized
    override fun erase() {
        wrapper.deleteKey()
        storage.delete()
    }

    private fun create(): ByteArray {
        val passphrase = ByteArray(KEY_BYTES).also(random::nextBytes)
        // Stored before it is returned: a database is never created with a key that wasn't saved.
        storage.write(wrapper.wrapWithNewKey(passphrase, PURPOSE))
        return passphrase
    }

    companion object {
        /** 256 bits. */
        const val KEY_BYTES = 32

        /** Bound into the wrapped blob, so it can only ever be read back as the database key. */
        private val PURPOSE = "valo/database-key/v1".encodeToByteArray()
    }
}
