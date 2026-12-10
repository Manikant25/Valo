package com.manikant.valo.capture.sms

import com.manikant.valo.core.model.RawMessageId
import com.manikant.valo.core.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** Synthetic messages from fictional senders (evals/generator/world.py). */
class SmsMessagesTest {

    private val body = "Rs.450.00 debited from A/c XX8535 on 02-01-26 to VPA chai.corner@kestrel. Ref 600212345678."
    private val sentAt = 1_767_331_380_000
    private val receivedAt = 1_767_331_383_400

    private fun row(address: String? = "VM-KSTRBK-S", text: String? = body, dateSent: Long = sentAt) =
        SmsRow(id = 7, address = address, body = text, dateMillis = receivedAt, dateSentMillis = dateSent)

    @Test
    fun `maps an inbox row to a raw SMS message`() {
        val message = row().toRawMessage()!!
        assertEquals(SourceType.SMS, message.sourceType)
        assertEquals("VM-KSTRBK-S", message.sender)
        assertEquals(body, message.body)
        assertEquals(Instant.fromEpochMilliseconds(sentAt), message.receivedAt)
        assertEquals(RawMessageId.of(SourceType.SMS, "VM-KSTRBK-S", message.receivedAt, body), message.id)
    }

    @Test
    fun `uses the receive time when the provider stored no sent time`() {
        assertEquals(Instant.fromEpochMilliseconds(receivedAt), row(dateSent = 0).toRawMessage()!!.receivedAt)
    }

    @Test
    fun `drops personal and empty messages`() {
        assertNull(row(address = "+915500000001").toRawMessage())
        assertNull(row(address = "55000 00001").toRawMessage())
        assertNull(row(address = null).toRawMessage())
        assertNull(row(address = " ").toRawMessage())
        assertNull(row(text = null).toRawMessage())
        assertNull(row(text = "  ").toRawMessage())
    }

    @Test
    fun `phone numbers are personal, headers and short codes are not`() {
        listOf("+915500000001", "5500000001", "05500000001", "+91 55000-00001", "(080) 5550 0102").forEach {
            assertTrue(it, isPersonalSender(it))
        }
        listOf("VM-KSTRBK-S", "AD-PAYKIT", "KSTRBK", "56767", "1909").forEach {
            assertFalse(it, isPersonalSender(it))
        }
    }

    @Test
    fun `joins multipart broadcasts like the SMS app stores them`() {
        val parts = listOf(
            SmsPart("VM-KSTRBK-S", body.substring(0, 40), sentAt),
            SmsPart("VM-KSTRBK-S", body.substring(40), sentAt + 1),
        )
        val messages = assembleParts(parts)
        assertEquals(1, messages.size)
        assertEquals(body, messages.single().body)
        assertEquals(Instant.fromEpochMilliseconds(sentAt), messages.single().receivedAt)
    }

    @Test
    fun `a message seen live and later in the inbox gets the same id`() {
        val live = assembleParts(listOf(SmsPart("VM-KSTRBK-S", body, sentAt))).single()
        assertEquals(live.id, row().toRawMessage()!!.id)
    }

    @Test
    fun `a broadcast from a person yields nothing`() {
        assertTrue(assembleParts(listOf(SmsPart("+915500000001", "see you at 7", sentAt))).isEmpty())
    }
}
