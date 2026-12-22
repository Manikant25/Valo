package com.manikant.valo.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CoolingOffItem
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalPriority
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.WishStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

/** The Room and in-memory plan stores behave the same. Synthetic figures only. */
@RunWith(AndroidJUnit4::class)
class PlanStoreTest {

    private val db = inMemoryDatabase()

    @After
    fun tearDown() = db.close()

    private val goal = Goal(
        id = "g1",
        name = "Laptop",
        target = Money.ofMajor(80_000, Currency.INR),
        targetDate = LocalDate(2027, 9, 1),
        tracking = GoalTracking.SAVINGS_ACCOUNT,
        instrumentId = "savings",
        priority = GoalPriority.HIGH,
        createdOn = LocalDate(2026, 12, 1),
    )
    private val envelope = goal.copy(
        id = "g2",
        name = "Trip",
        targetDate = LocalDate(2027, 3, 1),
        tracking = GoalTracking.VIRTUAL_ENVELOPE,
        instrumentId = null,
    )
    private val wish =
        CoolingOffItem("w1", "Headphones", Money.ofMajor(6_000, Currency.INR), Instant.fromEpochMilliseconds(5))

    @Test
    fun roomStoreRoundTrips() = runTest { exercise(RoomPlanStore({ db }, Dispatchers.IO)) }

    @Test
    fun inMemoryStoreRoundTrips() = runTest { exercise(InMemoryPlanStore()) }

    private suspend fun exercise(store: PlanStore) {
        store.saveGoal(goal)
        store.saveGoal(envelope)
        store.saveContribution(GoalContribution("c2", "g2", LocalDate(2026, 12, 5), Money.ofMajor(2_000, Currency.INR)))
        store.saveContribution(GoalContribution("c1", "g2", LocalDate(2026, 12, 1), Money.ofMajor(1_000, Currency.INR)))
        store.saveBudget(Budget("groceries", Money.ofMajor(8_000, Currency.INR), rollover = true, watch = false))
        store.saveCoolingOff(wish)

        var inputs = store.inputs.first()
        assertEquals(listOf(envelope, goal), inputs.goals)
        assertEquals(listOf("c1", "c2"), inputs.contributions.map { it.id })
        assertEquals(
            listOf(Budget("groceries", Money.ofMajor(8_000, Currency.INR), rollover = true, watch = false)),
            inputs.budgets,
        )
        assertEquals(listOf(wish), inputs.coolingOff)

        val bought = wish.copy(status = WishStatus.BOUGHT, decidedAt = Instant.fromEpochMilliseconds(9))
        store.saveCoolingOff(bought)
        store.deleteGoal("g2")
        store.deleteBudget("groceries")
        inputs = store.inputs.first()
        assertEquals(listOf(goal), inputs.goals)
        assertEquals(emptyList<GoalContribution>(), inputs.contributions)
        assertEquals(emptyList<Budget>(), inputs.budgets)
        assertEquals(listOf(bought), inputs.coolingOff)

        store.deleteCoolingOff("w1")
        assertEquals(emptyList<CoolingOffItem>(), store.inputs.first().coolingOff)
    }
}
