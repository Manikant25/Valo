package com.manikant.valo.capture.sms

import com.manikant.valo.core.model.RawMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Instant

/** A row position for keyset paging: rows strictly before it, in `date DESC, _id DESC` order. */
internal data class InboxKey(val dateMillis: Long, val id: Long)

/** The SMS inbox, read one page at a time, newest first. */
internal interface SmsInbox {
    /**
     * Up to [limit] rows ordered by `date DESC, _id DESC`, received after [newerThanMillis] (when
     * set) and before [before] (when set). Empty without permission.
     */
    fun page(newerThanMillis: Long?, before: InboxKey?, limit: Int): List<SmsRow>
}

/**
 * The inbox from newest to oldest, one page per query, so no cursor stays open while the collector
 * works and a collector that stops early stops the reading too.
 *
 * Bounds apply to [RawMessage.receivedAt] (the service-centre time) exactly. The provider pages on
 * its own receive time, which can differ by delivery delay or clock skew, so the query is widened
 * by [BOUND_SLACK_MILLIS] and the exact bounds are applied to each message.
 */
internal fun inboxBackfill(
    inbox: SmsInbox,
    newerThan: Instant?,
    olderThan: Instant?,
    pageSize: Int,
): Flow<RawMessage> = flow {
    val newerThanMillis = newerThan?.let { it.toEpochMilliseconds() - BOUND_SLACK_MILLIS }
    var key = olderThan?.let { InboxKey(it.toEpochMilliseconds() + BOUND_SLACK_MILLIS, Long.MAX_VALUE) }
    do {
        val page = inbox.page(newerThanMillis, key, pageSize)
        page.mapNotNull { it.toRawMessage() }
            .filter {
                (newerThan == null || it.receivedAt > newerThan) &&
                    (olderThan == null || it.receivedAt < olderThan)
            }
            .forEach { emit(it) }
        key = page.lastOrNull()?.let { InboxKey(it.dateMillis, it.id) }
    } while (page.size == pageSize)
}

/** A day: far more than any delivery delay or phone clock error, and cheap to over-read. */
internal const val BOUND_SLACK_MILLIS = 24L * 60 * 60 * 1000
