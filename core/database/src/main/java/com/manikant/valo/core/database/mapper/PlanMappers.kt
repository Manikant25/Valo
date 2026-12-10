package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.entity.BudgetEntity
import com.manikant.valo.core.database.entity.GoalEntity
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import kotlinx.datetime.LocalDate

fun Goal.toEntity() = GoalEntity(
    id = id,
    name = name,
    targetMinor = target.minor,
    currency = target.currency.code,
    targetDate = targetDate.toEpochDays(),
    tracking = tracking.name,
)

fun GoalEntity.toModel() = Goal(
    id = id,
    name = name,
    target = Money(targetMinor, currencyOf(currency)),
    targetDate = LocalDate.fromEpochDays(targetDate),
    tracking = GoalTracking.valueOf(tracking),
)

fun Budget.toEntity() =
    BudgetEntity(categoryId = categoryId, monthlyMinor = monthly.minor, currency = monthly.currency.code)

fun BudgetEntity.toModel() = Budget(categoryId = categoryId, monthly = Money(monthlyMinor, currencyOf(currency)))
