package com.manikant.valo.core.security

import com.manikant.valo.core.security.DatabaseKeyException.Reason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.SecureRandom

class DatabaseKeyStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val keys = FakeKeyProvider()
    private val file: File get() = File(tmp.root, "database.key.wrapped")

    /** A new instance over the same file and Keystore, as after an app restart. */
    private fun keyStore() = DatabaseKeyStore(FileWrappedKeyStorage { file }, AesGcmKeyWrapper(keys), SecureRandom())

    @Test
    fun firstRunCreatesA256BitKeyAndStoresItWrapped() {
        val passphrase = keyStore().passphrase(createIfMissing = true)

        assertEquals(32, passphrase.size)
        assertTrue(file.exists())
        val blob = file.readBytes()
        assertFalse(blob.asList().windowed(passphrase.size).any { it == passphrase.asList() })
    }

    @Test
    fun laterRunsReadTheSameKeyBack() {
        val first = keyStore().passphrase(createIfMissing = true)
        val again = keyStore().passphrase(createIfMissing = true)
        val withoutCreate = keyStore().passphrase(createIfMissing = false)

        assertArrayEquals(first, again)
        assertArrayEquals(first, withoutCreate)
        assertEquals(1, keys.created)
    }

    @Test
    fun eachInstallGetsADifferentKey() {
        val first = keyStore().passphrase(createIfMissing = true)
        file.delete()
        val second = keyStore().passphrase(createIfMissing = true)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun returnedCopyCanBeClearedWithoutAffectingTheStoredKey() {
        val store = keyStore()
        val first = store.passphrase(createIfMissing = true)
        val expected = first.copyOf()
        first.fill(0)
        assertArrayEquals(expected, store.passphrase(createIfMissing = false))
    }

    @Test
    fun noStoredKeyAndNoCreateFails() {
        val error = assertThrows(DatabaseKeyException::class.java) { keyStore().passphrase(createIfMissing = false) }
        assertEquals(Reason.NO_STORED_KEY, error.reason)
        assertFalse(file.exists())
    }

    @Test
    fun lostKeystoreKeyFailsAndNeverReplacesTheStoredBlob() {
        keyStore().passphrase(createIfMissing = true)
        val blob = file.readBytes()
        keys.loseKey()

        val error = assertThrows(DatabaseKeyException::class.java) { keyStore().passphrase(createIfMissing = true) }

        assertEquals(Reason.WRAPPING_KEY_MISSING, error.reason)
        assertArrayEquals(blob, file.readBytes())
    }

    @Test
    fun damagedBlobFailsAndIsKept() {
        keyStore().passphrase(createIfMissing = true)
        val damaged = file.readBytes().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        file.writeBytes(damaged)

        val error = assertThrows(DatabaseKeyException::class.java) { keyStore().passphrase(createIfMissing = true) }

        assertEquals(Reason.UNREADABLE, error.reason)
        assertArrayEquals(damaged, file.readBytes())
    }

    @Test
    fun exceptionMessageNamesOnlyTheReason() {
        val error = DatabaseKeyException(Reason.UNREADABLE)
        assertEquals("Database key unavailable: UNREADABLE", error.message)
    }

    @Test
    fun eraseDestroysTheKeystoreKeyAndTheBlob() {
        val store = keyStore()
        val before = store.passphrase(createIfMissing = true)
        val blob = file.readBytes()

        store.erase()

        assertFalse(file.exists())
        assertEquals(null, keys.existingKey())
        // Even with the blob put back (a copy that lingered on flash), it can't be unwrapped.
        file.writeBytes(blob)
        val error = assertThrows(DatabaseKeyException::class.java) { keyStore().passphrase(createIfMissing = false) }
        assertEquals(Reason.WRAPPING_KEY_MISSING, error.reason)
        // A later first run makes a new, different key.
        file.delete()
        assertFalse(before.contentEquals(keyStore().passphrase(createIfMissing = true)))
    }

    @Test
    fun eraseWithNothingStoredIsHarmless() {
        keyStore().erase()
        assertFalse(file.exists())
    }
}
