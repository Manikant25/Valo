package com.manikant.valo.feature.plan.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.feature.plan.api.PlanAffordRoute
import com.manikant.valo.feature.plan.api.PlanBudgetsRoute
import com.manikant.valo.feature.plan.api.PlanCoolingOffRoute
import com.manikant.valo.feature.plan.api.PlanDuesRoute
import com.manikant.valo.feature.plan.api.PlanGoalEditRoute
import com.manikant.valo.feature.plan.api.PlanRoute
import com.manikant.valo.feature.plan.api.PlanSubscriptionsRoute
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Plan to the app's NavHost. [PlanRoute] is one of the main sections: `:app` draws the top
 * bar and the bottom bar or rail around it. Goal create/edit, budgets, the dues calendar,
 * subscriptions, "Can I afford it?" and the cooling-off list open over it as full screens with a
 * back arrow ([onBack]).
 */
fun NavGraphBuilder.planSection(navController: NavController, onBack: () -> Unit) {
    composable<PlanRoute> {
        val viewModel: PlanViewModel = koinViewModel()
        PlanScreen(
            state = viewModel.collectState(),
            actions = PlanActions(
                onNewGoal = { navController.openSingle(PlanGoalEditRoute()) },
                onEditGoal = { navController.openSingle(PlanGoalEditRoute(it)) },
                onDeleteGoal = viewModel::deleteGoal,
                onAddContribution = viewModel::addContribution,
                onOpenBudgets = { navController.openSingle(PlanBudgetsRoute) },
                onOpenDues = { navController.openSingle(PlanDuesRoute) },
                onOpenSubscriptions = { navController.openSingle(PlanSubscriptionsRoute) },
                onOpenAfford = { navController.openSingle(PlanAffordRoute(it)) },
                onOpenCoolingOff = { navController.openSingle(PlanCoolingOffRoute) },
            ),
        )
    }
    composable<PlanGoalEditRoute> { entry ->
        val viewModel: PlanViewModel = koinViewModel()
        GoalEditScreen(
            state = viewModel.collectState(),
            goalId = entry.toRoute<PlanGoalEditRoute>().goalId,
            onSave = { goal -> viewModel.saveGoal(goal) { onBack() } },
            onBack = onBack,
        )
    }
    composable<PlanBudgetsRoute> {
        val viewModel: PlanViewModel = koinViewModel()
        BudgetsScreen(viewModel.collectState(), viewModel::saveBudget, viewModel::deleteBudget, onBack)
    }
    composable<PlanDuesRoute> {
        val viewModel: PlanViewModel = koinViewModel()
        DuesScreen(viewModel.collectState(), onBack)
    }
    composable<PlanSubscriptionsRoute> {
        val viewModel: PlanViewModel = koinViewModel()
        SubscriptionsScreen(viewModel.collectState(), onBack)
    }
    composable<PlanAffordRoute> { entry ->
        AffordRoute(entry.toRoute<PlanAffordRoute>().goalId, navController, onBack)
    }
    composable<PlanCoolingOffRoute> {
        val viewModel: PlanViewModel = koinViewModel()
        CoolingOffScreen(
            state = viewModel.collectState(),
            actions = CoolingOffActions(onDecide = viewModel::decideWish, onDelete = viewModel::deleteWish),
            onBack = onBack,
        )
    }
}

@Composable
private fun AffordRoute(goalId: String?, navController: NavController, onBack: () -> Unit) {
    val viewModel: PlanViewModel = koinViewModel()
    AffordScreen(
        state = viewModel.collectState(),
        goalId = goalId,
        actions = AffordActions(
            onCoolOff = { item, price, goal -> viewModel.addWish(item, price, goal) },
            onBuyAnyway = { item, price, goal -> viewModel.addWish(item, price, goal, bought = true) },
            onOpenCoolingOff = { navController.openSingle(PlanCoolingOffRoute) },
        ),
        onBack = onBack,
    )
}

@Composable
private fun PlanViewModel.collectState(): PlanState {
    val state by state.collectAsStateWithLifecycle()
    return state
}

private fun NavController.openSingle(route: Any) = navigate(route) { launchSingleTop = true }
