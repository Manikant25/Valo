package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.security.SealedBox
import com.manikant.valo.core.security.SealingKeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import kotlin.time.Instant

class SealedCaptureQueueTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var locked = false
    private val keys = SoftwareSealingKeyPair()
    private val box = SealedBox(keys) { locked }
    private val dir: File get() = File(tmp.root, "capture-queue")

    private fun queue(max: Int = SealedCaptureQueue.MAX_MESSAGES) = SealedCaptureQueue({ dir }, box, max)

    private fun message(n: Int, body: String = "Paid 12.50 to Shop $n") = RawMessage(
        id = "id-$n",
        sourceType = SourceType.NOTIFICATION,
        sender = "com.example.bank",
        body = body,
        receivedAt = Instant.fromEpochSeconds(1_780_000_000L + n, 123_456_789),
    )

    private fun files() = dir.listFiles().orEmpty().filter { it.name.endsWith(".msg") }

    @Test
    fun aMessageKeptWhileLockedIsSealedAndOpensAfterTheUnlock() {
        locked = true
        assertTrue(queue().add(message(1)))
        val file = files().single()
        assertFalse("the text isn't on disk in the clear", file.readBytes().decodeToString().contains("Shop 1"))

        assertTrue("nothing can be read while locked", queue().waiting().isEmpty())
        assertTrue("and nothing is lost", file.exists())

        locked = false
        val waiting = queue().waiting()
        assertEquals(listOf(message(1)), waiting.map { it.message })
        queue().remove(waiting.single())
        assertTrue(files().isEmpty())
    }

    @Test
    fun waitingMessagesComeBackOldestFirst() {
        listOf(3, 1, 2).forEach { queue().add(message(it)) }
        assertEquals(listOf("id-1", "id-2", "id-3"), queue().waiting().map { it.message.id })
    }

    @Test
    fun aFullQueueSaysSoAndTheCallerKeepsTheMessage() {
        val queue = queue(max = 2)
        assertTrue(queue.add(message(1)))
        assertTrue(queue.add(message(2)))
        assertFalse(queue.add(message(3)))
        assertEquals(2, files().size)
    }

    @Test
    fun aDamagedMessageOrOneWhoseKeyIsGoneIsDeleted() {
        queue().add(message(1))
        files().single().writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(queue().waiting().isEmpty())
        assertTrue(files().isEmpty())

        queue().add(message(2))
        box.deleteKeys()
        assertTrue(queue().waiting().isEmpty())
        assertTrue(files().isEmpty())
    }

    @Test
    fun aHalfWrittenFileFromACrashIsCleanedUp() {
        queue().add(message(1))
        File(dir, "leftover.msg.tmp").writeBytes(byteArrayOf(9))
        assertEquals(1, queue().waiting().size)
        assertFalse(File(dir, "leftover.msg.tmp").exists())
    }

    @Test
    fun aLongBodyRoundTrips() {
        val long = message(1, body = "x".repeat(100_000))
        assertEquals(long, SealedCaptureQueue.decode(SealedCaptureQueue.encode(long)))
    }

    @Test
    fun aKeystoreFailureMeansTheMessageWaitsInMemory() {
        val broken = SealedCaptureQueue({ dir }, SealedBox(BrokenKeyPair) { false })
        assertFalse(broken.add(message(1)))
        assertTrue(files().isEmpty())
    }

    private object BrokenKeyPair : SealingKeyPair {
        override fun publicKey(): PublicKey = throw IllegalStateException("Keystore unavailable")
        override fun privateKey(): PrivateKey? = null
        override fun delete() = Unit
    }
}

/** A software RSA pair standing in for the Keystore one. */
internal class SoftwareSealingKeyPair : SealingKeyPair {
    private var pair: KeyPair? = null

    override fun publicKey(): PublicKey =
        (pair ?: KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().also { pair = it })
            .public

    override fun privateKey(): PrivateKey? = pair?.private

    override fun delete() {
        pair = null
    }
}
