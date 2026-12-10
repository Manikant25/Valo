package com.manikant.valo.core.security

import com.manikant.valo.core.security.DatabaseKeyException.Reason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class AesGcmKeyWrapperTest {

    private val keys = FakeKeyProvider()
    private val wrapper = AesGcmKeyWrapper(keys)
    private val secret = ByteArray(32) { (it * 7 + 3).toByte() }
    private val purpose = "test/purpose".encodeToByteArray()

    @Test
    fun wrapThenUnwrapReturnsTheSecret() {
        val blob = wrapper.wrapWithNewKey(secret, purpose)
        assertArrayEquals(secret, wrapper.unwrap(blob, purpose))
    }

    @Test
    fun blobHoldsNoPlaintextAndHasAHeaderIvAndTag() {
        val blob = wrapper.wrapWithNewKey(secret, purpose)
        assertEquals(1.toByte(), blob[0])
        val ivLength = blob[1].toInt()
        assertEquals(2 + ivLength + secret.size + 16, blob.size)
        assertFalse(blob.asList().windowed(secret.size).any { it == secret.asList() })
    }

    @Test
    fun everyWrapUsesAFreshIv() {
        val ivs = List(20) { wrapper.wrapWithNewKey(secret, purpose).let { it.copyOfRange(2, 2 + it[1]).asList() } }
        assertEquals(ivs.size, ivs.toSet().size)
    }

    @Test
    fun anyChangedByteIsDetected() {
        val blob = wrapper.wrapWithNewKey(secret, purpose)
        for (index in blob.indices) {
            val tampered = blob.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            val error = assertThrows(DatabaseKeyException::class.java) { wrapper.unwrap(tampered, purpose) }
            assertEquals("byte $index", Reason.UNREADABLE, error.reason)
        }
    }

    @Test
    fun truncatedOrEmptyBlobIsUnreadable() {
        val blob = wrapper.wrapWithNewKey(secret, purpose)
        for (length in listOf(0, 1, 2, 13, blob.size - 1)) {
            val error = assertThrows(DatabaseKeyException::class.java) { wrapper.unwrap(blob.copyOf(length), purpose) }
            assertEquals("length $length", Reason.UNREADABLE, error.reason)
        }
    }

    @Test
    fun blobForAnotherPurposeIsRejected() {
        val blob = wrapper.wrapWithNewKey(secret, purpose)
        val error = assertThrows(DatabaseKeyException::class.java) {
            wrapper.unwrap(blob, "other/purpose".encodeToByteArray())
        }
        assertEquals(Reason.UNREADABLE, error.reason)
    }

    @Test
    fun blobFromAnotherKeyIsRejected() {
        val blob = wrapper.wrapWithNewKey(secret, purpose)
        keys.createKey()
        val error = assertThrows(DatabaseKeyException::class.java) { wrapper.unwrap(blob, purpose) }
        assertEquals(Reason.UNREADABLE, error.reason)
    }

    @Test
    fun missingWrappingKeyIsReportedAsSuch() {
        val blob = wrapper.wrapWithNewKey(secret, purpose)
        keys.loseKey()
        val error = assertThrows(DatabaseKeyException::class.java) { wrapper.unwrap(blob, purpose) }
        assertEquals(Reason.WRAPPING_KEY_MISSING, error.reason)
    }
}
