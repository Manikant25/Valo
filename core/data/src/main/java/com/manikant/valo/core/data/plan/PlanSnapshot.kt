package com.manikant.valo.core.data.plan

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.CoolingOffItem
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.domain.engines.Affordability
import com.manikant.valo.domain.engines.AffordabilityEngine
import com.manikant.valo.domain.engines.BudgetPace
import com.manikant.valo.domain.engines.BudgetSuggestion
import com.manikant.valo.domain.engines.Cut
import com.manikant.valo.domain.engines.CutSimulator
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.Due
import com.manikant.valo.domain.engines.DuesEngine
import com.manikant.valo.domain.engines.DuesView
import com.manikant.valo.domain.engines.FreeTrial
import com.manikant.valo.domain.engines.GoalEngine
import com.manikant.valo.domain.engines.GoalProgress
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.PayMethod
import com.manikant.valo.domain.engines.RecurringKind
import com.manikant.valo.domain.engines.RecurringSeries
import com.manikant.valo.domain.engines.SafeToSpend
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month

/** What Plan shows (APP_SPEC §8.4). */
sealed interface PlanState {
    /** The ledger hasn't been read yet. */
    data object Loading : PlanState

    data class Ready(val snapshot: PlanSnapshot) : PlanState
}

/** A cut's saving and the goal date it gives (P-03's what-if). */
data class WhatIf(val cut: Cut, val projectedDate: LocalDate?)

/** A new goal's feasibility line (P-02). */
data class Feasibility(
    /** What must go in each month to make the date. */
    val requiredMonthly: Money,
    /** What came in minus what went out, per month, over the last 90 days (in the home currency). */
    val monthlySurplus: Money,
    /** A category cut that would close the gap when the surplus falls short; `null` when none would. */
    val suggestion: Cut?,
    val suggestedCategory: String?,
) {
    val doable: Boolean get() = requiredMonthly <= monthlySurplus
}

/** P-07's answer. */
sealed interface AffordAnswer {
    data class Checked(
        val affordability: Affordability,
        /** Days the selected goal moves back; `null` with no goal selected or no pace to measure by. */
        val goalDelayDays: Int?,
    ) : AffordAnswer

    /** Safe-to-spend can't be worked out: no payday found yet, or no bank balance seen. */
    data class NoSafeToSpend(val reason: SafeToSpend.Reason) : AffordAnswer

    /** The price's currency has no rate today. */
    data object NoRate : AffordAnswer
}

/**
 * Plan worked out for one day: goals with their progress, budgets with their pace, the next dues,
 * subscriptions, safe-to-spend and the cooling-off list. On-demand answers ([duesIn], [whatIf],
 * [afford], [feasibility]) run the same engines over the same ledger.
 */
@Suppress("LongParameterList") // One screen's facts, built in one place.
class PlanSnapshot(
    val today: LocalDate,
    val homeCurrency: Currency,
    val goals: List<GoalProgress>,
    val budgets: List<BudgetPace>,
    /** Suggestions for categories without a budget yet. */
    val suggestions: List<BudgetSuggestion>,
    /** The next open dues from today, at most [NEXT_DUES]. */
    val nextDues: List<Due>,
    /** Active subscriptions, EMIs and regular bills, by next date. */
    val recurring: List<RecurringSeries>,
    val safeToSpend: SafeToSpend,
    /** Newest first. */
    val coolingOff: List<CoolingOffItem>,
    /** Accounts a goal can follow. */
    val savingsAccounts: List<Instrument>,
    /** Cards a purchase can go on. */
    val cards: List<Instrument>,
    /** Spending by category over the last 90 days, largest first (the what-if's choices). */
    val recentCategories: List<Pair<String, Money>>,
    /** Payee and instrument ids → the names the user knows. */
    val names: Map<String, String>,
    private val ledger: LedgerSnapshot,
    /** Plans that look like free trials so far (P-06), oldest first. */
    val trials: List<FreeTrial> = emptyList(),
) {
    /** Subscriptions only. */
    val subscriptions: List<RecurringSeries> get() = recurring.filter { it.kind == RecurringKind.SUBSCRIPTION }

    /**
     * What subscriptions cost a month (their yearly cost ÷ 12), in the home currency; ones with no
     * rate are left out.
     */
    val monthlySubscriptions: Money
        get() = subscriptions.mapNotNull { ledger.toHome(it.yearlyCost, today) }
            .sum(homeCurrency)
            .let { Money(it.minor / MONTHS_IN_YEAR, homeCurrency) }

    /** A name for a payee or instrument id. */
    fun nameOf(id: String?, fallback: String): String = id?.let(names::get) ?: fallback

    /** The dues calendar for one month (P-05), as seen today. */
    fun duesIn(year: Int, month: Month): DuesView =
        DuesEngine(ledger).upcoming(DateRange.month(year, month), asOf = today)

    /** Cutting [categoryId] by [percent] and putting the saving into goal [goalId]. */
    fun whatIf(goalId: String, categoryId: String, percent: Long): WhatIf? {
        val progress = goals.firstOrNull { it.goal.id == goalId } ?: return null
        val cut = CutSimulator(ledger).simulateCategory(CutSimulator.lastNinetyDays(today), categoryId, percent)
        val saving = ledger.convert(cut.monthlySaving, progress.goal.target.currency, today)
        return WhatIf(cut, saving?.let { GoalEngine(ledger).whatIf(progress, it) })
    }

    /** "Can I afford it?" (P-07) for [price] paid by [method]. */
    fun afford(
        price: Money,
        method: PayMethod,
        cardId: String? = null,
        emiMonths: Int = 0,
        goalId: String? = null,
    ): AffordAnswer = when (val safe = safeToSpend) {
        is SafeToSpend.Unavailable -> AffordAnswer.NoSafeToSpend(safe.reason)

        is SafeToSpend.Available -> {
            val card = cards.firstOrNull { it.id == cardId }
            AffordabilityEngine(ledger).check(price, safe, method, card, emiMonths)
                ?.let { AffordAnswer.Checked(it, goalDelay(goalId, price)) }
                ?: AffordAnswer.NoRate
        }
    }

    /** How long buying [price] pushes goal [goalId] back. */
    fun goalDelay(goalId: String?, price: Money): Int? {
        val progress = goals.firstOrNull { it.goal.id == goalId } ?: return null
        return ledger.convert(price, progress.goal.target.currency, today)
            ?.let { GoalEngine(ledger).delayDays(progress, it) }
    }

    /**
     * Whether saving [target] by [date] fits the last 90 days' surplus, and if not, which category
     * cut would close the gap: the largest everyday category whose cut of at most half covers it.
     */
    fun feasibility(target: Money, date: LocalDate): Feasibility? {
        val required = GoalEngine.requiredMonthly(target, today, date)
        val requiredHome = ledger.toHome(required, today) ?: return null
        val range = CutSimulator.lastNinetyDays(today)
        val net = SpendEngine(ledger).cashFlow(range).net
        val surplus = Money(net.minor * CutSimulator.DAYS_PER_MONTH / range.days, homeCurrency)
        val gap = requiredHome - maxOf(surplus, Money.zero(homeCurrency))
        val suggestion = if (gap.minor <= 0L) {
            null
        } else {
            val simulator = CutSimulator(ledger)
            recentCategories.asSequence()
                .filter { (category, _) -> category !in ESSENTIALS }
                .flatMap { (category, _) -> CUT_STEPS.asSequence().map { category to it } }
                .map { (category, percent) -> category to simulator.simulateCategory(range, category, percent) }
                .firstOrNull { (_, cut) -> cut.monthlySaving >= gap }
        }
        return Feasibility(required, surplus, suggestion?.second, suggestion?.first)
    }

    companion object {
        const val NEXT_DUES = 3
        private const val MONTHS_IN_YEAR = 12

        /** Cuts the feasibility line tries, smallest first. */
        private val CUT_STEPS = listOf(10L, 20L, 30L, 50L)

        /** Categories a cut isn't suggested for: rent, loans, bills, school, health and family. */
        private val ESSENTIALS = setOf(
            "rent",
            "emi_loans",
            "bills_utilities",
            "education",
            "health",
            "family_p2p",
            "fees_interest",
        )
    }
}
