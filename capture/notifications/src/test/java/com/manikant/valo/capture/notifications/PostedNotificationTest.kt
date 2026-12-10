package com.manikant.valo.capture.notifications

import com.manikant.valo.core.model.RawMessageId
import com.manikant.valo.core.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

/** Synthetic alerts from a fictional bank app. */
class PostedNotificationTest {

    private fun posted(
        title: String? = "Kestrel Bank",
        text: String? = "₹450 debited from A/c ••8535",
        bigText: String? = null,
        lines: List<String> = emptyList(),
        whenMillis: Long = 1_767_331_380_000,
        postTimeMillis: Long = 1_767_331_381_250,
        isSummaryOrOngoing: Boolean = false,
    ) = PostedNotification(
        packageName = "com.example.kestrelbank",
        title = title,
        text = text,
        bigText = bigText,
        lines = lines,
        whenMillis = whenMillis,
        postTimeMillis = postTimeMillis,
        isSummaryOrOngoing = isSummaryOrOngoing,
    )

    @Test
    fun `title and text become the body, the package the sender`() {
        val message = posted().toRawMessage()!!
        assertEquals(SourceType.NOTIFICATION, message.sourceType)
        assertEquals("com.example.kestrelbank", message.sender)
        assertEquals("Kestrel Bank\n₹450 debited from A/c ••8535", message.body)
        assertEquals(Instant.fromEpochMilliseconds(1_767_331_380_000), message.receivedAt)
        assertEquals(
            RawMessageId.of(SourceType.NOTIFICATION, message.sender, message.receivedAt, message.body),
            message.id,
        )
    }

    @Test
    fun `prefers the expanded text, then inbox lines, over the short text`() {
        val full = "₹450 debited from A/c ••8535 to chai.corner@kestrel. UPI Ref 600212345678."
        assertEquals("Kestrel Bank\n$full", posted(bigText = full).toRawMessage()!!.body)
        assertEquals(
            "Kestrel Bank\nline one\nline two",
            posted(lines = listOf("line one", " ", "line two")).toRawMessage()!!.body,
        )
    }

    @Test
    fun `a repost with the same event time keeps the same id`() {
        assertEquals(
            posted(postTimeMillis = 1).toRawMessage()!!.id,
            posted(postTimeMillis = 2).toRawMessage()!!.id,
        )
    }

    @Test
    fun `falls back to the post time when the app set no event time`() {
        assertEquals(
            Instant.fromEpochMilliseconds(1_767_331_381_250),
            posted(whenMillis = 0).toRawMessage()!!.receivedAt,
        )
    }

    @Test
    fun `skips summaries, ongoing notifications and ones without text`() {
        assertNull(posted(isSummaryOrOngoing = true).toRawMessage())
        assertNull(posted(text = null).toRawMessage())
        assertNull(posted(text = "  ").toRawMessage())
    }

    @Test
    fun `a notification without a title still has a body`() {
        assertEquals("₹450 debited from A/c ••8535", posted(title = null).toRawMessage()!!.body)
    }
}
