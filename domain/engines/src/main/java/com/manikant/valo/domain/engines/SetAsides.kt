package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import kotlinx.datetime.LocalDate

/**
 * What safe-to-spend keeps back besides dues (APP_SPEC H-02, #243 QA-16): the goals' savings and
 * the safety buffer the user set in O-11.
 */
data class SetAsides(
    val goals: List<Goal> = emptyList(),
    /** Envelope goals' contributions, for what already went in this pay period. */
    val contributions: List<GoalContribution> = emptyList(),
    /** "An amount I should never count as spendable"; `null` is none. */
    val buffer: Money? = null,
) {
    /**
     * Goal savings before the next payday, in the home currency: for each goal not yet reached,
     * what it needs each month ([GoalProgress.requiredMonthly]) less what went in since the pay
     * period began ([periodStart]: the last payday, else the 1st), never below zero. A goal in a
     * currency with no rate today, or whose progress isn't known, adds nothing.
     */
    fun goalSavings(
        snapshot: LedgerSnapshot,
        today: LocalDate,
        periodStart: LocalDate,
        anchors: List<BalanceAnchor>,
    ): Money {
        val engine = GoalEngine(snapshot)
        return goals.mapNotNull { goal ->
            val progress = engine.progress(goal, contributions, today, anchors)
            val monthly = progress.requiredMonthly?.takeIf { progress.status != GoalStatus.DONE }
                ?: return@mapNotNull null
            val currency = monthly.currency
            val putIn = progress.movements.filter { it.date in periodStart..today }.map { it.amount }.sum(currency)
            snapshot.toHome(maxOf(monthly - putIn, Money.zero(currency)), today)
        }.sum(snapshot.homeCurrency)
    }

    /** [buffer] in the home currency at today's rate; zero without one, or without a rate. */
    fun buffer(snapshot: LedgerSnapshot, today: LocalDate): Money =
        buffer?.let { snapshot.toHome(it, today) } ?: snapshot.zero()

    companion object {
        val NONE = SetAsides()
    }
}
