package com.manikant.valo.domain.tools

import com.manikant.valo.core.model.Transaction
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.Payees
import com.manikant.valo.domain.engines.RangeResolver
import com.manikant.valo.domain.engines.RangeSpec
import com.manikant.valo.domain.engines.SpendChannel
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Ranges and filters for one question: named ranges become dates with [ToolLedger.today] (the
 * model never writes a date), and a [ToolFilter] narrows the ledger the engines read.
 */
@Suppress("TooManyFunctions") // Ranges, filters and names: what every tool reads.
internal class ToolScope(private val ledger: ToolLedger) {

    private val snapshot = ledger.snapshot
    private val resolver = RangeResolver(
        FixedClock(ledger.today.atStartOfDayIn(snapshot.zone)),
        snapshot.zone,
        ledger.financialYearStart,
    )

    /** [range] as dates, or null when it can't be worked out (no payday yet, no card with a statement day). */
    fun resolve(range: NamedRange): DateRange? = whole(RangeSpec.Named(range))

    /**
     * [spec] as dates for a look back: a calendar month, quarter or year still running ends today.
     * Null when it can't be worked out, or when it starts after today.
     */
    fun resolve(spec: RangeSpec): DateRange? {
        val whole = whole(spec) ?: return null
        return when {
            spec is RangeSpec.Named -> whole
            whole.start > ledger.today -> null
            else -> DateRange(whole.start, minOf(whole.endInclusive, ledger.today))
        }
    }

    private fun whole(spec: RangeSpec): DateRange? = resolver.resolve(
        spec,
        payday = ledger.payday,
        cards = snapshot.instruments.filter { snapshot.isLiability(it.id) },
        cycles = snapshot.cycles,
    )

    /** The first day the ledger has a transaction on, or null for an empty ledger. */
    val recordsFrom: LocalDate? by lazy { snapshot.transactions.minOfOrNull { snapshot.dateOf(it) } }

    /**
     * [spec] for dues: "this week", "this month" and "this year" run to the end of the period, not
     * to today, because the question is what is still coming; so do calendar periods.
     */
    fun resolveAhead(spec: RangeSpec): DateRange? {
        val range = (spec as? RangeSpec.Named)?.range
        val resolved = if (range == null) whole(spec) else resolve(range)
        return if (range == null || resolved == null) resolved else ahead(range, resolved)
    }

    private fun ahead(range: NamedRange, resolved: DateRange): DateRange {
        val today = ledger.today
        val end = when (range) {
            NamedRange.THIS_WEEK -> today.plus(DAYS_IN_WEEK - 1 - today.dayOfWeek.ordinal, DateTimeUnit.DAY)

            NamedRange.THIS_MONTH -> LocalDate(
                today.year,
                today.month,
                1,
            ).plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)

            NamedRange.THIS_YEAR -> LocalDate(today.year, Month.DECEMBER, LAST_DAY_OF_DECEMBER)

            else -> resolved.endInclusive
        }
        return DateRange(resolved.start, maxOf(end, resolved.endInclusive))
    }

    /** The ledger with only the transactions [filter] keeps; the whole ledger without one. */
    fun filtered(filter: ToolFilter?): LedgerSnapshot = if (filter ==
        null
    ) {
        snapshot
    } else {
        snapshot.copy(transactions = snapshot.transactions.filter { matches(it, filter) })
    }

    /**
     * Whether [txn] passes [filter]. Categories and merchants both say *what* was bought, so a
     * transaction in any listed category or at any listed merchant passes ("car" is fuel or
     * FASTag); instruments, channels and currencies each narrow that further.
     */
    fun matches(txn: Transaction, filter: ToolFilter): Boolean = matchesWhat(txn, filter) &&
        (filter.instruments.isEmpty() || txn.instrumentId in filter.instruments) &&
        (filter.channels.isEmpty() || ToolChannel.of(channelOf(txn)) in filter.channels) &&
        (filter.currencies.isEmpty() || txn.amount.currency.code in filter.currencies)

    private fun matchesWhat(txn: Transaction, filter: ToolFilter): Boolean =
        (filter.categories.isEmpty() && filter.merchants.isEmpty()) ||
            categoryOf(txn) in filter.categories ||
            filter.merchants.any { merchantMatches(txn, it) }

    /** Whether any transaction in the ledger is at [name], as a merchant filter would match it. */
    fun anyAt(name: String): Boolean = snapshot.transactions.any { merchantMatches(it, name) }

    /**
     * The name the user knows the merchant [text] names by: one whose name matches it as a merchant
     * filter would, or only one named exactly [text] when [exact]. `null` when no payment was there.
     */
    fun merchantNamed(text: String, exact: Boolean): String? {
        val wanted = normalize(ledger.merchantAliases[text] ?: text)
        if (wanted.isEmpty()) return null
        return snapshot.transactions.firstNotNullOfOrNull { txn ->
            val known = txn.merchantId?.let(ledger.names::get) ?: Payees.name(txn)
            val candidates = listOfNotNull(txn.merchantId, known, Payees.name(txn)).map(::normalize)
            known.takeIf { candidates.any { it == wanted || (!exact && it.startsWith(wanted)) } }
        }
    }

    fun categoryOf(txn: Transaction): String = SpendEngine(snapshot).categoryOf(txn)

    fun channelOf(txn: Transaction): SpendChannel = SpendChannel.of(snapshot.typeOf(txn))

    /**
     * A merchant name matches the merchant's id, the name the user knows it by, or the printed
     * payee, ignoring case, spaces and punctuation; "Swiggy" also matches "Swiggy Instamart". An id
     * the merchant had before printings joined it with another (a stored chat's filter) reads as
     * its id now.
     */
    private fun merchantMatches(txn: Transaction, name: String): Boolean {
        val wanted = normalize(ledger.merchantAliases[name] ?: name)
        if (wanted.isEmpty()) return false
        val candidates = listOfNotNull(txn.merchantId, txn.merchantId?.let(ledger.names::get), Payees.name(txn))
        return candidates.map(::normalize).any { it == wanted || it.startsWith(wanted) }
    }

    private fun normalize(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }

    private companion object {
        const val DAYS_IN_WEEK = 7
        const val LAST_DAY_OF_DECEMBER = 31
    }
}
