package com.manikant.valo.core.model.fx

import com.manikant.valo.core.common.money.Currency
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * Published reference rates, all from one base currency (the euro, as the ECB publishes them):
 * `1 EUR = x USD`, `1 EUR = y INR` for each working day. Any other pair goes through the base on
 * one day that has both: `1 USD = y ÷ x INR`, still an exact fraction. For a day without rates (a
 * weekend, a holiday) the latest earlier day is used, up to [maxAgeDays] back; never a later one.
 */
class ReferenceRates(rates: Iterable<FxRate>, private val maxAgeDays: Int = FxRateTable.DEFAULT_MAX_AGE_DAYS) :
    FxRateSource {

    /** Day → currency → the base's rate into it. */
    private val byDay: Map<LocalDate, Map<Currency, FxRate>>
    private val days: List<LocalDate>

    /** The currency every stored rate is from, or `null` when there are none. */
    val base: Currency?

    init {
        val all = rates.toList()
        base = all.firstOrNull()?.from
        require(all.all { it.from == base }) { "Reference rates must share one base currency" }
        byDay = all.groupBy { it.date }.mapValues { (_, list) -> list.associateBy { it.to } }
        days = byDay.keys.sortedDescending()
    }

    /** The latest day with rates, or `null` when there are none. */
    val latestDay: LocalDate? get() = days.firstOrNull()

    override fun rate(from: Currency, to: Currency, on: LocalDate): FxRate? {
        val base = base ?: return null
        val oldest = on.minus(maxAgeDays, DateTimeUnit.DAY)
        return days.firstOrNull { it <= on && it >= oldest && known(it, from, base) && known(it, to, base) }
            ?.let { day -> through(base, from, to, byDay.getValue(day)) }
    }

    /** [from] → [to] from one day's [rates] out of [base]; both currencies are in them or are [base]. */
    private fun through(base: Currency, from: Currency, to: Currency, rates: Map<Currency, FxRate>): FxRate? {
        val toRate = rates[to]
        val fromRate = rates[from]
        return when {
            from == base -> toRate

            to == base -> fromRate?.inverse()

            toRate == null || fromRate == null -> null

            // 1 from = (base→to) ÷ (base→from) of to.
            else -> FxRate.of(
                from,
                to,
                toRate.date,
                Exact.multiply(toRate.numerator, fromRate.denominator),
                Exact.multiply(toRate.denominator, fromRate.numerator),
            )
        }
    }

    private fun known(day: LocalDate, currency: Currency, base: Currency) =
        currency == base || byDay.getValue(day).containsKey(currency)

    companion object {
        /**
         * The ECB's reference-rate file (`eurofxref-daily.xml`, `eurofxref-hist-90d.xml`): one
         * `<Cube time="…">` per day holding `<Cube currency="USD" rate="1.0695"/>` per currency.
         * Rates for codes this app doesn't know, and malformed entries, are skipped; a file with
         * no readable rate gives an empty list.
         */
        fun parseEcb(xml: String): List<FxRate> {
            val euro = Currency.EUR
            return DAY.findAll(xml).flatMap { day ->
                val date =
                    runCatching { LocalDate.parse(day.groupValues[1]) }.getOrNull() ?: return@flatMap emptySequence()
                RATE.findAll(day.groupValues[2]).mapNotNull { rate ->
                    val currency = Currency.forCode(rate.groupValues[1])?.takeIf { it != euro }
                    currency?.let { runCatching { FxRate.parse(euro, it, date, rate.groupValues[2]) }.getOrNull() }
                }
            }.toList()
        }

        /** A day's rates are self-closing cubes, so the first `</Cube>` after its opening ends it. */
        private val DAY =
            Regex("""<Cube\s+time=["'](\d{4}-\d{2}-\d{2})["']\s*>(.*?)</Cube>""", RegexOption.DOT_MATCHES_ALL)
        private val RATE = Regex("""<Cube\s+currency=["']([A-Z]{3})["']\s+rate=["']([0-9]+(?:\.[0-9]+)?)["']\s*/>""")
    }
}
