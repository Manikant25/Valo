package com.manikant.valo.core.database

import com.manikant.valo.core.database.mapper.toEntity
import com.manikant.valo.core.database.mapper.toModel
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CoolingOffItem
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Everything the user set up in Plan (APP_SPEC §8.4). */
data class PlanInputs(
    /** By target date. */
    val goals: List<Goal> = emptyList(),
    /** Oldest first. */
    val contributions: List<GoalContribution> = emptyList(),
    /** By category. */
    val budgets: List<Budget> = emptyList(),
    /** Oldest first. */
    val coolingOff: List<CoolingOffItem> = emptyList(),
)

/**
 * The user's goals, envelope contributions, budgets and cooling-off list. Kept apart from the
 * ledger tables, so a rebuild of the ledger never touches them.
 */
interface PlanStore {

    /** Everything, and again whenever something changes. */
    val inputs: Flow<PlanInputs>

    suspend fun saveGoal(goal: Goal)

    /** Deletes the goal and its contributions. */
    suspend fun deleteGoal(id: String)

    suspend fun saveContribution(contribution: GoalContribution)

    suspend fun deleteContribution(id: String)

    suspend fun saveBudget(budget: Budget)

    suspend fun deleteBudget(categoryId: String)

    suspend fun saveCoolingOff(item: CoolingOffItem)

    suspend fun deleteCoolingOff(id: String)
}

/** [PlanStore] in the encrypted database, opened on [ioDispatcher] only. */
class RoomPlanStore(private val database: () -> ValoDatabase, private val ioDispatcher: CoroutineDispatcher) :
    PlanStore {

    override val inputs: Flow<PlanInputs> = flow {
        val db = database()
        emitAll(
            combine(
                db.goalDao().observeAll(),
                db.goalDao().observeContributions(),
                db.budgetDao().observeAll(),
                db.coolingOffDao().observeAll(),
            ) { goals, contributions, budgets, wishes ->
                PlanInputs(
                    goals = goals.map { it.toModel() },
                    contributions = contributions.map { it.toModel() },
                    budgets = budgets.map { it.toModel() },
                    coolingOff = wishes.map { it.toModel() },
                )
            },
        )
    }.flowOn(ioDispatcher)

    override suspend fun saveGoal(goal: Goal) = io { goalDao().upsert(goal.toEntity()) }

    override suspend fun deleteGoal(id: String) = io { goalDao().deleteWithContributions(id) }

    override suspend fun saveContribution(contribution: GoalContribution) =
        io { goalDao().upsertContribution(contribution.toEntity()) }

    override suspend fun deleteContribution(id: String) = io { goalDao().deleteContribution(id) }

    override suspend fun saveBudget(budget: Budget) = io { budgetDao().upsert(budget.toEntity()) }

    override suspend fun deleteBudget(categoryId: String) = io { budgetDao().delete(categoryId) }

    override suspend fun saveCoolingOff(item: CoolingOffItem) = io { coolingOffDao().upsert(item.toEntity()) }

    override suspend fun deleteCoolingOff(id: String) = io { coolingOffDao().delete(id) }

    private suspend fun io(block: suspend ValoDatabase.() -> Unit) = withContext(ioDispatcher) { database().block() }
}

/** A [PlanStore] that lasts as long as the process (tests, previews). */
class InMemoryPlanStore(initial: PlanInputs = PlanInputs()) : PlanStore {
    private val state = MutableStateFlow(initial)

    override val inputs: Flow<PlanInputs> = state

    override suspend fun saveGoal(goal: Goal) = state.update { plan ->
        plan.copy(
            goals = (
                plan.goals.filterNot {
                    it.id == goal.id
                } + goal
                ).sortedWith(compareBy({ it.targetDate }, { it.id })),
        )
    }

    override suspend fun deleteGoal(id: String) = state.update { plan ->
        plan.copy(
            goals = plan.goals.filterNot { it.id == id },
            contributions = plan.contributions.filterNot {
                it.goalId ==
                    id
            },
        )
    }

    override suspend fun saveContribution(contribution: GoalContribution) = state.update { plan ->
        plan.copy(
            contributions = (plan.contributions.filterNot { it.id == contribution.id } + contribution)
                .sortedWith(compareBy({ it.date }, { it.id })),
        )
    }

    override suspend fun deleteContribution(id: String) =
        state.update { plan -> plan.copy(contributions = plan.contributions.filterNot { it.id == id }) }

    override suspend fun saveBudget(budget: Budget) = state.update { plan ->
        plan.copy(
            budgets = (
                plan.budgets.filterNot {
                    it.categoryId == budget.categoryId
                } + budget
                ).sortedBy { it.categoryId },
        )
    }

    override suspend fun deleteBudget(categoryId: String) =
        state.update { plan -> plan.copy(budgets = plan.budgets.filterNot { it.categoryId == categoryId }) }

    override suspend fun saveCoolingOff(item: CoolingOffItem) = state.update { plan ->
        plan.copy(
            coolingOff = (
                plan.coolingOff.filterNot {
                    it.id == item.id
                } + item
                ).sortedWith(compareBy({ it.addedAt }, { it.id })),
        )
    }

    override suspend fun deleteCoolingOff(id: String) =
        state.update { plan -> plan.copy(coolingOff = plan.coolingOff.filterNot { it.id == id }) }
}
