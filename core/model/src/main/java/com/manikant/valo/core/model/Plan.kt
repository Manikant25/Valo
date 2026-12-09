package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

enum class GoalTracking {
    /** Progress is the balance of a dedicated savings account. */
    SAVINGS_ACCOUNT,

    /** Money set aside on paper, inside an ordinary account. */
    VIRTUAL_ENVELOPE,
}

data class Goal(
    val id: String,
    val name: String,
    val target: Money,
    val targetDate: LocalDate,
    val tracking: GoalTracking,
)

data class Budget(val categoryId: String, val monthly: Money)
