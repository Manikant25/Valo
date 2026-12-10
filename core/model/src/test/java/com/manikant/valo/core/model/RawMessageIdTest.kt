package com.manikant.valo.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

class RawMessageIdTest {

    private val at = Instant.fromEpochMilliseconds(1_767_331_380_000)
    private val body = "Rs.450.00 debited from A/c XX8535 on 02-01-26 to VPA chai.corner@kestrel. Ref 600212345678."

    private fun id(
        sourceType: SourceType = SourceType.SMS,
        sender: String = "VM-KSTRBK-S",
        receivedAt: Instant = at,
        text: String = body,
    ) = RawMessageId.of(sourceType, sender, receivedAt, text)

    @Test
    fun `the same message always gets the same id`() {
        assertEquals(id(), id())
        // Pinned, so a change to the scheme (which would duplicate every stored message) fails here.
        assertEquals("9ed0e78f550165d081395b7d6592a546c92b51f3593f2b7abd6c9b5777345658", id())
    }

    @Test
    fun `each field changes the id`() {
        val base = id()
        assertNotEquals(base, id(sourceType = SourceType.NOTIFICATION))
        assertNotEquals(base, id(sender = "VM-KSTRBK-T"))
        assertNotEquals(base, id(receivedAt = Instant.fromEpochMilliseconds(at.toEpochMilliseconds() + 1)))
        assertNotEquals(base, id(text = "$body "))
    }

    @Test
    fun `text can't move between the sender and the body`() {
        assertNotEquals(id(sender = "AB", text = "C"), id(sender = "A", text = "BC"))
    }

    @Test
    fun `the id is a lowercase SHA-256 hex digest`() {
        assertTrue(Regex("^[0-9a-f]{64}$").matches(id()))
    }

    @Test
    fun `rawMessage fills the id from its fields`() {
        val message = rawMessage(SourceType.QUICK_ADD, "user", "paid 1,200 rent", at)
        assertEquals(RawMessageId.of(SourceType.QUICK_ADD, "user", at, "paid 1,200 rent"), message.id)
        assertEquals("paid 1,200 rent", message.body)
    }
}
