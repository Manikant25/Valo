package com.manikant.valo.core.model.fx

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * Where exchange rates come from: a table bundled with a fixture, rates the user typed, or later a
 * downloaded reference-rate file. Pure Kotlin, so the engines can read it on a plain JVM.
 */
fun interface FxRateSource {

    /**
     * The rate to convert an amount of [from] that moved on [on] into [to], or `null` when none is
     * known. `null` is an answer, not a failure: callers leave the amount out and say so; they
     * never treat two currencies as worth the same.
     */
    fun rate(from: Currency, to: Currency, on: LocalDate): FxRate?

    companion object {
        /** Knows no rates: every foreign amount stays unconverted. */
        val NONE: FxRateSource = FxRateSource { _, _, _ -> null }
    }
}

/**
 * Rates stored per day. For a day without a rate of its own (a weekend, a bank holiday) the most
 * recent earlier rate is used, if it is at most [maxAgeDays] old; a rate dated after the day is
 * never used, so converting yesterday's spend never peeks at today's rate. A pair stored only
 * the other way round is inverted exactly. There is no triangulation through a third currency.
 */
class FxRateTable(rates: Iterable<FxRate>, private val maxAgeDays: Int = DEFAULT_MAX_AGE_DAYS) : FxRateSource {

    /** (from, to) → that pair's rates, latest first. */
    private val byPair: Map<Pair<Currency, Currency>, List<FxRate>>

    init {
        require(maxAgeDays >= 0) { "maxAgeDays must not be negative" }
        val all = rates.toList()
        val clashes = all.groupBy { Triple(it.from, it.to, it.date) }.filterValues { it.distinct().size > 1 }
        require(clashes.isEmpty()) { "Two different rates for the same pair and day: ${clashes.keys.first()}" }
        byPair = all.distinct().groupBy { it.from to it.to }
            .mapValues { (_, list) -> list.sortedByDescending { it.date } }
    }

    override fun rate(from: Currency, to: Currency, on: LocalDate): FxRate? {
        val oldest = on.minus(maxAgeDays, DateTimeUnit.DAY)
        val direct = latest(from, to, on, oldest)
        val inverse = latest(to, from, on, oldest)
        return when {
            inverse == null -> direct
            direct == null || inverse.date > direct.date -> inverse.inverse()
            else -> direct
        }
    }

    private fun latest(from: Currency, to: Currency, on: LocalDate, oldest: LocalDate): FxRate? =
        byPair[from to to]?.firstOrNull { it.date <= on }?.takeIf { it.date >= oldest }

    companion object {
        /** A week covers weekends and the longest usual run of bank holidays. */
        const val DEFAULT_MAX_AGE_DAYS = 7
    }
}

/**
 * Converts amounts into one target currency, usually the ledger's home currency. An amount
 * already in the target is returned as it is, with no rate involved. Otherwise the [rates] give
 * the rate for the day the money moved, and [FxRate.convert] rounds it (half to even).
 * When no rate is known the answer is `null`: the caller leaves the amount out and flags it.
 */
class FxConverter(val home: Currency, private val rates: FxRateSource = FxRateSource.NONE) {

    /** [amount] in [home] at [on]'s rate, or `null` when no rate is known. */
    fun toHome(amount: Money, on: LocalDate): Money? = convert(amount, home, on)

    /** [amount] in [to] at [on]'s rate, or `null` when no rate is known. */
    fun convert(amount: Money, to: Currency, on: LocalDate): Money? {
        if (amount.currency == to) return amount
        return rates.rate(amount.currency, to, on)?.let { rate ->
            check(rate.from == amount.currency && rate.to == to) {
                "Asked for ${amount.currency.code}→${to.code}, the rate source answered with $rate"
            }
            rate.convert(amount)
        }
    }
}

/**
 * The rates a ledger converts with. A day the user's own cards billed a currency at takes that
 * rate ([billed], read from their alerts): it is what the money cost. Then a rate the user set for
 * that currency and day ([manual], "Set a rate"), then [reference] rates (downloaded, when the
 * user allowed it), and failing those the nearest earlier billed day, up to a week back.
 */
class LedgerRates(
    val billed: List<FxRate>,
    private val reference: FxRateSource = FxRateSource.NONE,
    val manual: List<FxRate> = emptyList(),
) : FxRateSource {
    private val billedThatDay = FxRateTable(billed, maxAgeDays = 0)
    private val billedBefore = FxRateTable(billed)
    private val manualThatDay = FxRateTable(manual, maxAgeDays = 0)

    override fun rate(from: Currency, to: Currency, on: LocalDate): FxRate? =
        billedThatDay.rate(from, to, on) ?: manualThatDay.rate(from, to, on) ?: reference.rate(from, to, on)
            ?: billedBefore.rate(from, to, on)
}
