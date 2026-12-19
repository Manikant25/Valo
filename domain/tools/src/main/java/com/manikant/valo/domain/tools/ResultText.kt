package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.Payees
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The display strings in tool results (PROJECT §7, "results include display strings"): the model
 * copies them and never formats, converts or adds amounts itself, and the grounding checker
 * matches answers against them. Amounts use [MoneyFormat] in the user's style, dates read
 * "5 Nov" (with the year when it isn't today's year).
 */
internal class ResultText(private val ledger: ToolLedger) {

    fun money(amount: Money, kind: AmountKind = AmountKind.Neutral): String =
        MoneyFormat.format(amount, ledger.style, kind)

    fun date(date: LocalDate): String {
        val month = MONTHS[date.month.ordinal]
        return if (date.year == ledger.today.year) "${date.day} $month" else "${date.day} $month ${date.year}"
    }

    fun period(range: DateRange): String {
        val start = date(range.start)
        return if (range.start == range.endInclusive) start else "$start – ${date(range.endInclusive)}"
    }

    /** [part] as a whole percentage of [whole], rounded half up; null when [whole] is zero. */
    fun percent(part: Money, whole: Money): Long? {
        if (whole.isZero) return null
        return BigDecimal.valueOf(part.minor).multiply(HUNDRED)
            .divide(BigDecimal.valueOf(whole.minor), 0, RoundingMode.HALF_UP)
            .toLong()
    }

    /** The name the user knows an instrument by. */
    fun instrument(id: String): String = ledger.names[id] ?: ledger.snapshot.instrument(id)?.label ?: id

    /** Who a transaction paid or came from, or null when the ledger doesn't know. */
    fun payee(txn: Transaction): String? = txn.merchantId?.let(ledger.names::get) ?: Payees.name(txn)

    private companion object {
        val HUNDRED: BigDecimal = BigDecimal.valueOf(100)
        val MONTHS = Month.entries.map { month ->
            month.name.take(3).lowercase().replaceFirstChar { it.uppercaseChar() }
        }
    }
}
