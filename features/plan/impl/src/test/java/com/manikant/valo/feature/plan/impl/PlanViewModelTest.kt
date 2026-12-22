package com.manikant.valo.feature.plan.impl

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.feature.plan.impl.PlanTestData.usd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModelTest {

    private class FakePlanRepository : PlanRepository {
        override val plan: StateFlow<PlanState> = MutableStateFlow(PlanState.Loading)
        val calls = mutableListOf<Any>()

        override suspend fun saveGoal(goal: Goal) {
            calls += goal
        }

        override suspend fun deleteGoal(id: String) {
            calls += "delete $id"
        }

        override suspend fun addContribution(goalId: String, amount: Money) {
            calls += goalId to amount
        }

        override suspend fun saveBudget(budget: Budget) {
            calls += budget
        }

        override suspend fun deleteBudget(categoryId: String) {
            calls += "delete budget $categoryId"
        }

        override suspend fun addWish(name: String, price: Money, goalId: String?, status: WishStatus) {
            calls += listOf(name, price, goalId, status)
        }

        override suspend fun decideWish(id: String, status: WishStatus) {
            calls += id to status
        }

        override suspend fun deleteWish(id: String) {
            calls += "delete wish $id"
        }

        override fun today(): LocalDate = PlanTestData.today
    }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aNewGoalGetsAnIdAndAStartDay() = runTest {
        val repository = FakePlanRepository()
        var savedId: String? = null
        PlanViewModel(repository).saveGoal(PlanTestData.trip.copy(id = "")) { savedId = it }

        val goal = repository.calls.single() as Goal
        assertTrue(goal.id.startsWith("goal-"))
        assertEquals(goal.id, savedId)
        assertEquals(PlanTestData.today, goal.createdOn)
    }

    @Test
    fun anExistingGoalKeepsItsId() = runTest {
        val repository = FakePlanRepository()
        PlanViewModel(repository).saveGoal(PlanTestData.trip)
        assertEquals(PlanTestData.trip, repository.calls.single())
    }

    @Test
    fun buyAnywayIsRecordedAsBought() = runTest {
        val repository = FakePlanRepository()
        PlanViewModel(repository).addWish("Jacket", usd(90), null, bought = true)
        assertEquals(listOf("Jacket", usd(90), null, WishStatus.BOUGHT), repository.calls.single())
    }
}
