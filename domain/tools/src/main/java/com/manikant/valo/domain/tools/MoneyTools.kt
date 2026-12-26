package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.Affordability
import com.manikant.valo.domain.engines.AffordabilityEngine
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.Due
import com.manikant.valo.domain.engines.DueStatus
import com.manikant.valo.domain.engines.DuesEngine
import com.manikant.valo.domain.engines.OwedEngine
import com.manikant.valo.domain.engines.OwedLine
import com.manikant.valo.domain.engines.SafeToSpend
import com.manikant.valo.domain.engines.SafeToSpendEngine
import com.manikant.valo.domain.engines.homeAmountOf
import com.manikant.valo.domain.engines.perCurrency
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * `get_owed`'s `owed` for an account with no statement whose captured transactions come out in
 * credit: what it owes isn't known yet. Said in words, so the model copies it as it is.
 */
const val OWED_NOT_KNOWN = "not known yet: import a statement"

/** `get_owed`, `get_upcoming_dues`, `get_safe_to_spend` and `check_affordability`. */
internal class MoneyTools(private val ledger: ToolLedger, private val scope: ToolScope, private val text: ResultText) {

    private val snapshot = ledger.snapshot
    private val today = ledger.today

    /** What each card and BNPL account is owed today, with its latest bill. */
    fun owed(): JsonObject {
        val view = OwedEngine(
            snapshot,
        ).owed(DateRange(LocalDate(today.year, today.month, 1), today), ledger.owedAnchors)
        val home = snapshot.homeCurrency
        // Owed and credit apart, both positive: a net total with a minus sign gets misread. An
        // account whose amount isn't known yet is in neither.
        val known = view.lines.mapNotNull { it.owed }
        val owed = known.filter { !it.isNegative }.sum(home)
        val credit = known.filter { it.isNegative }.sum(home)
        val leftOut = perCurrency(view.lines.flatMap { it.notConverted })
        return buildJsonObject {
            put("total_owed", text.money(owed))
            notConverted("not_converted", leftOut, text)
            if (credit.isNegative) put("total_credit_balance", text.money(-credit))
            if (view.unknown.isNotEmpty()) put("accounts_not_known", view.unknown.size)
            putJsonArray("accounts") { view.lines.forEach { addJsonObject { owedLine(it) } } }
        }
    }

    private fun JsonObjectBuilder.owedLine(line: OwedLine) {
        put("name", text.instrument(line.instrumentId))
        // A negative balance is money the card owes the user. Small models drop a minus sign, so it
        // is said in words (seen on the Fold4: a credit balance was read as a debt). Without a
        // statement, a credit is most often a bill paid for spending from before the ledger began,
        // so the amount is not known rather than a credit balance.
        val owed = line.owed
        when {
            owed == null -> put("owed", OWED_NOT_KNOWN)

            // All it owes has no exchange rate: said in its own currency, never a home-currency zero.
            owed.isZero && line.notConverted.isNotEmpty() -> put("owed", text.notConverted(line.notConverted))

            owed.isNegative -> {
                put("owed", text.money(Money.zero(owed.currency)))
                put("credit_balance", text.money(-owed))
            }

            else -> put("owed", text.money(owed))
        }
        // A paid bill is said in a word: "₹0 unpaid" with a due date reads as something still due.
        if (line.billedUnpaid?.isZero == true) {
            put("bill_paid", true)
        } else {
            line.billedUnpaid?.let { put("bill_unpaid", text.money(it)) }
            line.latestCycle?.let { cycle ->
                put("bill_due_date", text.date(cycle.dueDate))
                val unpaid = line.billedUnpaid?.let { !it.isZero } ?: cycle.paid.isZero
                put("bill_overdue", unpaid && cycle.dueDate < today)
            }
        }
        if (!line.anchored && owed != null) put("estimated", true)
        notConverted("not_converted", line.notConverted, text)
    }

    fun upcomingDues(call: ValidCall): JsonObject {
        val named = call.range()
        val range = scope.resolveAhead(named) ?: return rangeUnavailable(named)
        val view = DuesEngine(snapshot).upcoming(range, asOf = today)
        val open = view.open
        val leftOut = perCurrency(open.filter { it.homeAmount == null }.map { it.amount })
        return buildJsonObject {
            put("period", text.period(range))
            put("open_count", open.size)
            put("open_total", text.money(view.total))
            notConverted("not_converted", leftOut, text)
            put("paid_count", view.dues.size - open.size)
            putJsonArray("dues") { open.take(MAX_ITEMS).forEach { addJsonObject { due(it) } } }
            if (open.size > MAX_ITEMS) put("more", open.size - MAX_ITEMS)
        }
    }

    private fun JsonObjectBuilder.due(due: Due) {
        // A recurring payment's payee by the name the user knows, not as it was printed.
        put("label", due.payeeId?.let(ledger.names::get) ?: due.label)
        put("kind", due.kind.name.lowercase())
        put("date", text.date(due.date))
        put("amount", text.money(due.amount))
        if (due.status == DueStatus.PARTLY_PAID) put("partly_paid", true)
        if (due.overdue) put("overdue", true)
        if (due.estimated) put("estimated", true)
    }

    fun safeToSpend(): JsonObject = when (val result = safe()) {
        is SafeToSpend.Unavailable -> safeUnavailable(result)
        is SafeToSpend.Available -> if (result.incomplete) incomplete(result) else buildJsonObject { available(result) }
    }

    /**
     * Amounts with no exchange rate make any safe-to-spend wrong (a bill left out, or nothing held
     * converted): no number, but what has no rate, in its own currency (#243 QA-06).
     */
    private fun incomplete(result: SafeToSpend.Available): JsonObject = buildJsonObject {
        put("unavailable", "no_rate")
        put(
            "message",
            "Safe to spend can't be worked out yet: some balances or bills have no exchange rate to " +
                "${snapshot.homeCurrency.code}. Daily exchange rates in Settings can add one.",
        )
        val leftOut = perCurrency(result.notConvertedBalances + result.notConvertedMoves) + result.notConvertedDues
        put("not_converted", text.notConverted(leftOut))
    }

    private fun safe(): SafeToSpend =
        SafeToSpendEngine(snapshot).today(today, ledger.payday, ledger.balanceAnchors, ledger.setAsides)

    private fun safeUnavailable(result: SafeToSpend.Unavailable): JsonObject = when (result.reason) {
        SafeToSpend.Reason.NO_PAYDAY -> unavailable("no_payday", "No regular payday has been found yet.")
        SafeToSpend.Reason.NO_BALANCE -> unavailable("no_balance", "No bank account balance has been seen yet.")
    }

    private fun JsonObjectBuilder.available(result: SafeToSpend.Available) {
        put("per_day", text.money(result.perDay))
        put("available_until_payday", text.money(result.available))
        put("days_left", result.daysLeft)
        put("payday", text.date(result.payday))
        put("held", text.money(result.held))
        put("card_bills", text.money(result.cardBillsTotal))
        put("other_bills", text.money(result.billsTotal))
        // What the user keeps back: their goals' savings this pay period and the safety buffer (#243 QA-16).
        if (!result.goalSavings.isZero) put("goal_savings", text.money(result.goalSavings))
        if (!result.buffer.isZero) put("safety_buffer", text.money(result.buffer))
        result.shortfall?.let { put("shortfall", text.money(it)) }
        if (!result.complete) put("some_balances_unknown", true)
        // Balances with no rate: left out, so the number is low, never high.
        notConverted("not_converted", result.notConvertedBalances, text)
    }

    /**
     * Whether a purchase of `amount` (whole units of `currency`, the home currency by default)
     * fits in safe-to-spend: what is left until payday after it, and per day.
     */
    fun checkAffordability(call: ValidCall): JsonObject {
        val currency = call.stringOrNull("currency")?.let { checkNotNull(Currency.forCode(it)) }
            ?: snapshot.homeCurrency
        val price = Money.ofMajor(checkNotNull(call.long("amount")), currency)
        return when (val safe = safe()) {
            is SafeToSpend.Unavailable -> safeUnavailable(safe)

            is SafeToSpend.Available -> if (safe.incomplete) {
                incomplete(safe)
            } else {
                AffordabilityEngine(snapshot).check(price, safe)
                    ?.let { affordability(it, goal = call.has("goal_id")) }
                    ?: unavailable("no_rate", "There's no exchange rate for ${currency.code} today.")
            }
        }
    }

    private fun affordability(check: Affordability, goal: Boolean): JsonObject = buildJsonObject {
        put("price", text.money(check.price))
        if (check.price.currency != snapshot.homeCurrency) put("price_in_home_currency", text.money(check.priceInHome))
        put("affordable", check.affordable)
        put("available_until_payday_before", text.money(check.availableBefore))
        put("available_until_payday_after", text.money(check.availableAfter))
        put("per_day_after", text.money(check.perDayAfter))
        put("days_left", check.daysLeft)
        if (goal) put("goal", "Goal dates aren't tracked yet.")
    }
}
