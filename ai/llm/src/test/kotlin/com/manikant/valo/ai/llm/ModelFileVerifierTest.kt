package com.manikant.valo.ai.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class ModelFileVerifierTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val store = InMemoryVerifiedModelStore()
    private val verifier = ModelFileVerifier(store, Dispatchers.IO)

    /** Over one hashing chunk, so the streamed digest is checked across chunk boundaries. */
    private val content = ByteArray(3 * 1024 * 1024 + 17) { (it * 31 + 7).toByte() }

    private fun model(bytes: ByteArray = content): File = folder.newFile("model.litertlm").apply { writeBytes(bytes) }

    private fun integrityOf(bytes: ByteArray) = ModelIntegrity(sha256 = sha256(bytes), sizeBytes = bytes.size.toLong())

    @Test
    fun `a file with the expected size and hash passes, and is remembered`() = runTest {
        val file = model()

        assertEquals(ModelFileVerifier.Result.Hashed, verifier.verify(file, integrityOf(content)))
        assertEquals(sha256(content), store.read(file.absolutePath)?.sha256)
        assertEquals(ModelFileVerifier.Result.Cached, verifier.verify(file, integrityOf(content)))
    }

    @Test
    fun `a wrong size fails without hashing`() = runTest {
        val file = model(content.copyOf(content.size - 1))

        val error = assertThrows(ModelIntegrityException::class.java) {
            runBlocking { verifier.verify(file, integrityOf(content)) }
        }

        assertEquals(content.size - 1L, error.actualSizeBytes)
        assertNull(error.actualSha256)
    }

    @Test
    fun `same size but other bytes fails with the actual hash`() = runTest {
        val other = content.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        val file = model(other)

        val error = assertThrows(ModelIntegrityException::class.java) {
            runBlocking { verifier.verify(file, integrityOf(content)) }
        }

        assertEquals(sha256(other), error.actualSha256)
        assertNull(store.read(file.absolutePath))
    }

    @Test
    fun `a cached file is not read again until its modification time changes`() = runTest {
        val file = model()
        val expected = integrityOf(content)
        verifier.verify(file, expected)

        // Same size and modification time: taken as unchanged, so even other bytes pass unread.
        val stamp = file.lastModified()
        file.writeBytes(content.copyOf().also { it[0] = (it[0] + 1).toByte() })
        file.setLastModified(stamp)
        assertEquals(ModelFileVerifier.Result.Cached, verifier.verify(file, expected))

        // A new modification time: hashed again, and the change is caught.
        file.setLastModified(stamp + 2_000)
        assertThrows(ModelIntegrityException::class.java) {
            runBlocking { verifier.verify(file, expected) }
        }
    }

    @Test
    fun `a cached result is for one expected hash only`() = runTest {
        val file = model()
        verifier.verify(file, integrityOf(content))

        val other = ModelIntegrity(sha256 = "0".repeat(64), sizeBytes = content.size.toLong())
        assertThrows(ModelIntegrityException::class.java) {
            runBlocking { verifier.verify(file, other) }
        }
    }

    @Test
    fun `the expected hash must be lowercase hex`() {
        assertThrows(IllegalArgumentException::class.java) { ModelIntegrity("ABC", 1) }
        assertThrows(IllegalArgumentException::class.java) { ModelIntegrity("A".repeat(64), 1) }
        assertThrows(IllegalArgumentException::class.java) { ModelIntegrity("a".repeat(64), 0) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
