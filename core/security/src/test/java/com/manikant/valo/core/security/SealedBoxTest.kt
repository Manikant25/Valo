package com.manikant.valo.core.security

import com.manikant.valo.core.security.SealedBoxException.Reason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey

class SealedBoxTest {

    private var locked = false
    private val keys = FakeSealingKeyPair()
    private val box = SealedBox(keys) { locked }
    private val record = "Payment of 12.50 to a shop".encodeToByteArray()
    private val purpose = "valo/test/v1".encodeToByteArray()

    private fun reason(block: () -> Unit) = assertThrows(SealedBoxException::class.java) { block() }.reason

    @Test
    fun aSealedRecordOpensAgainAndHidesItsText() {
        val blob = box.seal(record, purpose)
        assertFalse(blob.asList().windowed(record.size).any { it == record.asList() })
        assertArrayEquals(record, box.open(blob, purpose))
    }

    @Test
    fun sealingTheSameRecordTwiceGivesDifferentBlobs() {
        assertFalse(box.seal(record, purpose).contentEquals(box.seal(record, purpose)))
    }

    @Test
    fun sealingWorksWhileLockedButOpeningWaitsForTheUnlock() {
        locked = true
        val blob = box.seal(record, purpose)
        assertEquals(Reason.DEVICE_LOCKED, reason { box.open(blob, purpose) })
        assertEquals("the private key isn't even asked for", 0, keys.privateReads)

        locked = false
        assertArrayEquals(record, box.open(blob, purpose))
    }

    @Test
    fun anotherPurposeATamperedBlobOrGarbageIsUnreadable() {
        val blob = box.seal(record, purpose)
        assertEquals(Reason.UNREADABLE, reason { box.open(blob, "valo/other/v1".encodeToByteArray()) })
        val tampered = blob.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertEquals(Reason.UNREADABLE, reason { box.open(tampered, purpose) })
        assertEquals(Reason.UNREADABLE, reason { box.open(byteArrayOf(1, 0), purpose) })
        assertEquals(Reason.UNREADABLE, reason { box.open(blob.copyOf(40), purpose) })
        assertEquals(Reason.UNREADABLE, reason { box.open(byteArrayOf(9) + blob.copyOfRange(1, blob.size), purpose) })
    }

    @Test
    fun aBlobFromAnotherKeyPairIsUnreadable() {
        box.seal(record, purpose)
        val other = SealedBox(FakeSealingKeyPair()) { false }
        assertEquals(Reason.UNREADABLE, reason { box.open(other.seal(record, purpose), purpose) })
    }

    @Test
    fun deletedKeysCantOpenAnything() {
        val blob = box.seal(record, purpose)
        box.deleteKeys()
        assertEquals(Reason.KEY_MISSING, reason { box.open(blob, purpose) })
    }

    @Test
    fun theMessageNamesOnlyTheReason() {
        assertEquals("Sealed data unavailable: KEY_MISSING", SealedBoxException(Reason.KEY_MISSING).message)
    }
}

/** A software RSA pair standing in for the Keystore one. */
class FakeSealingKeyPair : SealingKeyPair {
    private var pair: KeyPair? = null
    var privateReads = 0
        private set

    override fun publicKey(): PublicKey =
        (pair ?: KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().also { pair = it })
            .public

    override fun privateKey(): PrivateKey? {
        privateReads++
        return pair?.private
    }

    override fun delete() {
        pair = null
    }
}
