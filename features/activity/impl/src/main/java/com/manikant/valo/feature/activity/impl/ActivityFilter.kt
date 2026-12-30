package com.manikant.valo.feature.activity.impl

import androidx.compose.runtime.Immutable
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import java.math.BigDecimal

// A-01's search and filters (APP_SPEC §8.2), over the rows in memory: the ledger is already read
// whole for every rebuild, and the names the resolver settled on live only in memory, so a
// database query couldn't search them. Filtering 10k rows is a few milliseconds off the main thread.

/** Which days the list covers, counted back from today. */
internal enum class ActivityPeriod { ALL, THIS_MONTH, LAST_MONTH, LAST_90_DAYS, THIS_YEAR }

/** Which way the money moved, as the amount's colour says; or left out by the user. */
internal enum class ActivityFlow { SPENT, RECEIVED, NOT_COUNTED, EXCLUDED }

/** What the user searched for and filtered by; the default shows everything. */
@Immutable
internal data class ActivityFilter(
    val query: String = "",
    val period: ActivityPeriod = ActivityPeriod.ALL,
    /** Category ids; [UNCATEGORISED] for rows without one. Empty: every category. */
    val categoryIds: Set<String> = emptySet(),
    val instrumentIds: Set<String> = emptySet(),
    val flows: Set<ActivityFlow> = emptySet(),
    /** Currency codes. */
    val currencies: Set<String> = emptySet(),
    /** Whole units of the home currency (or of the amount's own currency when it has no rate). */
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
) {
    /** How many filters (not the search) narrow the list. */
    val activeFilters: Int
        get() = listOf(
            period != ActivityPeriod.ALL,
            categoryIds.isNotEmpty(),
            instrumentIds.isNotEmpty(),
            flows.isNotEmpty(),
            currencies.isNotEmpty(),
            minAmount != null || maxAmount != null,
        ).count { it }

    val isDefault: Boolean get() = query.isBlank() && activeFilters == 0

    companion object {
        const val UNCATEGORISED = "_none"
    }
}

/** An option a filter offers, with how many transactions have it. */
@Immutable
internal data class FacetOption(val id: String, val count: Int)

/** An account or card the list's transactions were paid with. */
@Immutable
internal data class InstrumentOption(
    val id: String,
    val label: String,
    val channel: MoneyChannel?,
    val last4: String?,
    val count: Int,
)

/** What the filters can offer: only what the ledger has, most used first. */
@Immutable
internal data class ActivityFacets(
    val categories: List<FacetOption> = emptyList(),
    val instruments: List<InstrumentOption> = emptyList(),
    val currencies: List<FacetOption> = emptyList(),
    /** Categories the user made by tagging payees ("gym"), most used first: offered again when tagging. */
    val userCategories: List<String> = emptyList(),
)

/** The sticky line over the list: how many transactions match and what they add up to. */
@Immutable
internal data class ActivitySummary(
    val count: Int,
    /** Counted spending in the home currency; amounts with no rate are left out. */
    val spent: Money,
    val received: Money,
)

internal val ActivityRow.categoryKey: String get() = categoryId ?: ActivityFilter.UNCATEGORISED

internal val ActivityRow.flow: ActivityFlow
    get() = if (excluded) {
        ActivityFlow.EXCLUDED
    } else {
        when (amountKind) {
            AmountKind.Transfer, AmountKind.Neutral -> ActivityFlow.NOT_COUNTED
            AmountKind.Credit -> ActivityFlow.RECEIVED
            AmountKind.Debit -> ActivityFlow.SPENT
        }
    }

/** The rows [filter] keeps, in their order; [today] anchors the period. */
internal fun List<ActivityRow>.filtered(filter: ActivityFilter, today: LocalDate): List<ActivityRow> {
    if (filter.isDefault) return this
    val from = filter.period.start(today)
    // Last month ends where this month starts; every other period runs to today.
    val until = if (filter.period == ActivityPeriod.LAST_MONTH) today.firstOfMonth() else null
    val search = ActivitySearch.of(filter.query)
    return filter { row ->
        (from == null || row.date >= from) &&
            (until == null || row.date < until) &&
            filter.keepsFacets(row) &&
            row.inAmountRange(filter.minAmount, filter.maxAmount) &&
            (search == null || search.matches(row))
    }
}

/** The category, account, type and currency filters; an empty one keeps every row. */
private fun ActivityFilter.keepsFacets(row: ActivityRow): Boolean = categoryIds.keeps(row.categoryKey) &&
    instrumentIds.keeps(row.instrumentId) &&
    flows.keeps(row.flow) &&
    currencies.keeps(row.amount.currency.code)

private fun <T> Set<T>.keeps(value: T?): Boolean = isEmpty() || value in this

private fun LocalDate.firstOfMonth() = LocalDate(year, month, 1)

private fun ActivityPeriod.start(today: LocalDate): LocalDate? = when (this) {
    ActivityPeriod.ALL -> null
    ActivityPeriod.THIS_MONTH -> today.firstOfMonth()
    ActivityPeriod.LAST_MONTH -> today.firstOfMonth().minus(DatePeriod(months = 1))
    ActivityPeriod.LAST_90_DAYS -> today.minus(DatePeriod(days = DAYS_90 - 1))
    ActivityPeriod.THIS_YEAR -> LocalDate(today.year, 1, 1)
}

private fun ActivityRow.inAmountRange(min: Long?, max: Long?): Boolean {
    if (min == null && max == null) return true
    val value = (homeAmount ?: amount).majorValue()
    return (min == null || value >= BigDecimal.valueOf(min)) && (max == null || value <= BigDecimal.valueOf(max))
}

private fun Money.majorValue(): BigDecimal = BigDecimal.valueOf(minor).movePointLeft(currency.minorDigits).abs()

/**
 * A search: every word must be found in the row's name, note, category, account or kind, and a
 * number also matches an amount equal to it ("450", "1,299.50", "₹450").
 */
private class ActivitySearch(private val words: List<String>, private val number: BigDecimal?) {

    fun matches(row: ActivityRow): Boolean {
        if (number != null && (
                row.amount.majorValue().compareTo(number) == 0 ||
                    row.homeAmount?.majorValue()?.compareTo(number) == 0
                )
        ) {
            return true
        }
        val text = row.searchText
        return words.all { it in text }
    }

    companion object {
        fun of(query: String): ActivitySearch? {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return null
            val number = trimmed.replace(AMOUNT_NOISE, "").takeIf { NUMBER.matches(it) }?.toBigDecimalOrNull()
            return ActivitySearch(normalise(trimmed).split(' ').filter { it.isNotEmpty() }, number)
        }
    }
}

/** Lower case, separators as spaces, so "food_delivery" and "Food delivery" match "food deliv". */
internal fun normalise(text: String): String = text.lowercase().replace(SEPARATORS, " ").trim()

private val SEPARATORS = Regex("[_\\-/·•]+|\\s+")
private val AMOUNT_NOISE = Regex("[,\\s]|^[^0-9.]+")
private val NUMBER = Regex("^[0-9]+(\\.[0-9]+)?$")
private const val DAYS_90 = 90

/** Facets and the summary of [rows], for the filters and the sticky line. */
internal fun facetsOf(rows: List<ActivityRow>): ActivityFacets = ActivityFacets(
    categories = rows.groupingBy { it.categoryKey }.eachCount().toOptions(),
    instruments = rows.filter { it.instrumentId != null }
        .groupBy { it.instrumentId!! }
        .map { (id, list) ->
            val first = list.first()
            InstrumentOption(id, first.instrumentLabel ?: id, first.channel, first.last4, list.size)
        }
        .sortedByDescending { it.count },
    currencies = rows.groupingBy { it.amount.currency.code }.eachCount().toOptions(),
    userCategories = rows.mapNotNull { row -> row.categoryId?.takeIf(Categories::isUser) }
        .groupingBy { it }.eachCount().toOptions().map { it.id },
)

private fun Map<String, Int>.toOptions() = map { (id, count) ->
    FacetOption(id, count)
}.sortedWith(compareByDescending<FacetOption> { it.count }.thenBy { it.id })

internal fun summaryOf(rows: List<ActivityRow>, home: Currency): ActivitySummary {
    fun total(flow: ActivityFlow) = rows.asSequence()
        .filter { it.flow == flow }
        .mapNotNull { row -> if (row.amount.currency == home) row.amount else row.homeAmount }
        .fold(Money.zero(home)) { sum, amount -> sum + amount }
    return ActivitySummary(rows.size, total(ActivityFlow.SPENT), total(ActivityFlow.RECEIVED))
}
