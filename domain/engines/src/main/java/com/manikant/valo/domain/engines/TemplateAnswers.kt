package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month

/**
 * The lite-mode answers (APP_SPEC K-01, PROJECT §2 "works with the LLM off"): one deterministic
 * plain-English answer per engine result, and the fallback when a model's answer fails the
 * grounding check. Every amount and date in an answer is a field of the result it reads,
 * formatted with [MoneyFormat] in the user's [style] and as "31 Dec" (with the year when it isn't
 * the result's own year); nothing is added up or rounded here.
 *
 * [names] maps payee and instrument ids to the names the user knows (the merchant dictionary,
 * their own labels); without one, the payee's printed name or the id is used.
 */
@Suppress("TooManyFunctions") // One answer per engine result, plus the shared phrasing they use.
class TemplateAnswers(private val style: NumberingStyle, private val names: Map<String, String> = emptyMap()) {

    fun safeToSpend(result: SafeToSpend): String = when (result) {
        is SafeToSpend.Unavailable -> when (result.reason) {
            SafeToSpend.Reason.NO_PAYDAY ->
                "I can't work out safe-to-spend yet: I haven't found a regular payday. " +
                    "Tell me when you're paid and I'll spread your money to it."

            SafeToSpend.Reason.NO_BALANCE ->
                "I can't work out safe-to-spend yet: I haven't seen a balance for any of your bank accounts."
        }

        is SafeToSpend.Available -> available(result)
    }

    private fun available(result: SafeToSpend.Available): String {
        val payday = date(result.payday, result.today)
        val shortfall = result.shortfall
        val main = when {
            shortfall != null ->
                "Bills and dues before payday on $payday come to ${money(result.duesTotal)}, " +
                    "${money(shortfall)} more than you have. There's nothing safe to spend today."

            result.perDay.isZero ->
                "After bills and dues, ${money(result.available)} is left until payday on $payday: " +
                    "there's nothing safe to spend today."

            else ->
                "You can safely spend ${money(result.perDay)} a day until payday on $payday. " +
                    "That's ${money(result.available)} over ${days(result.daysLeft)}, " +
                    "after ${money(result.duesTotal)} of bills and dues."
        }
        val unknown = result.balances.count { it.balance == null }
        return if (unknown == 0) {
            main
        } else {
            "$main I don't know the balance of ${count(unknown, "account")} yet, so this may be low."
        }
    }

    fun dues(view: DuesView): String {
        val period = period(view.range)
        val open = view.open
        val next = open.firstOrNull { !it.overdue }
        val overdue = open.firstOrNull { it.overdue }
        return when {
            view.dues.isEmpty() -> "Nothing is due $period."

            open.isEmpty() -> "All ${count(view.dues.size, "bill")} $period are paid."

            else -> buildString {
                append("You have ${count(open.size, "due")} $period, ${money(view.total)} in all.")
                if (next != null) {
                    append(" Next: ${dueLabel(next)}, ${money(next.amount)} on ${date(next.date, view.asOf)}.")
                }
                if (overdue != null) {
                    append(
                        " Overdue: ${dueLabel(
                            overdue,
                        )}, ${money(overdue.amount)} since ${date(overdue.date, view.asOf)}.",
                    )
                }
            }
        }
    }

    fun recurring(view: RecurringView): String {
        val active = view.active
        if (active.isEmpty()) return "I haven't found any recurring payments yet."
        val kinds = RecurringKind.entries.mapNotNull { kind ->
            active.count { it.kind == kind }.takeIf { it > 0 }?.let { count(it, KIND_NOUNS.getValue(kind)) }
        }
        val next = active.first()
        return buildString {
            append("I found ${count(active.size, "recurring payment")}: ${list(kinds)}.")
            next.nextExpected?.let {
                append(
                    " Next: ${name(
                        next.payeeId,
                        next.payeeName,
                    )}, ${money(next.expectedAmount)} on ${date(it, view.asOf)}.",
                )
            }
            view.priceIncreases.forEach { series ->
                val change = series.latestIncrease ?: return@forEach
                append(
                    " ${name(
                        series.payeeId,
                        series.payeeName,
                    )} went from ${money(change.from)} to ${money(change.to)}" +
                        " on ${date(change.on, view.asOf)}.",
                )
            }
        }
    }

    fun pendingRefunds(view: PendingRefundsView): String {
        val items = view.items
        if (items.isEmpty()) return "No failed payments are waiting for a refund."
        val oldest = items.first()
        val what = "${money(oldest.amount)} from a failed payment${payee(oldest.payeeId, oldest.payeeName)} on " +
            date(oldest.failedOn, view.asOf)
        return if (items.size == 1) {
            "$what hasn't come back yet (${days(oldest.daysWaiting)})."
        } else {
            "${count(items.size, "failed payment")}, ${money(view.total)} in all, haven't been refunded yet. " +
                "The oldest: $what, waiting ${days(oldest.daysWaiting)}."
        }
    }

    fun avoidableCosts(view: AvoidableCostsView): String {
        val period = period(view.range)
        if (view.items.isEmpty()) return "No interest or fees were charged $period."
        val parts = CostType.entries.mapNotNull { type ->
            view.byType[type]?.let { "${money(it)} ${COST_NOUNS.getValue(type)}" }
        }
        return "You paid ${money(view.total)} in interest and fees $period: ${list(parts)}."
    }

    fun anomalies(view: AnomaliesView): String {
        val period = period(view.range)
        if (view.items.isEmpty()) return "Nothing unusual $period."
        val shown = view.items.take(MAX_LISTED).joinToString("; ") { anomaly ->
            val what = "${money(anomaly.amount)}${payee(anomaly.payeeId, anomaly.payeeName)} on " +
                date(anomaly.date, view.range.endInclusive)
            when (anomaly.type) {
                AnomalyType.LARGE_CHARGE -> "$what is much larger than usual"
                AnomalyType.NEW_MERCHANT -> "$what is your first payment there"
                AnomalyType.POSSIBLE_DUPLICATE -> "$what may be a duplicate charge"
            }
        }
        val more = view.items.size - MAX_LISTED
        val tail = if (more > 0) " (and ${count(more, "more")})" else ""
        return "${count(view.items.size, "charge")} ${if (view.items.size == 1) "stands" else "stand"} out $period: " +
            "$shown$tail."
    }

    fun spent(view: SpentView): String =
        "You spent ${money(view.total)} ${period(view.range)}, across ${count(view.transactionCount, "transaction")}."

    fun owed(view: OwedView): String {
        val next = view.lines.mapNotNull { line ->
            val cycle = line.latestCycle
            val unpaid = line.billedUnpaid
            if (cycle == null || unpaid == null ||
                unpaid.isZero
            ) {
                null
            } else {
                Triple(line.instrumentId, unpaid, cycle.dueDate)
            }
        }.minByOrNull { it.third }
        val unknown = view.unknown.size
        val unknownText = when (unknown) {
            0 -> ""
            1 -> " What ${name(view.unknown.single().instrumentId, null)} owes isn't known yet: import a statement."
            else -> " What ${count(unknown, "account")} owe isn't known yet: import a statement."
        }
        val main = "You owe ${money(view.knownTotal)} on your cards and pay-later accounts.$unknownText"
        return if (next == null) {
            main
        } else {
            val (instrument, unpaid, due) = next
            "$main The next bill is ${name(instrument, null)}: ${money(unpaid)} due on " +
                "${date(due, view.range.endInclusive)}."
        }
    }

    fun coverage(report: CoverageReport): String {
        val period = period(report.range)
        return if (report.unexplained.minor <= 0L) {
            "All of your spending $period is accounted for."
        } else {
            "${report.percent}% of your spending $period is accounted for: ${money(report.unexplained)} went " +
                "into cash, UPI Lite or wallets and isn't explained yet."
        }
    }

    private fun dueLabel(due: Due): String = when (due.kind) {
        DueKind.CARD_BILL, DueKind.BNPL_BILL -> "${name(due.instrumentId, due.label)} bill"
        else -> name(due.payeeId, due.label)
    }

    private fun payee(id: String?, printed: String?): String =
        if (id == null && printed == null) "" else " to ${name(id, printed)}"

    private fun name(id: String?, fallback: String?): String = id?.let(names::get) ?: fallback ?: id.orEmpty()

    private fun money(amount: Money): String = MoneyFormat.format(amount, style)

    private fun period(range: DateRange): String = if (range.start == range.endInclusive) {
        "on ${date(range.start, range.endInclusive)}"
    } else {
        "from ${date(range.start, range.endInclusive)} to ${date(range.endInclusive, range.endInclusive)}"
    }

    private fun date(date: LocalDate, reference: LocalDate): String = DateText.short(date, reference.year)

    private fun days(count: Int): String = count(count, "day")

    private fun count(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${plural(noun)}"

    private fun plural(noun: String): String = when {
        noun == "more" -> noun
        noun.endsWith("y") && noun.getOrNull(noun.length - 2) !in VOWELS -> noun.dropLast(1) + "ies"
        else -> noun + "s"
    }

    private fun list(parts: List<String>): String =
        if (parts.size <= 1) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()

    private companion object {
        const val MAX_LISTED = 3
        val VOWELS = setOf('a', 'e', 'i', 'o', 'u')
        val KIND_NOUNS = mapOf(
            RecurringKind.EMI to "EMI",
            RecurringKind.SUBSCRIPTION to "subscription",
            RecurringKind.BILL to "bill",
        )
        val COST_NOUNS = mapOf(
            CostType.INTEREST to "interest",
            CostType.LATE_FEE to "late fees",
            CostType.FX_MARKUP to "FX markup",
            CostType.CONVENIENCE_FEE to "convenience fees",
            CostType.CARD_FEE to "card fees",
            CostType.BANK_FEE to "bank charges",
        )
    }
}

/** Dates as the answers write them: "31 Dec", or "7 Jan 2027" outside the reference year. */
object DateText {

    fun short(date: LocalDate, referenceYear: Int): String {
        val day = "${date.day} ${MONTHS.getValue(date.month)}"
        return if (date.year == referenceYear) day else "$day ${date.year}"
    }

    private val MONTHS = mapOf(
        Month.JANUARY to "Jan",
        Month.FEBRUARY to "Feb",
        Month.MARCH to "Mar",
        Month.APRIL to "Apr",
        Month.MAY to "May",
        Month.JUNE to "Jun",
        Month.JULY to "Jul",
        Month.AUGUST to "Aug",
        Month.SEPTEMBER to "Sep",
        Month.OCTOBER to "Oct",
        Month.NOVEMBER to "Nov",
        Month.DECEMBER to "Dec",
    )
}
