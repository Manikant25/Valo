package com.manikant.valo.core.security

import com.manikant.valo.core.security.DatabaseKeyException.Reason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The database key bound to an unlocked phone (#192): new installs, the move of an existing
 * install, and every way the move can be cut short. The Keystore's refusal while locked is played
 * by [LockableKeyProvider], which hands out a wrong key then, so the unwrap fails as it does on a
 * phone.
 */
class UnlockBoundDatabaseKeyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var locked = false
    private val lockState = DeviceLockState { locked }
    private val legacyKeys = FakeKeyProvider()
    private val boundKeys = LockableKeyProvider { locked }
    private val legacyFile: File get() = File(tmp.root, "database.key.wrapped")
    private val boundFile: File get() = File(tmp.root, "database.key.unlocked.wrapped")
    private var boundStorage: WrappedKeyStorage = FileWrappedKeyStorage { boundFile }

    /** Android 14 and lower: the old wrapping only. */
    private fun legacyStore() =
        DatabaseKeyStore(FileWrappedKeyStorage { legacyFile }, AesGcmKeyWrapper(legacyKeys), SecureRandom())

    /** Android 15 and later, as after an app restart. */
    private fun store() = DatabaseKeyStore(
        storage = FileWrappedKeyStorage { legacyFile },
        wrapper = AesGcmKeyWrapper(legacyKeys),
        random = SecureRandom(),
        unlockBound = UnlockBoundKey(boundStorage, AesGcmKeyWrapper(boundKeys), lockState),
    )

    private fun reason(block: () -> Unit) = assertThrows(DatabaseKeyException::class.java) { block() }.reason

    @Test
    fun aNewInstallUsesOnlyTheUnlockBoundKey() {
        val passphrase = store().passphrase(createIfMissing = true)

        assertTrue(boundFile.exists())
        assertFalse(legacyFile.exists())
        assertEquals(0, legacyKeys.created)
        assertArrayEquals(passphrase, store().passphrase(createIfMissing = false))
    }

    @Test
    fun aNewInstallWhileLockedWaitsAndCreatesNothing() {
        locked = true
        assertEquals(Reason.DEVICE_LOCKED, reason { store().passphrase(createIfMissing = true) })
        assertFalse(boundFile.exists())
        assertEquals(0, boundKeys.created)
    }

    @Test
    fun whileLockedTheDatabaseCantBeOpenedAndNothingChanges() {
        val passphrase = store().passphrase(createIfMissing = true)
        val blob = boundFile.readBytes()
        locked = true

        assertEquals(Reason.DEVICE_LOCKED, reason { store().passphrase(createIfMissing = false) })
        assertEquals(Reason.DEVICE_LOCKED, reason { store().passphrase(createIfMissing = true) })
        assertArrayEquals(blob, boundFile.readBytes())

        locked = false
        assertArrayEquals(passphrase, store().passphrase(createIfMissing = false))
    }

    @Test
    fun lockingBetweenTheCheckAndTheKeystoreIsAWaitNotALoss() {
        store().passphrase(createIfMissing = true)
        var checks = 0
        val racing = DatabaseKeyStore(
            storage = FileWrappedKeyStorage { legacyFile },
            wrapper = AesGcmKeyWrapper(legacyKeys),
            random = SecureRandom(),
            // Unlocked at the first check, locked by the time the Keystore is asked.
            unlockBound = UnlockBoundKey(boundStorage, AesGcmKeyWrapper(boundKeys), DeviceLockState { checks++ > 0 }),
        )
        boundKeys.refuse = true
        assertEquals(Reason.DEVICE_LOCKED, reason { racing.passphrase(createIfMissing = false) })
        assertTrue(boundFile.exists())
    }

    @Test
    fun anExistingInstallMovesOnItsFirstUnlockedStart() {
        val before = legacyStore().passphrase(createIfMissing = true)

        val after = store().passphrase(createIfMissing = false)

        assertArrayEquals(before, after)
        assertTrue(boundFile.exists())
        assertFalse("the old blob is deleted", legacyFile.exists())
        assertNull("and so is the old Keystore key", legacyKeys.existingKey())
        assertArrayEquals(before, store().passphrase(createIfMissing = false))
    }

    @Test
    fun aLockedStartBeforeTheMoveKeepsTheOldKeyAndMovesLater() {
        val before = legacyStore().passphrase(createIfMissing = true)
        locked = true

        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertFalse(boundFile.exists())
        assertTrue(legacyFile.exists())

        locked = false
        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertFalse(legacyFile.exists())
    }

    @Test
    fun aKeystoreFailureDuringTheMoveKeepsTheOldKey() {
        val before = legacyStore().passphrase(createIfMissing = true)
        boundKeys.failCreate = true

        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertTrue(legacyFile.exists())
        assertNotNull(legacyKeys.existingKey())
        assertFalse(boundFile.exists())

        boundKeys.failCreate = false
        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertFalse(legacyFile.exists())
    }

    @Test
    fun aDiskFailureDuringTheMoveKeepsTheOldKey() {
        val before = legacyStore().passphrase(createIfMissing = true)
        boundStorage = object : WrappedKeyStorage {
            override fun read(): ByteArray? = null
            override fun write(blob: ByteArray) = throw IOException("disk full")
            override fun delete() = Unit
        }

        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertTrue(legacyFile.exists())
        assertNotNull(legacyKeys.existingKey())
        assertNull("the half-made key is deleted", boundKeys.existingKey())
    }

    @Test
    fun aMoveThatDoesntReadBackIsUndone() {
        val before = legacyStore().passphrase(createIfMissing = true)
        val real = FileWrappedKeyStorage { boundFile }
        boundStorage = object : WrappedKeyStorage by real {
            // What was written comes back damaged.
            override fun read(): ByteArray? = real.read()?.also {
                it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
            }
        }

        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertTrue(legacyFile.exists())
        assertNotNull(legacyKeys.existingKey())
        assertFalse(boundFile.exists())
    }

    @Test
    fun aCrashAfterTheMoveWasWrittenFinishesTheCleanUpNextTime() {
        val before = legacyStore().passphrase(createIfMissing = true)
        // Both blobs on disk, both good: the process died right after writing the new one.
        boundStorage.write(AesGcmKeyWrapper(boundKeys).wrapWithNewKey(before, PURPOSE))

        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertFalse(legacyFile.exists())
        assertNull(legacyKeys.existingKey())
    }

    @Test
    fun aCrashedMoveWithABrokenNewBlobFallsBackToTheOldKeyAndMovesAgain() {
        val before = legacyStore().passphrase(createIfMissing = true)
        boundFile.writeBytes(byteArrayOf(1, 12, 0, 0, 0))

        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertFalse(legacyFile.exists())
        assertArrayEquals(before, store().passphrase(createIfMissing = false))
    }

    @Test
    fun whileLockedMidMoveTheOldKeyStillOpensTheDatabase() {
        val before = legacyStore().passphrase(createIfMissing = true)
        boundStorage.write(AesGcmKeyWrapper(boundKeys).wrapWithNewKey(before, PURPOSE))
        locked = true

        assertArrayEquals(before, store().passphrase(createIfMissing = false))
        assertTrue("nothing is cleaned up while locked", legacyFile.exists())
    }

    @Test
    fun aLostUnlockBoundKeyFailsAndKeepsTheBlob() {
        store().passphrase(createIfMissing = true)
        val blob = boundFile.readBytes()
        boundKeys.deleteKey()

        assertEquals(Reason.WRAPPING_KEY_MISSING, reason { store().passphrase(createIfMissing = true) })
        assertArrayEquals(blob, boundFile.readBytes())
    }

    @Test
    fun eraseDestroysBothKeysAndBothBlobs() {
        legacyStore().passphrase(createIfMissing = true)
        // Mid-move: both wrappings exist.
        boundStorage.write(AesGcmKeyWrapper(boundKeys).wrapWithNewKey(ByteArray(32), PURPOSE))

        store().erase()

        assertFalse(legacyFile.exists())
        assertFalse(boundFile.exists())
        assertNull(legacyKeys.existingKey())
        assertNull(boundKeys.existingKey())
    }

    private companion object {
        val PURPOSE = "valo/database-key/v1".encodeToByteArray()
    }
}

/**
 * A software key that plays an unlock-bound Keystore key: while [isLocked] (or [refuse]) it hands
 * out a wrong key, so decryption fails as the Keystore's refusal does.
 */
class LockableKeyProvider(private val isLocked: () -> Boolean) : WrappingKeyProvider {
    private var key: SecretKey? = null
    var created = 0
        private set
    var failCreate = false
    var refuse = false

    override fun existingKey(): SecretKey? = if (isLocked() || refuse) key?.let { newKey() } else key

    override fun createKey(): SecretKey {
        if (failCreate || isLocked()) throw IllegalStateException("Keystore refused")
        return newKey().also {
            key = it
            created++
        }
    }

    override fun deleteKey() {
        key = null
    }

    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
}
