package com.manikant.valo.capture.sms

import com.manikant.valo.core.model.RawMessage
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

class InboxBackfillTest {

    /**
     * An in-memory inbox that pages like the provider query: `date DESC, _id DESC`, keyset
     * `before`, and a lower date bound. Counts queries so early stopping is visible.
     */
    private class FakeInbox(val rows: List<SmsRow>) : SmsInbox {
        var queries = 0

        override fun page(newerThanMillis: Long?, before: InboxKey?, limit: Int): List<SmsRow> {
            queries++
            return rows
                .sortedWith(compareByDescending<SmsRow> { it.dateMillis }.thenByDescending { it.id })
                .filter { newerThanMillis == null || it.dateMillis > newerThanMillis }
                .filter {
                    before == null || it.dateMillis < before.dateMillis ||
                        (it.dateMillis == before.dateMillis && it.id < before.id)
                }
                .take(limit)
        }
    }

    private val minute = 60_000L
    private val start = 1_767_225_600_000

    /** Twelve bank messages a minute apart, ids 1..12; two share a timestamp; one is from a person. */
    private val rows = (1L..12L).map { id ->
        val date = start + (if (id == 6L) 5 else id) * minute
        SmsRow(
            id = id,
            address = if (id == 9L) "+915500000001" else "VM-KSTRBK-S",
            body = "message $id",
            dateMillis = date,
            dateSentMillis = date - 2_000,
        )
    }

    private fun bodies(messages: List<RawMessage>) = messages.map { it.body }

    @Test
    fun `reads every page newest first and skips personal messages`() = runTest {
        val inbox = FakeInbox(rows)
        val messages = inboxBackfill(inbox, newerThan = null, olderThan = null, pageSize = 5).toList()

        assertEquals(
            listOf(12, 11, 10, 8, 7, 6, 5, 4, 3, 2, 1).map { "message $it" },
            bodies(messages),
        )
        assertEquals(3, inbox.queries)
    }

    @Test
    fun `rows sharing a timestamp are neither skipped nor repeated across a page boundary`() = runTest {
        val messages = inboxBackfill(FakeInbox(rows), null, null, pageSize = 7).toList()
        assertEquals(11, messages.map { it.id }.toSet().size)
        assertEquals(11, messages.size)
    }

    @Test
    fun `a collector that stops early stops the reading`() = runTest {
        val inbox = FakeInbox(rows)
        val firstThree = inboxBackfill(inbox, null, null, pageSize = 5).take(3).toList()
        assertEquals(listOf("message 12", "message 11", "message 10"), bodies(firstThree))
        assertEquals(1, inbox.queries)
    }

    @Test
    fun `bounds apply exactly to the received time`() = runTest {
        // receivedAt is the sent time: date - 2 s.
        val newerThan = Instant.fromEpochMilliseconds(start + 3 * minute - 2_000)
        val olderThan = Instant.fromEpochMilliseconds(start + 8 * minute - 2_000)
        val messages = inboxBackfill(FakeInbox(rows), newerThan, olderThan, pageSize = 4).toList()
        assertEquals(listOf(7, 6, 5, 4).map { "message $it" }, bodies(messages))
    }

    @Test
    fun `an empty inbox reads once`() = runTest {
        val inbox = FakeInbox(emptyList())
        assertEquals(emptyList<Any>(), inboxBackfill(inbox, null, null, pageSize = 5).toList())
        assertEquals(1, inbox.queries)
    }
}
