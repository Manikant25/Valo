package com.manikant.valo.core.common.digest

import io.kotest.property.Arb
import io.kotest.property.arbitrary.byte
import io.kotest.property.arbitrary.byteArray
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

class Sha256Test {

    @Test
    fun `matches the FIPS 180-4 test vectors`() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc"))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
        )
    }

    @Test
    fun `hashes the UTF-8 bytes of non-ASCII text`() {
        val text = "₹1,23,456.78 दिए"
        assertEquals(jdk(text.encodeToByteArray()), Sha256.hex(text))
    }

    @Test
    fun `agrees with the JDK for every length across block boundaries`() {
        for (length in 0..200) {
            val bytes = ByteArray(length) { (it * 31 + length).toByte() }
            assertEquals("length $length", jdk(bytes), Sha256.hex(bytes))
        }
    }

    @Test
    fun `agrees with the JDK on random input`() {
        runBlocking {
            checkAll(500, Arb.byteArray(Arb.int(0..2_000), Arb.byte())) { bytes ->
                assertEquals(jdk(bytes), Sha256.hex(bytes))
            }
        }
    }

    private fun jdk(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
