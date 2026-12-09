package com.manikant.valo.core.database

/**
 * SQLCipher's raw-key form, `x'<64 hex digits>'`, as ASCII bytes.
 *
 * A passphrase in any other form goes through PBKDF2 with hundreds of thousands of iterations on
 * every open, which would eat most of the splash budget. The key is already 256 random bits, so
 * stretching it adds nothing; the raw form uses it as the AES key directly. Built without a
 * String, so no copy of the key ends up in the string pool.
 */
internal object SqlCipherKey {

    private const val HEX_DIGITS = "0123456789abcdef"
    private const val NIBBLE_BITS = 4
    private const val NIBBLE_MASK = 0x0F

    fun rawKey(key: ByteArray): ByteArray {
        val out = ByteArray(key.size * 2 + PREFIX.size + 1)
        PREFIX.copyInto(out)
        key.forEachIndexed { index, byte ->
            val value = byte.toInt()
            out[PREFIX.size + index * 2] = HEX_DIGITS[(value shr NIBBLE_BITS) and NIBBLE_MASK].code.toByte()
            out[PREFIX.size + index * 2 + 1] = HEX_DIGITS[value and NIBBLE_MASK].code.toByte()
        }
        out[out.lastIndex] = '\''.code.toByte()
        return out
    }

    private val PREFIX = byteArrayOf('x'.code.toByte(), '\''.code.toByte())
}
