package com.manikant.valo.core.security.archive

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.text.Normalizer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Argon2id (RFC 9106, version 1.3) settings, as a sealed archive's header records them, so a file
 * is always opened with the settings it was made with, whatever the app's defaults are by then.
 */
data class Argon2idParams(val memoryKiB: Int, val iterations: Int, val parallelism: Int) {

    /** Whether a header's settings are sane enough to run: a crafted file must not exhaust memory. */
    internal val withinLimits: Boolean
        get() = memoryKiB in MIN_MEMORY_KIB..MAX_MEMORY_KIB &&
            iterations in 1..MAX_ITERATIONS &&
            parallelism in 1..MAX_PARALLELISM

    companion object {
        /**
         * 64 MiB, 3 passes, 1 lane: RFC 9106's second recommended setting with one lane, well above
         * OWASP's minimum (19 MiB, 2 passes). One lane because libsodium, the likely iPhone side
         * (S7), only computes one, and Bouncy Castle computes lanes one after another anyway.
         * About 0.1 s on a laptop JVM; a phone takes several times that, once per backup or restore.
         */
        val DEFAULT = Argon2idParams(memoryKiB = 64 * 1024, iterations = 3, parallelism = 1)

        private const val MIN_MEMORY_KIB = 8
        private const val MAX_MEMORY_KIB = 512 * 1024
        private const val MAX_ITERATIONS = 32
        private const val MAX_PARALLELISM = 8
    }
}

/**
 * Turns a passphrase into the archive's two keys: Argon2id over the passphrase (Unicode NFC, then
 * UTF-8, so the same words typed on another phone or platform give the same bytes), then
 * HKDF-SHA256 (RFC 5869) splits the result into an encryption key and a header-check key.
 */
internal object PassphraseKdf {

    const val KEY_BYTES = 32

    private val ENCRYPTION_INFO = "valo-archive/v1/encrypt".encodeToByteArray()
    private val HEADER_INFO = "valo-archive/v1/header".encodeToByteArray()
    private const val HMAC = "HmacSHA256"

    class Keys(val encryption: ByteArray, val headerMac: ByteArray) {
        fun clear() {
            encryption.fill(0)
            headerMac.fill(0)
        }
    }

    fun derive(passphrase: CharArray, salt: ByteArray, params: Argon2idParams): Keys {
        val master = argon2id(passphrase, salt, params)
        return try {
            val prk = hmac(ByteArray(KEY_BYTES), master)
            try {
                Keys(encryption = expand(prk, ENCRYPTION_INFO), headerMac = expand(prk, HEADER_INFO))
            } finally {
                prk.fill(0)
            }
        } finally {
            master.fill(0)
        }
    }

    private fun argon2id(passphrase: CharArray, salt: ByteArray, params: Argon2idParams): ByteArray {
        val normalized = Normalizer.normalize(java.nio.CharBuffer.wrap(passphrase), Normalizer.Form.NFC)
        val password = normalized.encodeToByteArray()
        return try {
            val generator = Argon2BytesGenerator()
            generator.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(salt)
                    .withMemoryAsKB(params.memoryKiB)
                    .withIterations(params.iterations)
                    .withParallelism(params.parallelism)
                    .build(),
            )
            ByteArray(KEY_BYTES).also { generator.generateBytes(password, it) }
        } finally {
            password.fill(0)
        }
    }

    /** HKDF-Expand for one block: every key here is exactly one SHA-256 output long. */
    private fun expand(prk: ByteArray, info: ByteArray): ByteArray = hmac(prk, info + byteArrayOf(1))

    fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance(HMAC).run {
        init(SecretKeySpec(key, HMAC))
        doFinal(data)
    }
}
