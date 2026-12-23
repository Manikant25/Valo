package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.plan.AffordAnswer
import com.manikant.valo.core.data.plan.DefaultPlanRepository
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.database.InMemoryPlanStore
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.domain.engines.GoalStatus
import com.manikant.valo.domain.engines.PayMethod
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** Plan over the generator's salaried persona (synthetic), with the user's plan in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanRepositoryTest {

    /** 11 December 2026, mid-morning in India. */
    private val clock = object : Clock {
        override fun now(): Instant = LocalDate(2026, 12, 11).atStartOfDayIn(TimeZone.of("Asia/Kolkata")) + 10.hours
    }

    private val trip = Goal(
        id = "trip",
        name = "Trip",
        target = Money.ofMajor(60_000, Currency.INR),
        targetDate = LocalDate(2027, 6, 11),
        tracking = GoalTracking.VIRTUAL_ENVELOPE,
    )

    private fun TestScope.repository(): Pair<DefaultPipelineRepository, DefaultPlanRepository> {
        val pipeline = DefaultPipelineRepository(
            regions = INDIA_PACKS,
            fixtureRegions = INDIA,
            homeCurrency = { Currency.INR },
            store = FakeLedgerStore(),
            sources = emptyList(),
            fixtureFiles = TestFixtures.files,
            statementReader = FakeStatementReader(),
            scope = backgroundScope,
            workDispatcher = StandardTestDispatcher(testScheduler),
        )
        var ids = 0
        val plan = DefaultPlanRepository(
            pipeline = pipeline,
            store = InMemoryPlanStore(),
            clock = clock,
            scope = backgroundScope,
            workDispatcher = StandardTestDispatcher(testScheduler),
            newId = { "id-${ids++}" },
        )
        return pipeline to plan
    }

    private suspend fun DefaultPlanRepository.ready(): PlanSnapshot =
        (plan.first { it is PlanState.Ready } as PlanState.Ready).snapshot

    @Test
    fun `goals, budgets and wishes are worked out against the persona's ledger`() = runTest {
        val (pipeline, plan) = repository()
        pipeline.loadPersona("salaried")
        runCurrent()

        plan.saveGoal(trip)
        plan.addContribution("trip", Money.ofMajor(9_000, Currency.INR))
        plan.saveBudget(Budget("groceries", Money.ofMajor(1, Currency.INR)))
        plan.addWish("Headphones", Money.ofMajor(6_000, Currency.INR), goalId = "trip")
        runCurrent()
        val snapshot = plan.ready()

        assertEquals(LocalDate(2026, 12, 11), snapshot.today)
        val progress = snapshot.goals.single()
        assertEquals(Money.ofMajor(9_000, Currency.INR), progress.saved)
        assertEquals(Money.ofMajor(3_000, Currency.INR), progress.monthlyPace)
        assertEquals(GoalStatus.BEHIND, progress.status)

        // A budget of 1 is over once anything was bought; it leaves its category out of the suggestions.
        assertTrue(snapshot.suggestions.isNotEmpty())
        assertTrue(snapshot.suggestions.none { it.categoryId == "groceries" })
        assertTrue(snapshot.recentCategories.isNotEmpty())

        assertEquals(listOf("Headphones"), snapshot.coolingOff.map { it.name })
        assertTrue(snapshot.nextDues.size <= PlanSnapshot.NEXT_DUES)
        assertTrue(snapshot.duesIn(2026, Month.DECEMBER).dues.isNotEmpty())

        // The what-if puts a category cut into the goal: never later than without it.
        val (category, _) = snapshot.recentCategories.first()
        val whatIf = snapshot.whatIf("trip", category, 30)
        assertNotNull(whatIf)
        assertTrue(checkNotNull(whatIf?.projectedDate) <= checkNotNull(progress.projectedDate))
    }

    @Test
    fun `can I afford it takes the price out of safe-to-spend`() = runTest {
        val (pipeline, plan) = repository()
        pipeline.loadPersona("salaried")
        runCurrent()
        plan.saveGoal(trip)
        plan.addContribution("trip", Money.ofMajor(9_000, Currency.INR))
        runCurrent()

        val answer = plan.ready().afford(Money.ofMajor(3_000, Currency.INR), PayMethod.MONEY_HELD, goalId = "trip")
        answer as AffordAnswer.Checked
        assertEquals(
            Money.ofMajor(3_000, Currency.INR),
            answer.affordability.availableBefore - answer.affordability.availableAfter,
        )
        // 3,000 is a month at the trip's pace.
        assertEquals(30, answer.goalDelayDays)
    }

    @Test
    fun `wishes can be bought, dropped or waited on again`() = runTest {
        val (pipeline, plan) = repository()
        pipeline.loadPersona("salaried")
        runCurrent()
        plan.addWish("Shoes", Money.ofMajor(4_000, Currency.INR), goalId = null)
        runCurrent()
        val id = plan.ready().coolingOff.single().id

        plan.decideWish(id, WishStatus.BOUGHT)
        runCurrent()
        assertEquals(WishStatus.BOUGHT, plan.ready().coolingOff.single().status)

        plan.deleteWish(id)
        runCurrent()
        assertTrue(plan.ready().coolingOff.isEmpty())
    }
}
