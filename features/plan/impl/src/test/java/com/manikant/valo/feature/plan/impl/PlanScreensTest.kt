package com.manikant.valo.feature.plan.impl

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.feature.plan.impl.PlanTestData.usd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** P-01 to P-08 over a small synthetic ledger (Robolectric). */
@RunWith(AndroidJUnit4::class)
class PlanScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent { ValoTheme { content() } }

    @Test
    fun overviewShowsGoalsBudgetsDuesAndSubscriptions() {
        val opened = mutableListOf<String?>()
        show { PlanScreen(PlanTestData.ready(), PlanActions(onOpenAfford = { opened += it })) }

        compose.onNodeWithTag("$PLAN_GOAL_TAG-trip").assertIsDisplayed()
        compose.onNodeWithText("Beach trip").assertIsDisplayed()
        compose.onNodeWithTag(PLAN_BUDGETS_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Groceries", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(PLAN_DUES_TAG).performScrollTo()
        compose.onNodeWithText("Travel card · overdue since 5 Dec").assertIsDisplayed()
        compose.onNodeWithTag(PLAN_SUBSCRIPTIONS_TAG).performScrollTo()
        compose.onNodeWithText("1 subscription, a month").assertIsDisplayed()

        compose.onNodeWithTag(PLAN_AFFORD_TAG).performScrollTo().performClick()
        assertEquals(listOf<String?>(null), opened)
    }

    @Test
    fun loadingShowsNoGoalsCard() {
        show { PlanScreen(PlanState.Loading, PlanActions()) }
        compose.onNodeWithTag(PLAN_NO_GOALS_TAG).assertDoesNotExist()
    }

    @Test
    fun withoutGoalsTheOverviewInvitesOne() {
        var newGoal = 0
        show {
            PlanScreen(
                PlanTestData.ready(PlanTestData.snapshot(goals = emptyList())),
                PlanActions(onNewGoal = {
                    newGoal++
                }),
            )
        }

        compose.onNodeWithTag(PLAN_NO_GOALS_TAG).assertIsDisplayed()
        compose.onNodeWithText("New goal").performClick()
        assertEquals(1, newGoal)
    }

    @Test
    fun goalDetailShowsProgressWhatIfAndTakesMoneyIn() {
        val added = mutableListOf<Pair<String, Money>>()
        val snapshot = PlanTestData.snapshot()
        show {
            GoalDetail(
                snapshot,
                snapshot.goals.single(),
                PlanActions(onAddContribution = { id, amount ->
                    added +=
                        id to amount
                }),
            )
        }

        compose.onNodeWithText("Beach trip").assertIsDisplayed()
        compose.onNodeWithText("10%").assertIsDisplayed()
        compose.onNodeWithTag(ENVELOPE_AMOUNT_TAG).performScrollTo().performTextInput("150")
        compose.onNodeWithTag(ENVELOPE_AMOUNT_TAG).assertTextContains("150")
        compose.onNodeWithTag(ENVELOPE_ADD_TAG).performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf("trip" to usd(150)), added)

        compose.onNodeWithTag(WHAT_IF_TAG).performScrollTo().assertIsDisplayed()
        compose.waitUntil { compose.onAllNodesWithText("Saves a month").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun goalFormSavesANewGoalWithItsFeasibility() {
        val saved = mutableListOf<Goal>()
        show { GoalEditScreen(PlanTestData.ready(), goalId = null, onSave = { saved += it }, onBack = {}) }

        compose.onNodeWithTag(GOAL_SAVE_TAG).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Trip").performScrollTo().performClick()
        compose.onNodeWithTag(GOAL_NAME_TAG).assertTextContains("Trip")
        compose.onNodeWithTag(GOAL_AMOUNT_TAG).performScrollTo().performTextInput("1200")
        compose.waitUntil { compose.onAllNodesWithText("You'd need a month").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(GOAL_SAVE_TAG).performScrollTo().assertIsEnabled().performClick()

        val goal = saved.single()
        assertEquals("Trip", goal.name)
        assertEquals(usd(1_200), goal.target)
        assertEquals(GoalTracking.VIRTUAL_ENVELOPE, goal.tracking)
        assertTrue(goal.targetDate > PlanTestData.today)
    }

    @Test
    fun budgetsShowPaceAndAddASuggestion() {
        val saved = mutableListOf<Budget>()
        show { BudgetsScreen(PlanTestData.ready(), onSave = { saved += it }, onDelete = {}, onBack = {}) }

        compose.onNodeWithTag("$BUDGET_TAG-groceries").assertIsDisplayed()
        compose.onNodeWithTag("$SUGGESTION_ADD_TAG-dining_out").performScrollTo().performClick()
        compose.onNodeWithTag(BUDGET_SAVE_TAG).performClick()
        assertEquals(listOf(Budget("dining_out", usd(200))), saved)
    }

    @Test
    fun duesListThePartlyPaidCardBillWithItsWarning() {
        show { DuesScreen(PlanTestData.ready(), onBack = {}) }

        compose.waitUntil { compose.onAllNodesWithText("Minimum due").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithText("Overdue").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("Minimum due").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("interest", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun subscriptionsShowTheYearlyCostAndHowToCancel() {
        show { SubscriptionsScreen(PlanTestData.ready(), onBack = {}) }

        compose.onNodeWithText("StreamCo").assertIsDisplayed()
        compose.onAllNodesWithText("Every month").assertCountEquals(3)
        compose.onNodeWithText("How to cancel").performScrollTo().performClick()
        compose.onNodeWithText("Account or Subscription", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun affordAnswersAndCoolsOff() {
        val cooled = mutableListOf<Money>()
        show {
            AffordScreen(
                PlanTestData.ready(),
                goalId = "trip",
                actions = AffordActions(onCoolOff = { _, price, _ -> cooled += price }),
                onBack = {},
            )
        }

        compose.onNodeWithTag(AFFORD_AMOUNT_TAG).performTextInput("100")
        compose.waitUntil { compose.onAllNodesWithText("Fits").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(AFFORD_COOL_TAG).performScrollTo().performClick()
        assertEquals(listOf(usd(100)), cooled)
        compose.onNodeWithText("Added to your cooling-off list", substring = true).assertIsDisplayed()
    }

    @Test
    fun coolingOffAsksAgainAfter48Hours() {
        val decided = mutableListOf<Pair<String, WishStatus>>()
        show {
            CoolingOffScreen(
                PlanTestData.ready(),
                CoolingOffActions(onDecide = { id, status -> decided += id to status }),
                onBack = {},
                now = { PlanTestData.now },
            )
        }

        compose.onNodeWithText("Still want it?").assertIsDisplayed()
        compose.onNodeWithText("I'll ask again once 48 hours have passed.").assertIsDisplayed()
        compose.onNodeWithTag("$WISH_DROP_TAG-w2").performScrollTo().performClick()
        assertEquals(listOf("w2" to WishStatus.DROPPED), decided)
    }
}
