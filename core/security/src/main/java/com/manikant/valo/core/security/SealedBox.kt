package com.manikant.valo.core.security

import com.manikant.valo.core.security.SealedBoxException.Reason
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * The key pair a [SealedBox] uses. The public key seals and works while the phone is locked; the
 * private key opens and, on Android 15 and later, only while the phone is unlocked.
 */
interface SealingKeyPair {
    /** The public key, making the pair first when there is none. */
    fun publicKey(): PublicKey

    /** The private key, or `null` when it was never made or has been lost. */
    fun privateKey(): PrivateKey?

    /** Destroys the pair: nothing sealed with it can be opened again. Does nothing when there is none. */
    fun delete()
}

/** Why a [SealedBox] couldn't open a blob. The message never contains any of the sealed data. */
class SealedBoxException(val reason: Reason, cause: Throwable? = null) :
    Exception("Sealed data unavailable: $reason", cause) {

    enum class Reason {
        /** The phone is locked; the blob opens once it is unlocked. */
        DEVICE_LOCKED,

        /** The private key is gone, so the blob can never be opened. */
        KEY_MISSING,

        /** The blob is damaged, from an unknown format, sealed by another key or for another purpose. */
        UNREADABLE,
    }
}

/**
 * Seals small records so that writing them needs nothing from the user but reading them needs an
 * unlocked phone (#192): what background capture receives while the phone is locked waits in a
 * [SealedBox] until the ledger can be opened.
 *
 * Each record gets a fresh AES-256-GCM key in software, which encrypts the record; that key is then
 * encrypted with the pair's RSA public key (OAEP, SHA-256, MGF1 with SHA-1, the Android Keystore's
 * default for MGF1) and the plain copy cleared. Opening asks the Keystore's private key for the
 * record's key, which it refuses while the phone is locked.
 *
 * Blob layout: `[format version][wrapped key length: 2 bytes][wrapped key][IV length][IV][ciphertext + tag]`.
 * [open]'s `associatedData` must match [seal]'s, so a blob made for one purpose can't be read as another.
 */
class SealedBox(private val keys: SealingKeyPair, private val lockState: DeviceLockState) {

    fun seal(record: ByteArray, associatedData: ByteArray): ByteArray {
        val recordKey = KeyGenerator.getInstance(AES).apply { init(AES_KEY_BITS) }.generateKey()
        val keyBytes = recordKey.encoded
        try {
            val rsa = Cipher.getInstance(RSA_OAEP)
            rsa.init(Cipher.ENCRYPT_MODE, keys.publicKey(), OAEP_PARAMS)
            val wrappedKey = rsa.doFinal(keyBytes)
            val gcm = Cipher.getInstance(AES_GCM)
            gcm.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, AES))
            gcm.updateAAD(associatedData)
            val iv = gcm.iv
            val ciphertext = gcm.doFinal(record)
            return ByteBuffer.allocate(HEADER_SIZE + wrappedKey.size + 1 + iv.size + ciphertext.size)
                .put(FORMAT_VERSION)
                .putShort(wrappedKey.size.toShort())
                .put(wrappedKey)
                .put(iv.size.toByte())
                .put(iv)
                .put(ciphertext)
                .array()
        } finally {
            keyBytes.fill(0)
        }
    }

    /** Reverses [seal]; throws [SealedBoxException] when that isn't possible (yet, or ever). */
    fun open(blob: ByteArray, associatedData: ByteArray): ByteArray {
        if (lockState.isDeviceLocked()) unavailable(Reason.DEVICE_LOCKED)
        val parts = parse(blob) ?: unavailable(Reason.UNREADABLE)
        val privateKey = keys.privateKey() ?: unavailable(Reason.KEY_MISSING)
        val keyBytes = try {
            Cipher.getInstance(RSA_OAEP)
                .apply { init(Cipher.DECRYPT_MODE, privateKey, OAEP_PARAMS) }
                .doFinal(parts.wrappedKey)
        } catch (e: GeneralSecurityException) {
            // A Keystore refusal while the phone has just locked is a wait, anything else a bad blob.
            unavailable(if (lockState.isDeviceLocked()) Reason.DEVICE_LOCKED else Reason.UNREADABLE, e)
        }
        return try {
            val gcm = Cipher.getInstance(AES_GCM)
            gcm.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, AES), GCMParameterSpec(TAG_BITS, parts.iv))
            gcm.updateAAD(associatedData)
            gcm.doFinal(parts.ciphertext)
        } catch (e: GeneralSecurityException) {
            unavailable(Reason.UNREADABLE, e)
        } finally {
            keyBytes.fill(0)
        }
    }

    /** Destroys the key pair: every blob it sealed becomes unreadable. */
    fun deleteKeys() = keys.delete()

    private fun unavailable(reason: Reason, cause: Throwable? = null): Nothing = throw SealedBoxException(reason, cause)

    private class Parts(val wrappedKey: ByteArray, val iv: ByteArray, val ciphertext: ByteArray)

    /** The blob's parts, or `null` for an unknown format or a short or damaged blob. */
    private fun parse(blob: ByteArray): Parts? = try {
        require(blob.size >= HEADER_SIZE && blob[0] == FORMAT_VERSION)
        val buffer = ByteBuffer.wrap(blob, 1, blob.size - 1)
        val keyLength = buffer.short.toInt() and UNSIGNED_SHORT
        require(keyLength > 0 && buffer.remaining() >= keyLength + 1)
        val wrappedKey = ByteArray(keyLength).also(buffer::get)
        val ivLength = buffer.get().toInt() and UNSIGNED_BYTE
        require(ivLength > 0 && buffer.remaining() >= ivLength + TAG_BITS / Byte.SIZE_BITS)
        val iv = ByteArray(ivLength).also(buffer::get)
        Parts(wrappedKey, iv, ByteArray(buffer.remaining()).also(buffer::get))
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val AES = "AES"
        const val AES_GCM = "AES/GCM/NoPadding"
        const val RSA_OAEP = "RSA/ECB/OAEPPadding"
        const val AES_KEY_BITS = 256
        const val TAG_BITS = 128
        const val FORMAT_VERSION: Byte = 1

        /** Version byte and the wrapped key's 2-byte length. */
        const val HEADER_SIZE = 3
        const val UNSIGNED_SHORT = 0xFFFF
        const val UNSIGNED_BYTE = 0xFF

        /** SHA-256 for OAEP; SHA-1 for MGF1, which every Keystore RSA key accepts without extra setup. */
        val OAEP_PARAMS = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
    }
}
