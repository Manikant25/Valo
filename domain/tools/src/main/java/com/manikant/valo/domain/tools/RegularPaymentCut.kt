package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.domain.engines.Cadence
import com.manikant.valo.domain.engines.CutSimulator
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.RecurringEngine
import com.manikant.valo.domain.engines.RecurringSeries
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * The one regular payment a `simulate_cut` of named merchants is about ("cancelling streamly"):
 * its price says what stopping it saves, where 90 days of payments only come close (#270).
 */
internal class RegularPaymentCut private constructor(private val name: String, private val series: RecurringSeries) {

    /** The price, how often it is paid, and what [percent] of it saves a month and a year. */
    fun put(out: JsonObjectBuilder, percent: Long, text: ResultText) {
        val price = series.expectedAmount
        val perYear = when (val cadence = series.cadence) {
            is Cadence.Months -> BigDecimal(MONTHS_IN_YEAR).divide(BigDecimal(cadence.months), MathContext.DECIMAL64)
            is Cadence.Days -> BigDecimal(DAYS_IN_YEAR).divide(BigDecimal(cadence.days), MathContext.DECIMAL64)
        }
        val perMonth = perYear.divide(BigDecimal(MONTHS_IN_YEAR), MathContext.DECIMAL64)
        out.put("regular_payment", name)
        out.put("price", text.money(price))
        out.put("every", every(series.cadence))
        out.put("saving_per_month", text.money(share(price, perMonth, percent)))
        out.put("saving_per_year", text.money(share(price, perYear, percent)))
    }

    private fun share(price: Money, times: BigDecimal, percent: Long) = Money(
        BigDecimal(price.minor).multiply(times).multiply(BigDecimal(percent))
            .divide(BigDecimal(CutSimulator.PERCENT), 0, RoundingMode.HALF_UP).toLong(),
        price.currency,
    )

    private fun every(cadence: Cadence): String = when (cadence) {
        is Cadence.Months -> if (cadence.months == 1) "month" else "${cadence.months} months"
        is Cadence.Days -> if (cadence.days == DAYS_IN_WEEK) "week" else "${cadence.days} days"
    }

    companion object {
        private const val MONTHS_IN_YEAR = 12
        private const val DAYS_IN_YEAR = 365
        private const val DAYS_IN_WEEK = 7

        /**
         * The cut's regular payment when [filter] names merchants only and [filtered] (the ledger
         * through it) has exactly one active series; null otherwise (a category, or several payments).
         */
        fun of(ledger: ToolLedger, filter: ToolFilter?, filtered: LedgerSnapshot): RegularPaymentCut? {
            val onlyMerchants = filter != null && filter.merchants.isNotEmpty() && filter.categories.isEmpty()
            val series = RecurringEngine(filtered).takeIf { onlyMerchants }
                ?.recurring(ledger.today)?.active?.singleOrNull()
            return series?.let { RegularPaymentCut(ledger.names[it.payeeId] ?: it.payeeName, it) }
        }
    }
}
