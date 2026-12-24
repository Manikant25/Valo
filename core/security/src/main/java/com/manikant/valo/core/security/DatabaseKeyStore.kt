package com.manikant.valo.core.security

import com.manikant.valo.core.security.DatabaseKeyException.Reason
import java.security.SecureRandom

/**
 * Where the database key lives when it is bound to an unlocked phone (#192, Android 15 and later):
 * its own blob in [storage], wrapped by a Keystore key made with `setUnlockedDeviceRequired(true)`
 * ([wrapper]), so the ledger can't be opened while the phone is locked. [lockState] tells a locked
 * phone apart from a lost key.
 */
class UnlockBoundKey(val storage: WrappedKeyStorage, val wrapper: AesGcmKeyWrapper, val lockState: DeviceLockState)

/**
 * The database passphrase: [KEY_BYTES] random bytes, made once per install.
 *
 * At rest it exists only wrapped (AES-GCM under a Keystore key); the plaintext lives in memory just
 * long enough to open the database. It is never logged. It is not tied to user authentication:
 * background capture must be able to write while the app is locked, and the app lock gates the UI.
 *
 * Without [unlockBound] (Android 14 and lower) the key is wrapped by [wrapper] in [storage], usable
 * whenever the phone has been unlocked once since boot. With it, the key is wrapped by the
 * unlock-bound key instead: a process started while the phone is locked can't open the database
 * ([Reason.DEVICE_LOCKED]) and waits for the unlock, while a database already open stays open.
 *
 * An existing install moves over on its first start with the phone unlocked: the key is wrapped
 * under the unlock-bound key, read back and compared, and only then is the old wrapping deleted.
 * Any failure before that point keeps the old wrapping and tries again on the next start; a crash
 * at any step leaves a key that still opens the database.
 *
 * Each phone makes its own key; moving to a new phone re-encrypts the data (APP_SPEC D-01), so the
 * wrapped key never needs to leave the device.
 */
class DatabaseKeyStore(
    private val storage: WrappedKeyStorage,
    private val wrapper: AesGcmKeyWrapper,
    private val random: SecureRandom,
    private val unlockBound: UnlockBoundKey? = null,
) : DatabaseKeySource,
    DatabaseKeyEraser {

    @Synchronized
    override fun passphrase(createIfMissing: Boolean): ByteArray {
        val bound = unlockBound ?: return legacyPassphrase(createIfMissing)
        val legacyBlob = storage.read()
        val fromBound = bound.storage.read()?.let { boundPassphrase(bound, it, legacyBlob) }
        return fromBound ?: if (legacyBlob != null) {
            wrapper.unwrap(legacyBlob, PURPOSE).also { passphrase ->
                if (!bound.lockState.isDeviceLocked()) moveToUnlockBound(bound, passphrase)
            }
        } else {
            createUnlockBound(bound, createIfMissing)
        }
    }

    /**
     * The key from the unlock-bound blob; `null` to fall back to [legacyBlob], which still exists
     * only when a move was cut short (then it holds the same key, or the only working copy).
     */
    private fun boundPassphrase(bound: UnlockBoundKey, boundBlob: ByteArray, legacyBlob: ByteArray?): ByteArray? = try {
        if (bound.lockState.isDeviceLocked()) throw DatabaseKeyException(Reason.DEVICE_LOCKED)
        bound.wrapper.unwrap(boundBlob, PURPOSE).also { if (legacyBlob != null) deleteLegacy() }
    } catch (e: DatabaseKeyException) {
        // Locked, or locked between the check and the Keystore call: a wait, not a loss.
        val locked = e.reason == Reason.DEVICE_LOCKED || bound.lockState.isDeviceLocked()
        when {
            // Mid-move, the old wrapping still opens the database, locked or not.
            legacyBlob != null -> null.also {
                // Unlocked, the new blob didn't read back: a move cut short before its check.
                if (!locked) discardUnlockBound(bound)
            }

            locked -> throw if (e.reason == Reason.DEVICE_LOCKED) e else DatabaseKeyException(Reason.DEVICE_LOCKED, e)

            else -> throw e
        }
    }

    private fun createUnlockBound(bound: UnlockBoundKey, createIfMissing: Boolean): ByteArray = when {
        !createIfMissing -> throw DatabaseKeyException(Reason.NO_STORED_KEY)

        // The unlock-bound key can't encrypt while the phone is locked either.
        bound.lockState.isDeviceLocked() -> throw DatabaseKeyException(Reason.DEVICE_LOCKED)

        else -> create(bound.storage, bound.wrapper)
    }

    private fun legacyPassphrase(createIfMissing: Boolean): ByteArray {
        val stored = storage.read()
        return when {
            stored != null -> wrapper.unwrap(stored, PURPOSE)
            createIfMissing -> create(storage, wrapper)
            else -> throw DatabaseKeyException(Reason.NO_STORED_KEY)
        }
    }

    /**
     * Wraps [passphrase] under a new unlock-bound key and checks it reads back before deleting the
     * old wrapping. A failure up to the check undoes the new wrapping and keeps the old one.
     */
    @Suppress("TooGenericExceptionCaught") // Whatever fails (Keystore, disk), the old wrapping stays.
    private fun moveToUnlockBound(bound: UnlockBoundKey, passphrase: ByteArray) {
        val moved = try {
            bound.storage.write(bound.wrapper.wrapWithNewKey(passphrase, PURPOSE))
            val stored = bound.storage.read() ?: throw DatabaseKeyException(Reason.UNREADABLE)
            val readBack = bound.wrapper.unwrap(stored, PURPOSE)
            val same = readBack.contentEquals(passphrase)
            readBack.fill(0)
            same
        } catch (_: Exception) {
            false
        }
        if (moved) deleteLegacy() else discardUnlockBound(bound)
    }

    /** Past the check: the unlock-bound blob opens the database, so the old wrapping may go. */
    @Suppress("TooGenericExceptionCaught") // A leftover is deleted on the next start; it never blocks opening.
    private fun deleteLegacy() {
        try {
            wrapper.deleteKey()
            storage.delete()
        } catch (_: Exception) {
            // Tried again on the next start.
        }
    }

    @Suppress("TooGenericExceptionCaught") // Best effort: the old wrapping is still the one used.
    private fun discardUnlockBound(bound: UnlockBoundKey) {
        try {
            bound.storage.delete()
            bound.wrapper.deleteKey()
        } catch (_: Exception) {
            // A leftover unlock-bound blob is ignored while the old one exists, and replaced by the next move.
        }
    }

    /** Every Keystore key first (the real shredding: they never leave the hardware), then the blobs they wrapped. */
    @Synchronized
    override fun erase() {
        wrapper.deleteKey()
        unlockBound?.wrapper?.deleteKey()
        storage.delete()
        unlockBound?.storage?.delete()
    }

    private fun create(target: WrappedKeyStorage, targetWrapper: AesGcmKeyWrapper): ByteArray {
        val passphrase = ByteArray(KEY_BYTES).also(random::nextBytes)
        // Stored before it is returned: a database is never created with a key that wasn't saved.
        target.write(targetWrapper.wrapWithNewKey(passphrase, PURPOSE))
        return passphrase
    }

    companion object {
        /** 256 bits. */
        const val KEY_BYTES = 32

        /** Bound into the wrapped blob, so it can only ever be read back as the database key. */
        private val PURPOSE = "valo/database-key/v1".encodeToByteArray()
    }
}
