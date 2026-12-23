package com.manikant.valo.feature.plan.api

import kotlinx.serialization.Serializable

/**
 * P-01 Plan (APP_SPEC §8.4): goals, budgets, dues and subscriptions, with goal detail (P-03)
 * beside or over the list. Type-safe Navigation Compose route.
 */
@Serializable
data object PlanRoute

/** P-02 Goal create/edit: a new goal when [goalId] is `null`. */
@Serializable
data class PlanGoalEditRoute(val goalId: String? = null)

/** P-04 Budgets. */
@Serializable
data object PlanBudgetsRoute

/** P-05 Bills and dues calendar. */
@Serializable
data object PlanDuesRoute

/** P-06 Subscriptions and recurring. */
@Serializable
data object PlanSubscriptionsRoute

/** P-07 Can I afford it?, with goal [goalId] selected when it opens from a goal. */
@Serializable
data class PlanAffordRoute(val goalId: String? = null)

/** P-08 Cooling-off list. */
@Serializable
data object PlanCoolingOffRoute
