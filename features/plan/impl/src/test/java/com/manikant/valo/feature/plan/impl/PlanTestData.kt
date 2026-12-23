package com.manikant.valo.feature.plan.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.CoolingOffItem
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.BudgetEngine
import com.manikant.valo.domain.engines.CutSimulator
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.DuesEngine
import com.manikant.valo.domain.engines.GoalEngine
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.engines.RecurringEngine
import com.manikant.valo.domain.engines.SafeToSpendEngine
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** A small synthetic ledger and plan, in US dollars, worked out by the real engines. */
internal object PlanTestData {

    val today = LocalDate(2026, 12, 11)
    private val zone = TimeZone.UTC
    val now: Instant = today.atStartOfDayIn(zone) + 10.hours

    fun usd(major: Long) = Money.ofMajor(major, Currency.USD)

    private val account = Instrument(
        id = "acct",
        type = InstrumentType.BANK_ACCOUNT,
        issuer = "Sample Bank",
        last4 = "1111",
        label = "Everyday account",
        fundedBy = null,
        statementDay = null,
        dueDay = null,
        confirmedByUser = true,
    )
    private val card =
        Instrument("card", InstrumentType.CREDIT_CARD, "Sample Bank", "2222", "Travel card", null, 18, 5, true)

    private var next = 0

    private fun txn(
        on: String,
        instrument: Instrument,
        kind: TxnKind,
        major: Long,
        category: String? = null,
        merchant: String? = null,
        direction: Direction = if (kind == TxnKind.INCOME) Direction.CREDIT else Direction.DEBIT,
        balanceAfter: Long? = null,
    ) = Transaction(
        id = "t${next++}",
        instrumentId = instrument.id,
        kind = kind,
        amount = usd(major),
        direction = direction,
        occurredAt = LocalDate.parse(on).atStartOfDayIn(zone) + 12.hours,
        merchantId = merchant,
        counterparty = merchant,
        categoryId = category,
        refNo = null,
        balanceAfter = balanceAfter?.let(::usd),
        confidence = 1f,
        note = null,
    )

    private val transactions = listOf("2026-09", "2026-10", "2026-11").flatMap { month ->
        listOf(
            txn("$month-01", account, TxnKind.INCOME, 4_000, merchant = "acme", balanceAfter = 6_000),
            txn("$month-05", account, TxnKind.PURCHASE, 300, category = "groceries", merchant = "fresh"),
            txn("$month-08", account, TxnKind.PURCHASE, 200, category = "dining_out", merchant = "bistro"),
            txn("$month-12", card, TxnKind.PURCHASE, 15, category = "subscriptions", merchant = "streamco"),
        )
    } + listOf(
        txn("2026-12-01", account, TxnKind.INCOME, 4_000, merchant = "acme", balanceAfter = 7_000),
        txn("2026-12-03", account, TxnKind.PURCHASE, 250, category = "groceries", merchant = "fresh"),
    )

    val ledger = LedgerSnapshot(
        instruments = listOf(account, card),
        transactions = transactions,
        links = emptyList(),
        cycles = listOf(
            CardCycle("card", LocalDate(2026, 11, 18), LocalDate(2026, 12, 5), usd(800), usd(50), usd(300)),
        ),
        homeCurrency = Currency.USD,
        zone = zone,
    )

    val trip = Goal("trip", "Beach trip", usd(3_000), LocalDate(2027, 6, 11), GoalTracking.VIRTUAL_ENVELOPE)
    val contributions = listOf(GoalContribution("c1", "trip", LocalDate(2026, 12, 1), usd(300)))
    val groceries = Budget("groceries", usd(400))
    val oldWish = CoolingOffItem("w1", "Headphones", usd(120), now - 72.hours, goalId = "trip")
    val newWish = CoolingOffItem("w2", "Jacket", usd(90), now - 2.hours)

    fun snapshot(
        goals: List<Goal> = listOf(trip),
        budgets: List<Budget> = listOf(groceries),
        wishes: List<CoolingOffItem> = listOf(newWish, oldWish),
    ): PlanSnapshot {
        val budgetEngine = BudgetEngine(ledger)
        return PlanSnapshot(
            today = today,
            homeCurrency = Currency.USD,
            goals = goals.map { GoalEngine(ledger).progress(it, contributions, today) },
            budgets = budgets.mapNotNull { budgetEngine.pace(it, today) },
            suggestions = budgetEngine.suggestions(today)
                .filter { suggestion -> budgets.none { it.categoryId == suggestion.categoryId } },
            nextDues = DuesEngine(ledger).upcoming(DateRange(today, today.plus(60, DateTimeUnit.DAY)), today)
                .open.take(3),
            recurring = RecurringEngine(ledger).recurring(today).active,
            safeToSpend = SafeToSpendEngine(ledger).today(today, PaydayDetector(ledger).detect()),
            coolingOff = wishes,
            savingsAccounts = listOf(account),
            cards = listOf(card),
            recentCategories = SpendEngine(ledger).spent(CutSimulator.lastNinetyDays(today)).byCategory
                .filterValues { it.minor > 0 }.toList().sortedByDescending { it.second },
            names = mapOf("acct" to account.label, "card" to card.label, "streamco" to "StreamCo"),
            ledger = ledger,
        )
    }

    fun ready(snapshot: PlanSnapshot = snapshot()) = PlanState.Ready(snapshot)
}
