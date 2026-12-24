package com.manikant.valo.core.security

import com.manikant.valo.core.security.DatabaseKeyException.Reason
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts a small secret with AES-256-GCM under the [keyProvider]'s key, for storing on disk.
 *
 * Blob layout: `[format version][IV length][IV][ciphertext + 16-byte tag]`. The IV is chosen by
 * the cipher (the Android Keystore insists on that), and [associatedData] binds the blob to its
 * purpose, so a blob made for one secret can't be passed off as another.
 */
class AesGcmKeyWrapper(private val keyProvider: WrappingKeyProvider) {

    /** Wraps [secret] under a freshly created key, replacing any previous one. */
    fun wrapWithNewKey(secret: ByteArray, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.createKey())
        cipher.updateAAD(associatedData)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(secret)
        return byteArrayOf(FORMAT_VERSION, iv.size.toByte()) + iv + ciphertext
    }

    /** Destroys the wrapping key: every blob it made becomes unreadable. */
    fun deleteKey() = keyProvider.deleteKey()

    /** Reverses [wrapWithNewKey]; throws [DatabaseKeyException] when that isn't possible. */
    fun unwrap(blob: ByteArray, associatedData: ByteArray): ByteArray {
        val key = keyProvider.existingKey() ?: throw DatabaseKeyException(Reason.WRAPPING_KEY_MISSING)
        val ivLength = ivLengthOf(blob) ?: throw DatabaseKeyException(Reason.UNREADABLE)
        return decrypt(key, blob, ivLength, associatedData)
    }

    private fun decrypt(key: SecretKey, blob: ByteArray, ivLength: Int, associatedData: ByteArray): ByteArray {
        val iv = blob.copyOfRange(HEADER_SIZE, HEADER_SIZE + ivLength)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(associatedData)
            cipher.doFinal(blob, HEADER_SIZE + ivLength, blob.size - HEADER_SIZE - ivLength)
        } catch (e: GeneralSecurityException) {
            // Wrong key, tampered blob or wrong purpose: GCM can't tell these apart, by design.
            throw DatabaseKeyException(Reason.UNREADABLE, e)
        }
    }

    /** The IV length from a well-formed header, or `null` for an unknown format or a short blob. */
    private fun ivLengthOf(blob: ByteArray): Int? {
        if (blob.size < HEADER_SIZE || blob[0] != FORMAT_VERSION) return null
        val ivLength = blob[1].toUByte().toInt()
        return ivLength.takeIf { it > 0 && blob.size >= HEADER_SIZE + it + TAG_BYTES }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT_VERSION: Byte = 1
        const val HEADER_SIZE = 2
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / Byte.SIZE_BITS
    }
}
