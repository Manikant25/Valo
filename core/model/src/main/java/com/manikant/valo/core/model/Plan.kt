package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

enum class GoalTracking {
    /** Progress is the balance of a dedicated savings account. */
    SAVINGS_ACCOUNT,

    /** Money set aside on paper, inside an ordinary account. */
    VIRTUAL_ENVELOPE,
}

/** Which goal comes first when there isn't enough for all of them. */
enum class GoalPriority {
    LOW,
    NORMAL,
    HIGH,
}

data class Goal(
    val id: String,
    val name: String,
    val target: Money,
    val targetDate: LocalDate,
    val tracking: GoalTracking,
    /** The savings account whose balance is the goal's progress; `null` for a virtual envelope. */
    val instrumentId: String? = null,
    val priority: GoalPriority = GoalPriority.NORMAL,
    /** The day the goal was set up; `null` for goals saved before it was recorded. */
    val createdOn: LocalDate? = null,
)

/** Money the user put in a virtual envelope goal (or took out, when negative), in the goal's currency. */
data class GoalContribution(val id: String, val goalId: String, val date: LocalDate, val amount: Money)

data class Budget(
    val categoryId: String,
    val monthly: Money,
    /** Last month's unspent budget is added to this month's. */
    val rollover: Boolean = false,
    /** Pace alerts watch this budget. */
    val watch: Boolean = true,
)

/** Where a wished-for item on the cooling-off list stands. */
enum class WishStatus {
    WAITING,
    BOUGHT,
    DROPPED,
}

/**
 * Something the user wants to buy and chose to wait on (APP_SPEC P-08). Valo never pays for
 * anything: "bought" only records what the user did.
 */
data class CoolingOffItem(
    val id: String,
    val name: String,
    val price: Money,
    val addedAt: Instant,
    val status: WishStatus = WishStatus.WAITING,
    /** The goal it was weighed against, if any. */
    val goalId: String? = null,
    /** When it was marked bought or dropped. */
    val decidedAt: Instant? = null,
)
