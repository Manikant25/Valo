package com.manikant.valo.domain.ingest.validation

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.text.Senders
import com.manikant.valo.domain.regions.ActiveRegions
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** How a reading's running balance fits the accepted messages around it for the same account. */
enum class BalanceCheck {
    /** The previous balance and this amount give this balance: amount and balance both check out. */
    CONFIRMED,

    /** The previous balance doesn't lead here, but this balance and the next amount give the next balance. */
    BALANCE_ONLY,

    /** No balance printed, or no other message for the account has one yet. */
    UNCHECKED,

    /** Neither neighbour agrees. A message in between may be missing, or a value was misread. */
    BROKEN,

    /**
     * A neighbour within [BalanceChains.repeatWindow] has the same amount, direction and balance:
     * the same alert posted again (#243 QA-68), which can't have moved the balance. Nothing is
     * wrong with the reading; the ledger merges the two.
     */
    REPEAT,
}

/**
 * Running balances per account, from accepted readings: an account is the sender plus the last
 * four digits (or the sender alone when none are printed). A debit takes its amount off the
 * previous balance, a credit adds it; for a credit card the "balance" is the available limit and
 * moves the same way. Neighbours are found by arrival time, so readings can be added in any order
 * (a backfill reads newest first).
 */
class BalanceChains(
    private val regions: ActiveRegions = ActiveRegions.NONE,
    /** How close a reading with the same amount and balance must be to count as [BalanceCheck.REPEAT]. */
    private val repeatWindow: Duration = 15.minutes,
) {

    private data class Entry(
        val at: Instant,
        val id: String,
        val amount: Money,
        val direction: Direction,
        val balance: Money,
    )

    private val chains = mutableMapOf<String, MutableList<Entry>>()

    fun check(message: RawMessage, extraction: ExtractedTransaction): BalanceCheck {
        val entry = entry(message, extraction) ?: return BalanceCheck.UNCHECKED
        val chain = chains[key(message, extraction)].orEmpty()
        val previous = chain.lastOrNull { it.before(entry) }
        val next = chain.firstOrNull { entry.before(it) }
        return when {
            previous == null && next == null -> BalanceCheck.UNCHECKED
            previous != null && repeats(previous, entry) -> BalanceCheck.REPEAT
            next != null && repeats(entry, next) -> BalanceCheck.REPEAT
            previous != null && follows(previous, entry) -> BalanceCheck.CONFIRMED
            next != null && follows(entry, next) -> BalanceCheck.BALANCE_ONLY
            else -> BalanceCheck.BROKEN
        }
    }

    /** Adds an accepted reading; one without a balance is ignored. */
    fun record(message: RawMessage, extraction: ExtractedTransaction) {
        val entry = entry(message, extraction) ?: return
        val chain = chains.getOrPut(key(message, extraction)) { mutableListOf() }
        if (chain.any { it.id == entry.id }) return
        chain += entry
        chain.sortWith(compareBy<Entry> { it.at }.thenBy { it.id })
    }

    private fun Entry.before(other: Entry): Boolean = at < other.at || (at == other.at && id < other.id)

    /** The same movement told twice: same amount, direction and balance, close together. */
    private fun repeats(earlier: Entry, later: Entry): Boolean =
        earlier.amount == later.amount && earlier.direction == later.direction &&
            earlier.balance == later.balance && later.at - earlier.at <= repeatWindow

    private fun follows(previous: Entry, entry: Entry): Boolean = when (entry.direction) {
        Direction.DEBIT -> previous.balance - entry.amount == entry.balance
        Direction.CREDIT -> previous.balance + entry.amount == entry.balance
    }

    /** `null` without a balance, and for a failed payment, which may not have moved the balance at all. */
    private fun entry(message: RawMessage, extraction: ExtractedTransaction): Entry? =
        extraction.balance?.takeIf { extraction.kind != TxnKind.FAILED && it.currency == extraction.amount.currency }
            ?.let { Entry(message.receivedAt, message.id, extraction.amount, extraction.direction, it) }

    private fun key(message: RawMessage, extraction: ExtractedTransaction): String =
        Senders.key(message.sender, regions) + "|" + (extraction.accountLast4 ?: "-")
}
