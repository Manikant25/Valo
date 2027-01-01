package com.manikant.valo.feature.home.impl

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.NotSpentSummary
import com.manikant.valo.core.data.home.OwnNameAsk
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.feedback.NUMBER_LOOKS_WRONG_SAVE_TAG
import com.manikant.valo.core.ui.feedback.NUMBER_LOOKS_WRONG_TAG
import com.manikant.valo.core.ui.feedback.numberLooksWrongProblemTag
import com.manikant.valo.core.ui.feedback.numberLooksWrongTargetTag
import com.manikant.valo.core.ui.share.SHARE_CHART_AMOUNTS_TAG
import com.manikant.valo.core.ui.share.SHARE_CHART_NAMES_TAG
import com.manikant.valo.feature.home.impl.coverage.COVERAGE_SCREEN_TAG
import com.manikant.valo.feature.home.impl.coverage.CoverageScreen
import com.manikant.valo.feature.home.impl.coverage.CoverageUiState
import com.manikant.valo.feature.home.impl.trends.TRENDS_CARD_TAG
import com.manikant.valo.feature.home.impl.trends.TrendsPreviewData
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** H-01 and H-03 in their loading, empty and data states, with the privacy eye on and off. */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var coverageOpened = 0
    private var settingsOpened = 0
    private val reported = mutableListOf<Pair<ReportSubject, NumberProblem>>()
    private val ownNameAnswers = mutableListOf<Pair<String, Boolean>>()

    private var trendsOpened = 0

    private fun show(state: HomeUiState, hidden: Boolean = false, withDeveloperEntry: Boolean = false) {
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalPrivacyMode provides hidden) {
                    HomeScreen(
                        state = state,
                        onOpenCoverage = { coverageOpened++ },
                        onReportNumber = { subject, problem -> reported += subject to problem },
                        onOpenSettings = { settingsOpened++ },
                        developerEntry = if (withDeveloperEntry) ({ Text(DEVELOPER) }) else null,
                        onAnswerOwnName = { name, isOwn -> ownNameAnswers += name to isOwn },
                        onOpenTrends = { trendsOpened++ },
                    )
                }
            }
        }
    }

    @Test
    fun theTrendsCardShowsTheHotTrendSwitchesByDotAndOpensTrends() {
        val snapshot = HomePreviewData.snapshot.copy(trends = TrendsPreviewData.view)
        show(HomeUiState.Ready(snapshot, SafeToSpend.NotAvailableYet))
        compose.onNodeWithTag(TRENDS_CARD_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("You're 18% ahead of your usual pace").assertIsDisplayed()
        compose.onNodeWithText("TODAY'S TREND").assertIsDisplayed()

        compose.onNodeWithContentDescription("Show trend 2 of 4").performClick()
        compose.onNodeWithText("Eating out is up 42% this month").assertIsDisplayed()

        compose.onNodeWithText("See all trends").performClick()
        assertEquals(1, trendsOpened)
    }

    @Test
    fun trendAmountsAreMaskedInPrivacyMode() {
        val snapshot = HomePreviewData.snapshot.copy(trends = TrendsPreviewData.view)
        show(HomeUiState.Ready(snapshot, SafeToSpend.NotAvailableYet), hidden = true)
        compose.onNodeWithTag(TRENDS_CARD_TAG).performScrollTo()
        compose.onNodeWithText("₹ •••• spent so far this month", substring = true).assertIsDisplayed()
    }

    @Test
    fun withNoTrendButAMonthToCompareTheCardStaysQuietAndOpensTrends() {
        val quiet = TrendsPreviewData.view.copy(trends = emptyList())
        show(HomeUiState.Ready(HomePreviewData.snapshot.copy(trends = quiet), SafeToSpend.NotAvailableYet))
        compose.onNodeWithTag(TRENDS_CARD_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Nothing stands out today").assertIsDisplayed()
        compose.onNodeWithText("See the charts").performClick()
        assertEquals(1, trendsOpened)
    }

    @Test
    fun withNothingToCompareThereIsNoCard() {
        val none = TrendsPreviewData.view.copy(trends = emptyList(), pace = null)
        show(HomeUiState.Ready(HomePreviewData.snapshot.copy(trends = none), SafeToSpend.NotAvailableYet))
        compose.onNodeWithTag(TRENDS_CARD_TAG).assertDoesNotExist()
    }

    @Test
    fun noTrendsNoCard() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))
        compose.onNodeWithTag(TRENDS_CARD_TAG).assertDoesNotExist()
    }

    /** The theme lives in Settings now: no Appearance card on Home, empty or not (#243 QA-45). */
    @Test
    fun homeHasNoAppearanceCard() {
        show(HomeUiState.Empty)
        compose.onNodeWithText("Appearance").assertDoesNotExist()
        compose.onNodeWithText("Dark").assertDoesNotExist()
    }

    @Test
    fun aNumberThatLooksWrongIsReportedByNameAndMonthOnly() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(NUMBER_LOOKS_WRONG_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(NUMBER_LOOKS_WRONG_SAVE_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(numberLooksWrongTargetTag(2)).performClick()
        compose.onNodeWithTag(numberLooksWrongProblemTag(NumberProblem.WRONG_AMOUNT)).performScrollTo().performClick()
        compose.onNodeWithTag(NUMBER_LOOKS_WRONG_SAVE_TAG).performClick()

        assertEquals(listOf(ReportSubject.total(HomeTotals.OWED, "2026-12") to NumberProblem.WRONG_AMOUNT), reported)
        compose.onNodeWithTag(HOME_REPORT_SAVED_TAG).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun isThisYouAsksAboutTheNameAndSendsTheAnswer() {
        val question = OwnNameAsk("ARJUN K MEHTA", Money.ofMajor(70_000, Currency.INR), payments = 2)
        show(HomeUiState.Ready(HomePreviewData.snapshot.copy(ownNameQuestion = question), SafeToSpend.NotAvailableYet))

        compose.onNodeWithText("Is ARJUN K MEHTA you?").assertIsDisplayed()
        compose.onNodeWithText("2 payments to this name:").assertIsDisplayed()
        compose.onNodeWithTag(OWN_NAME_NO_TAG).performClick()
        compose.onNodeWithTag(OWN_NAME_YES_TAG).performClick()

        assertEquals(listOf("ARJUN K MEHTA" to false, "ARJUN K MEHTA" to true), ownNameAnswers)
    }

    @Test
    fun investedAndMovedShowUnderSpentOnlyWhenThereAreSome() {
        val notSpent = NotSpentSummary(invested = Money.ofMajor(10_000, Currency.INR), movedOut = null)
        show(HomeUiState.Ready(HomePreviewData.snapshot.copy(notSpent = notSpent), SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(INVESTED_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Invested, not spent", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(MOVED_OUT_TAG).assertDoesNotExist()
    }

    @Test
    fun noQuestionNoCard() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(OWN_NAME_CARD_TAG).assertDoesNotExist()
    }

    @Test
    fun loadingShowsSkeletonsAndNoNumbers() {
        show(HomeUiState.Loading)

        compose.onAllNodesWithContentDescription("Loading").assertCountEquals(SKELETON_CARDS)
        compose.onNodeWithTag(REALLY_YOURS_TAG).assertDoesNotExist()
        compose.onNodeWithTag(HOME_EMPTY_TAG).assertDoesNotExist()
    }

    @Test
    fun emptyExplainsWhatWillAppearAndLeadsToTheDeveloperScreens() {
        show(HomeUiState.Empty, withDeveloperEntry = true)

        compose.onNodeWithTag(HOME_EMPTY_TAG).assertIsDisplayed()
        compose.onNodeWithText("Nothing to show yet").assertIsDisplayed()
        compose.onNodeWithText(DEVELOPER).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(SPENT_TAG).assertDoesNotExist()
    }

    @Test
    fun dataShowsTheMoneyMap() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithText("December so far").assertIsDisplayed()
        compose.onNodeWithText("₹1,21,840", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Not available yet", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Not known yet", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("₹23,480", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("92% of spending accounted for", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Due 23 Dec", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Bill paid", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Rent", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2 more categories", useUnmergedTree = true).assertExists()
    }

    @Test
    fun aCardWithNoStatementInCreditOwesAnAmountNotKnownYet() {
        val snapshot = HomePreviewData.snapshot
        val card = snapshot.owed.accounts.first().copy(outstanding = null, anchored = false)
        val owed = snapshot.owed.copy(accounts = listOf(card) + snapshot.owed.accounts.drop(1))
        show(HomeUiState.Ready(snapshot.copy(owed = owed), SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(OWED_TAG).performScrollTo()
        compose.onNodeWithText(NOT_KNOWN_NOTE, substring = true, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Import a statement so I can include", substring = true).assertDoesNotExist()
    }

    @Test
    fun theCoverageMeterOpensTheUnexplainedList() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(COVERAGE_TAG).performScrollTo().performClick()

        assertEquals(1, coverageOpened)
    }

    @Test
    fun safeToSpendShowsItsAmountWhenAvailable() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, HomePreviewData.safeToSpendAvailable))

        compose.onNodeWithText("₹1,480", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Until payday on 31 Dec", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Not available yet", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun whileTheModelReadsHomeSaysHowManyMessagesAreLeft() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet, stillReading = 42))

        compose.onNodeWithText("Still reading 42 messages, so these figures may change", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun withNothingLeftToReadTheLineIsGone() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(STILL_READING_TAG).assertDoesNotExist()
    }

    @Test
    fun aPastMonthSaysSo() {
        show(HomeUiState.Ready(HomePreviewData.pastMonthSnapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithText("Spent in November", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("No cards or pay-later accounts yet.", useUnmergedTree = true).assertExists()
    }

    @Test
    fun whereItWentCanBeSharedAsAPicture() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(CATEGORIES_SHARE_TAG).performScrollTo().performClick()

        compose.onNodeWithText("Share this chart").assertExists()
        compose.onNodeWithTag(SHARE_CHART_AMOUNTS_TAG).assertIsOff()
        // Categories aren't names: nothing to hide but the amounts.
        compose.onNodeWithTag(SHARE_CHART_NAMES_TAG).assertDoesNotExist()
    }

    @Test
    fun thePrivacyEyeMasksEveryAmount() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, HomePreviewData.safeToSpendAvailable), hidden = true)

        listOf("₹1,21,840", "₹84,300", "₹23,480", "₹14,250", "₹9,000", "₹1,480").forEach { amount ->
            compose.onAllNodesWithText(amount, substring = true, useUnmergedTree = true).assertCountEquals(0)
        }
        compose.onAllNodesWithText("₹ ••••", useUnmergedTree = true).fetchSemanticsNodes().let {
            assert(it.size > MASKED_AT_LEAST) { "only ${it.size} masked amounts" }
        }
    }

    @Test
    fun coverageListsWhereMoneyWentUnexplained() {
        compose.setContent {
            ValoTheme {
                CoverageScreen(
                    state = CoverageUiState.Ready(HomePreviewData.snapshot.period, HomePreviewData.snapshot.coverage),
                    onBack = {},
                )
            }
        }

        compose.onNodeWithTag(COVERAGE_SCREEN_TAG).assertIsDisplayed()
        compose.onNodeWithText("92% accounted for", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Cash", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("₹1,600", useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText("Estimate", useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun coverageWithNothingUnexplainedSaysSo() {
        compose.setContent {
            ValoTheme {
                CoverageScreen(
                    state = CoverageUiState.Ready(
                        HomePreviewData.pastMonthSnapshot.period,
                        HomePreviewData.pastMonthSnapshot.coverage,
                    ),
                    onBack = {},
                )
            }
        }

        compose.onNodeWithText("Everything is accounted for").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aForeignHomeCurrencyWithNoRateShowsTheRupeesNeverAEuroZero() {
        show(HomeUiState.Ready(HomePreviewData.noRateSnapshot, HomePreviewData.safeToSpendIncomplete))

        compose.onAllNodesWithText("€0", substring = true).assertCountEquals(0)
        compose.onNodeWithText("62 payments with no exchange rate to EUR yet").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("No exchange rate to EUR yet").assertCountEquals(2)
        compose.onNodeWithText("Incomplete").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Held, no exchange rate").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(NO_RATE_BANNER_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("There's no exchange rate from INR to EUR", substring = true).assertIsDisplayed()

        compose.onNodeWithText("Turn on daily rates").performScrollTo().performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun amountsWithNoRateAreMaskedByThePrivacyEyeToo() {
        show(HomeUiState.Ready(HomePreviewData.noRateSnapshot, HomePreviewData.safeToSpendIncomplete), hidden = true)

        compose.onAllNodesWithText("23,480", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("1,21,210", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("121,210", substring = true).assertCountEquals(0)
    }

    @Test
    fun withDailyRatesOnACurrencyTheyLackIsNamedWithoutTheSwitch() {
        show(
            HomeUiState.Ready(
                HomePreviewData.partlyConvertedSnapshot,
                HomePreviewData.safeToSpendPartlyConverted,
                dailyRatesOn = true,
            ),
        )

        compose.onNodeWithText("The daily rates have no rate for AED yet", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("Turn on daily rates").assertCountEquals(0)
        // Spent, Really yours and safe to spend each say what they left out.
        compose.onAllNodesWithTag(NOT_COUNTED_TAG).assertCountEquals(3)
        compose.onNodeWithText("Balances with no exchange rate aren't included", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun everythingConvertedShowsNoBannerOrNotCountedLine() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, HomePreviewData.safeToSpendAvailable))

        compose.onAllNodesWithTag(NO_RATE_BANNER_TAG).assertCountEquals(0)
        compose.onAllNodesWithTag(NOT_COUNTED_TAG).assertCountEquals(0)
    }

    @Test
    fun refundsOfEarlierPurchasesAreSaidBesideSpent() {
        // #243 QA-07: a refund of last month's purchase can take Spent below zero; Home says why.
        val refund = Money.ofMajor(375, Currency.INR)
        val snapshot = HomePreviewData.snapshot.let {
            it.copy(spent = it.spent.copy(total = -refund, earlierRefunds = refund))
        }
        show(HomeUiState.Ready(snapshot, HomePreviewData.safeToSpendAvailable))

        compose.onNodeWithTag(EARLIER_REFUNDS_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Includes refunds of earlier purchases").assertIsDisplayed()
    }

    @Test
    fun noEarlierRefundsLineWithoutThem() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, HomePreviewData.safeToSpendAvailable))
        compose.onAllNodesWithTag(EARLIER_REFUNDS_TAG).assertCountEquals(0)
    }

    @Test
    fun safeToSpendSaysWhatItKeptBack() {
        // #243 QA-16: the goals' savings and the safety buffer are named beside the number.
        val kept = SafeToSpend.Available(
            today = Money.ofMajor(1_200, Currency.INR),
            payday = LocalDate(2026, 12, 31),
            goalSavings = Money.ofMajor(10_000, Currency.INR),
            buffer = Money.ofMajor(20_000, Currency.INR),
        )
        show(HomeUiState.Ready(HomePreviewData.snapshot, kept))

        // The safe-to-spend section reads as one node; its rows are inside it.
        compose.onNodeWithTag(SAFE_GOAL_SAVINGS_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(SAFE_BUFFER_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Kept for goals", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Safety buffer", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun safeToSpendWithoutSetAsidesShowsNoSuchRows() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, HomePreviewData.safeToSpendAvailable))
        compose.onAllNodesWithTag(SAFE_GOAL_SAVINGS_TAG, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag(SAFE_BUFFER_TAG, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun coverageWithSpendingLeftOutIsNeverAllAccountedFor() {
        compose.setContent {
            ValoTheme {
                CoverageScreen(
                    state = CoverageUiState.Ready(
                        HomePreviewData.noRateSnapshot.period,
                        HomePreviewData.noRateSnapshot.coverage,
                    ),
                    onBack = {},
                )
            }
        }

        compose.onNodeWithText("Spent, no exchange rate").assertIsDisplayed()
        compose.onAllNodesWithText("Everything is accounted for").assertCountEquals(0)
    }

    private companion object {
        const val DEVELOPER = "Developer"
        const val NOT_KNOWN_NOTE = "Some cards have no statement yet"
        const val SKELETON_CARDS = 4

        /** Really yours, its holdings, Spent, the channels, categories, Owed and safe to spend. */
        const val MASKED_AT_LEAST = 15
    }
}
