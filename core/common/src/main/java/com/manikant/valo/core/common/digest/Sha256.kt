package com.manikant.valo.core.common.digest

/**
 * SHA-256 (FIPS 180-4) in pure Kotlin. `java.security.MessageDigest` is JVM-only, and the stable
 * ids built on this (raw messages, statement lines) must come out the same on every platform once
 * this module moves to `commonMain`. Inputs are short (a message, a statement line), so speed
 * doesn't matter here.
 */
object Sha256 {

    /** Lowercase hex digest of the UTF-8 bytes of [text]. */
    fun hex(text: String): String = hex(text.encodeToByteArray())

    /** Lowercase hex digest of [bytes]. */
    fun hex(bytes: ByteArray): String = digest(bytes).joinToString("") { byte ->
        val value = byte.toInt() and BYTE_MASK
        "${HEX[value ushr NIBBLE_BITS]}${HEX[value and NIBBLE_MASK]}"
    }

    /** The 32-byte digest of [bytes]. */
    fun digest(bytes: ByteArray): ByteArray {
        val state = INITIAL_STATE.copyOf()
        val padded = pad(bytes)
        val schedule = IntArray(ROUNDS)
        for (blockStart in padded.indices step BLOCK_BYTES) {
            compress(padded, blockStart, schedule, state)
        }
        val out = ByteArray(DIGEST_BYTES)
        state.forEachIndexed { i, word ->
            for (b in 0 until WORD_BYTES) {
                out[i * WORD_BYTES + b] = (word ushr (BITS_PER_BYTE * (WORD_BYTES - 1 - b))).toByte()
            }
        }
        return out
    }

    /** Appends 0x80, zeros, and the message length in bits (big-endian), to a whole number of blocks. */
    private fun pad(bytes: ByteArray): ByteArray {
        val bitLength = bytes.size.toLong() * BITS_PER_BYTE
        val paddedSize = (bytes.size + 1 + LENGTH_BYTES + BLOCK_BYTES - 1) / BLOCK_BYTES * BLOCK_BYTES
        val padded = bytes.copyOf(paddedSize)
        padded[bytes.size] = PAD_START
        for (b in 0 until LENGTH_BYTES) {
            padded[paddedSize - 1 - b] = (bitLength ushr (BITS_PER_BYTE * b)).toByte()
        }
        return padded
    }

    // The shift and rotation amounts and word offsets are the algorithm's own constants (FIPS 180-4 §6.2.2).
    @Suppress("MagicNumber")
    private fun compress(block: ByteArray, start: Int, w: IntArray, state: IntArray) {
        for (t in 0 until BLOCK_WORDS) {
            val i = start + t * WORD_BYTES
            w[t] = ((block[i].toInt() and BYTE_MASK) shl 24) or
                ((block[i + 1].toInt() and BYTE_MASK) shl 16) or
                ((block[i + 2].toInt() and BYTE_MASK) shl 8) or
                (block[i + 3].toInt() and BYTE_MASK)
        }
        for (t in BLOCK_WORDS until ROUNDS) {
            val s0 = w[t - 15].rotateRight(7) xor w[t - 15].rotateRight(18) xor (w[t - 15] ushr 3)
            val s1 = w[t - 2].rotateRight(17) xor w[t - 2].rotateRight(19) xor (w[t - 2] ushr 10)
            w[t] = w[t - 16] + s0 + w[t - 7] + s1
        }
        val v = state.copyOf()
        for (t in 0 until ROUNDS) {
            val (a, b, c, d) = v
            val e = v[4]
            val f = v[5]
            val g = v[6]
            val h = v[7]
            val sum1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
            val choose = (e and f) xor (e.inv() and g)
            val temp1 = h + sum1 + choose + ROUND_CONSTANTS[t] + w[t]
            val sum0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
            val majority = (a and b) xor (a and c) xor (b and c)
            v[7] = g
            v[6] = f
            v[5] = e
            v[4] = d + temp1
            v[3] = c
            v[2] = b
            v[1] = a
            v[0] = temp1 + sum0 + majority
        }
        for (i in state.indices) state[i] += v[i]
    }

    private const val BLOCK_BYTES = 64
    private const val BLOCK_WORDS = 16
    private const val DIGEST_BYTES = 32
    private const val LENGTH_BYTES = 8
    private const val WORD_BYTES = 4
    private const val BITS_PER_BYTE = 8
    private const val ROUNDS = 64
    private const val BYTE_MASK = 0xFF
    private const val NIBBLE_BITS = 4
    private const val NIBBLE_MASK = 0x0F
    private const val PAD_START: Byte = 0x80.toByte()
    private const val HEX = "0123456789abcdef"

    /** First 32 bits of the fractional parts of the square roots of the first 8 primes. */
    private val INITIAL_STATE = longArrayOf(
        0x6a09e667,
        0xbb67ae85,
        0x3c6ef372,
        0xa54ff53a,
        0x510e527f,
        0x9b05688c,
        0x1f83d9ab,
        0x5be0cd19,
    ).map { it.toInt() }.toIntArray()

    /** First 32 bits of the fractional parts of the cube roots of the first 64 primes. */
    private val ROUND_CONSTANTS = longArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
    ).map { it.toInt() }.toIntArray()
}
