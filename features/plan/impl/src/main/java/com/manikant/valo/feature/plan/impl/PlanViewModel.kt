package com.manikant.valo.feature.plan.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.WishStatus
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Plan's state and the user's changes, shared by every Plan screen: the repository works the
 * numbers out once per change, so each screen reads the same snapshot.
 */
internal class PlanViewModel(private val repository: PlanRepository) : ViewModel() {

    val state: StateFlow<PlanState> = repository.plan

    /**
     * Saves [goal]; a new one (blank id) gets an id and today as its start day. Calls [onSaved]
     * with the goal's id once stored.
     */
    fun saveGoal(goal: Goal, onSaved: (String) -> Unit = {}) {
        val stored = if (goal.id.isBlank()) {
            goal.copy(id = "goal-${UUID.randomUUID()}", createdOn = goal.createdOn ?: repository.today())
        } else {
            goal
        }
        viewModelScope.launch {
            repository.saveGoal(stored)
            onSaved(stored.id)
        }
    }

    fun deleteGoal(id: String) = launch { repository.deleteGoal(id) }

    fun addContribution(goalId: String, amount: Money) = launch { repository.addContribution(goalId, amount) }

    fun saveBudget(budget: Budget) = launch { repository.saveBudget(budget) }

    fun deleteBudget(categoryId: String) = launch { repository.deleteBudget(categoryId) }

    fun addWish(name: String, price: Money, goalId: String?, bought: Boolean = false) = launch {
        repository.addWish(name, price, goalId, if (bought) WishStatus.BOUGHT else WishStatus.WAITING)
    }

    fun decideWish(id: String, status: WishStatus) = launch { repository.decideWish(id, status) }

    fun deleteWish(id: String) = launch { repository.deleteWish(id) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
