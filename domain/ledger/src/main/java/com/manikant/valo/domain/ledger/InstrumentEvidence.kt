package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.regions.ActiveRegions
import kotlin.time.Instant

/**
 * Why the registry believes an instrument exists: what the confirm-and-label screen shows next
 * to each unconfirmed instrument ("seen in 42 messages from KSTRBK since 2 Jan").
 */
data class InstrumentEvidence(
    val instrument: Instrument,
    val messageCount: Int,
    val firstSeen: Instant?,
    val lastSeen: Instant?,
    /** SMS sender codes or notifying apps that mentioned it, sorted. */
    val senders: List<String>,
)

internal class EvidenceLog(private val regions: ActiveRegions) {

    private class Entry(var count: Int, var first: Instant, var last: Instant, val senders: MutableSet<String>)

    private val entries = mutableMapOf<String, Entry>()
    private val seenMessages = mutableSetOf<Pair<String, String>>()

    fun record(instrumentId: String, message: RawMessage) {
        if (!seenMessages.add(instrumentId to message.id)) return
        val sender = regions.senderCode(message.sender) ?: message.sender
        val entry = entries.getOrPut(instrumentId) { Entry(0, message.receivedAt, message.receivedAt, sortedSetOf()) }
        entry.count += 1
        entry.first = minOf(entry.first, message.receivedAt)
        entry.last = maxOf(entry.last, message.receivedAt)
        entry.senders += sender
    }

    fun of(instrument: Instrument): InstrumentEvidence {
        val entry = entries[instrument.id]
        return InstrumentEvidence(
            instrument = instrument,
            messageCount = entry?.count ?: 0,
            firstSeen = entry?.first,
            lastSeen = entry?.last,
            senders = entry?.senders?.toList().orEmpty(),
        )
    }
}
