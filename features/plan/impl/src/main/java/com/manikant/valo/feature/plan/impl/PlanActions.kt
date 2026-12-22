package com.manikant.valo.feature.plan.impl

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.WishStatus

/** What P-01 and P-03 do when the user taps something. */
internal class PlanActions(
    val onNewGoal: () -> Unit = {},
    val onEditGoal: (String) -> Unit = {},
    val onDeleteGoal: (String) -> Unit = {},
    val onAddContribution: (String, Money) -> Unit = { _, _ -> },
    val onOpenBudgets: () -> Unit = {},
    val onOpenDues: () -> Unit = {},
    val onOpenSubscriptions: () -> Unit = {},
    val onOpenAfford: (goalId: String?) -> Unit = {},
    val onOpenCoolingOff: () -> Unit = {},
)

/** What P-07 does with an answer. */
internal class AffordActions(
    /** Item name (may be blank), price, goal. */
    val onCoolOff: (String, Money, String?) -> Unit = { _, _, _ -> },
    val onBuyAnyway: (String, Money, String?) -> Unit = { _, _, _ -> },
    val onOpenCoolingOff: () -> Unit = {},
)

/** What P-08 does. */
internal class CoolingOffActions(
    val onDecide: (String, WishStatus) -> Unit = { _, _ -> },
    val onDelete: (String) -> Unit = {},
)
