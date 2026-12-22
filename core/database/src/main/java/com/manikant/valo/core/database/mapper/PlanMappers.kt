package com.manikant.valo.core.database.mapper

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.entity.BudgetEntity
import com.manikant.valo.core.database.entity.CoolingOffItemEntity
import com.manikant.valo.core.database.entity.GoalContributionEntity
import com.manikant.valo.core.database.entity.GoalEntity
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CoolingOffItem
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalPriority
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.WishStatus
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

fun Goal.toEntity() = GoalEntity(
    id = id,
    name = name,
    targetMinor = target.minor,
    currency = target.currency.code,
    targetDate = targetDate.toEpochDays(),
    tracking = tracking.name,
    instrumentId = instrumentId,
    priority = priority.name,
    createdOn = createdOn?.toEpochDays(),
)

fun GoalEntity.toModel() = Goal(
    id = id,
    name = name,
    target = Money(targetMinor, currencyOf(currency)),
    targetDate = LocalDate.fromEpochDays(targetDate),
    tracking = GoalTracking.valueOf(tracking),
    instrumentId = instrumentId,
    priority = GoalPriority.entries.firstOrNull { it.name == priority } ?: GoalPriority.NORMAL,
    createdOn = createdOn?.let(LocalDate::fromEpochDays),
)

fun GoalContribution.toEntity() = GoalContributionEntity(
    id = id,
    goalId = goalId,
    date = date.toEpochDays(),
    amountMinor = amount.minor,
    currency = amount.currency.code,
)

fun GoalContributionEntity.toModel() = GoalContribution(
    id = id,
    goalId = goalId,
    date = LocalDate.fromEpochDays(date),
    amount = Money(amountMinor, currencyOf(currency)),
)

fun Budget.toEntity() = BudgetEntity(
    categoryId = categoryId,
    monthlyMinor = monthly.minor,
    currency = monthly.currency.code,
    rollover = rollover,
    watch = watch,
)

fun BudgetEntity.toModel() = Budget(
    categoryId = categoryId,
    monthly = Money(monthlyMinor, currencyOf(currency)),
    rollover = rollover,
    watch = watch,
)

fun CoolingOffItem.toEntity() = CoolingOffItemEntity(
    id = id,
    name = name,
    priceMinor = price.minor,
    currency = price.currency.code,
    addedAt = addedAt.toEpochMilliseconds(),
    status = status.name,
    goalId = goalId,
    decidedAt = decidedAt?.toEpochMilliseconds(),
)

fun CoolingOffItemEntity.toModel() = CoolingOffItem(
    id = id,
    name = name,
    price = Money(priceMinor, currencyOf(currency)),
    addedAt = Instant.fromEpochMilliseconds(addedAt),
    status = WishStatus.entries.firstOrNull { it.name == status } ?: WishStatus.WAITING,
    goalId = goalId,
    decidedAt = decidedAt?.let(Instant::fromEpochMilliseconds),
)
