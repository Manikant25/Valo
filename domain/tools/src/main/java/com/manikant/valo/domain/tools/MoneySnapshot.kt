package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.Due
import com.manikant.valo.domain.engines.DuesEngine
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.OwedEngine
import com.manikant.valo.domain.engines.RangeSpec
import com.manikant.valo.domain.engines.SafeToSpend
import com.manikant.valo.domain.engines.SafeToSpendEngine
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.engines.perCurrency
import com.manikant.valo.domain.ledger.merchant.Categories

/**
 * The money snapshot in the assistant's prompt (PROJECT §8 job 2): about 150 tokens of facts the
 * common questions need (spent this month and last, owed on cards, dues still to come,
 * safe-to-spend, coverage), so the model can answer them without a tool call.
 *
 * It comes from the same engines and display strings as the tools, so an amount the model copies
 * from it reads exactly like the tool would say it, and the grounding checker (S4 #37) can match
 * it. Lines name ranges by their tool names (`this_month`), so a follow-up tool call lines up.
 * Lists are capped, so the snapshot stays short however big the ledger is.
 */
class MoneySnapshot(private val ledger: ToolLedger) {

    private val snapshot = ledger.snapshot
    private val today = ledger.today
    private val scope = ToolScope(ledger)
    private val text = ResultText(ledger)

    /** The snapshot as prompt lines; empty lines are left out. */
    fun text(): String = listOfNotNull(
        spentLine(NamedRange.THIS_MONTH),
        topCategoriesLine(),
        spentLine(NamedRange.LAST_MONTH),
        owedLine(),
        duesLine(),
        safeLine(),
        coverageLine(),
        accountsLine(),
        goalsLine(),
    ).joinToString("\n")

    private val thisMonth: DateRange by lazy { checkNotNull(scope.resolve(NamedRange.THIS_MONTH)) }

    private fun spentLine(range: NamedRange): String {
        val resolved = checkNotNull(scope.resolve(range))
        val view = SpendEngine(snapshot).spent(resolved)
        val unconverted = if (view.notConverted.isEmpty()) "" else "; ${text.noRate(view.notConverted)}"
        val count = view.transactionCount
        return "Spent ${range.wire} (${text.period(resolved)}): ${text.money(view.total)} in " +
            "$count transaction${if (count == 1) "" else "s"}$unconverted"
    }

    private fun topCategoriesLine(): String? {
        val top = SpendEngine(snapshot).spent(thisMonth).byCategory
            .filterValues { !it.isZero && !it.isNegative }
            .toList()
            .sortedWith(compareByDescending<Pair<String, Money>> { it.second }.thenBy { it.first })
            .take(MAX_CATEGORIES)
        if (top.isEmpty()) return null
        return "Top categories this_month: " +
            top.joinToString(", ") { (id, amount) -> "${Categories.name(id)} ${text.money(amount)}" }
    }

    /** Owed and credit apart, both positive, as `get_owed` says them. */
    private fun owedLine(): String? {
        val lines = OwedEngine(snapshot).owed(thisMonth, ledger.owedAnchors).lines
        if (lines.isEmpty()) return null
        val home = snapshot.homeCurrency
        val known = lines.filter { it.owed != null }
        val owed = known.mapNotNull { it.owed }.filter { !it.isNegative }.sum(home)
        val credit = known.mapNotNull { it.owed }.filter { it.isNegative }.sum(home)
        val creditText = if (credit.isNegative) ", credit_balance ${text.money(-credit)}" else ""
        // As in get_owed: a card with no statement balance yet started from zero.
        val estimated = if (known.any { !it.anchored }) " (estimated)" else ""
        val unknown = lines.filter { it.owed == null }.map { it.instrumentId }
        val unknownText = if (unknown.isEmpty()) "" else "; not known yet for ${unknown.joinToString()}"
        val leftOut = perCurrency(lines.flatMap { it.notConverted })
        val leftOutText = if (leftOut.isEmpty()) "" else "; ${text.noRate(leftOut)}"
        return "Owed on cards: ${text.money(owed)}$creditText$estimated$unknownText$leftOutText"
    }

    /** Open dues to the end of this month, as `get_upcoming_dues` for `this_month` lists them. */
    private fun duesLine(): String {
        val range = checkNotNull(scope.resolveAhead(RangeSpec.Named(NamedRange.THIS_MONTH)))
        val view = DuesEngine(snapshot).upcoming(range, asOf = today)
        val open = view.open
        if (open.isEmpty()) return "Dues still open this_month: none"
        val first = open.take(MAX_DUES).joinToString("; ") { due(it) }
        val more = if (open.size > MAX_DUES) "; ${open.size - MAX_DUES} more" else ""
        return "Dues still open this_month: ${open.size}, ${text.money(view.total)} in all: $first$more"
    }

    private fun due(due: Due): String {
        val overdue = if (due.overdue) " overdue" else ""
        return "${due.label.take(MAX_NAME)} ${text.money(due.amount)} on ${text.date(due.date)}$overdue"
    }

    private fun safeLine(): String = when (
        val safe = SafeToSpendEngine(
            snapshot,
        ).today(today, ledger.payday, ledger.balanceAnchors, ledger.setAsides)
    ) {
        is SafeToSpend.Unavailable -> when (safe.reason) {
            SafeToSpend.Reason.NO_PAYDAY -> "Safe to spend: unknown, no regular payday found yet"
            SafeToSpend.Reason.NO_BALANCE -> "Safe to spend: unknown, no bank balance seen yet"
        }

        // A bill or every balance has no exchange rate: any number would be wrong (#243 QA-06).
        is SafeToSpend.Available if safe.incomplete ->
            "Safe to spend: unknown, some balances or bills have no exchange rate"

        is SafeToSpend.Available -> "Safe to spend: ${text.money(safe.perDay)} a day, " +
            "${text.money(safe.available)} until payday ${text.date(safe.payday)} (${safe.daysLeft} days)" +
            text.setAsides(safe) +
            (if (safe.complete) "" else ", some balances unknown") +
            if (safe.notConvertedBalances.isEmpty()) "" else "; ${text.noRate(safe.notConvertedBalances)}"
    }

    private fun coverageLine(): String {
        // Spending with no rate lowers the percentage; the Spent line already says how much it is.
        val coverage = CoverageEngine(snapshot).coverage(thisMonth, ledger.balanceAnchors)
        return "Coverage this_month: ${coverage.percent}% of spending accounted for"
    }

    /** Instrument ids for filters, with the names the user knows them by. */
    private fun accountsLine(): String? {
        val instruments = snapshot.instruments.take(MAX_ACCOUNTS)
        if (instruments.isEmpty()) return null
        val more = snapshot.instruments.size - instruments.size
        return "Account ids: " +
            instruments.joinToString(", ") { "${it.id} = ${shortName(text.instrument(it.id))}" } +
            if (more > 0) ", $more more" else ""
    }

    /** [name] cut to [MAX_NAME], keeping its last digits ("KSTRBK Credit… ••8148"): they tell cards apart. */
    private fun shortName(name: String): String {
        if (name.length <= MAX_NAME) return name
        val digits = DIGITS_SUFFIX.find(name)?.value.orEmpty()
        return name.dropLast(digits.length).take(MAX_NAME - digits.length).trimEnd() + "…" + digits
    }

    private fun goalsLine(): String? {
        val goals = ledger.goals.take(MAX_GOALS)
        if (goals.isEmpty()) return null
        return "Goal ids: " + goals.joinToString(", ") {
            "${it.id} = ${it.name.take(MAX_NAME)} (${text.money(it.target)} by ${text.date(it.targetDate)})"
        }
    }

    private companion object {
        const val MAX_CATEGORIES = 3
        const val MAX_DUES = 2
        const val MAX_ACCOUNTS = 6
        const val MAX_GOALS = 3

        /** Names are cut to this length; a long merchant or account label would eat the budget. */
        const val MAX_NAME = 20

        /** An account label's masked number at its end: " ••8148". */
        val DIGITS_SUFFIX = Regex("""\s*•+\d+$""")
    }
}

/** What safe-to-spend kept back for goals and the buffer, when anything (#243 QA-16). */
private fun ResultText.setAsides(safe: SafeToSpend.Available): String {
    val parts = listOfNotNull(
        safe.goalSavings.takeUnless { it.isZero }?.let { "${money(it)} for goals" },
        safe.buffer.takeUnless { it.isZero }?.let { "${money(it)} safety buffer" },
    )
    return if (parts.isEmpty()) "" else ", after ${parts.joinToString(" and ")}"
}
