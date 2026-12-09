package com.manikant.valo.core.database

import org.junit.Assert.assertEquals
import org.junit.Test

class SqlCipherKeyTest {

    @Test
    fun formatsA256BitKeyAsSqlCipherRawKey() {
        val key = ByteArray(32) { it.toByte() }.also { it[31] = 0xFF.toByte() }
        val expected = "x'000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1eff'"

        val raw = SqlCipherKey.rawKey(key)

        assertEquals(67, raw.size)
        assertEquals(expected, raw.decodeToString())
    }

    @Test
    fun negativeBytesBecomeTwoHexDigits() {
        assertEquals("x'80ff7f'", SqlCipherKey.rawKey(byteArrayOf(-128, -1, 127)).decodeToString())
    }
}
