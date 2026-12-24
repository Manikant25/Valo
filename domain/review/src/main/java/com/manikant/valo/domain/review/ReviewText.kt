package com.manikant.valo.domain.review

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.domain.engines.DateText
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The review's display strings, written exactly as the assistant's tool results write them
 * (`ResultText`): amounts with [MoneyFormat] in the user's style, dates as "5 Nov" (with the year
 * outside [referenceYear]), percentages whole and rounded half up.
 */
internal class ReviewText(private val style: NumberingStyle, private val referenceYear: Int) {

    fun money(amount: Money): String = MoneyFormat.format(amount, style)

    fun date(date: LocalDate): String = DateText.short(date, referenceYear)

    /** "November", or "November 2025" outside the reference year. */
    fun month(first: LocalDate): String {
        val name = MONTHS.getValue(first.month)
        return if (first.year == referenceYear) name else "$name ${first.year}"
    }

    fun count(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${noun}s"

    fun list(parts: List<String>): String = when (parts.size) {
        0 -> ""
        1 -> parts.single()
        else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    }

    companion object {
        private val HUNDRED: BigDecimal = BigDecimal.valueOf(100)

        /** [part] as a whole percentage of [whole], rounded half up; `null` when [whole] isn't positive. */
        fun percent(part: Money, whole: Money): Long? {
            if (whole.minor <= 0L) return null
            return BigDecimal.valueOf(part.minor).multiply(HUNDRED)
                .divide(BigDecimal.valueOf(whole.minor), 0, RoundingMode.HALF_UP)
                .toLong()
        }

        val MONTHS: Map<Month, String> = Month.entries.associateWith { month ->
            month.name.lowercase().replaceFirstChar { it.uppercaseChar() }
        }
    }
}
