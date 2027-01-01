package com.manikant.valo.feature.home.impl

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.core.data.home.OwnNameAsk
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.feature.home.impl.coverage.CoverageUiState
import com.manikant.valo.feature.home.impl.coverage.CoverageViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val preferences = FakePreferences(AppPreferences())
    private val home = FakeHomeRepository()
    private val safeToSpend = FakeSafeToSpendSource()
    private val reports = FakeNumberReportStore()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = HomeViewModel(preferences, home, safeToSpend, reports)

    @Test
    fun loadingThenEmptyThenTheMoneyMap() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(HomeUiState.Loading, viewModel.state.value)

        home.home.value = HomeState.Empty
        assertEquals(HomeUiState.Empty, viewModel.state.value)

        home.home.value = HomeState.Ready(HomePreviewData.snapshot)
        assertEquals(
            HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet),
            viewModel.state.value,
        )
    }

    @Test
    fun theMessagesStillBeingReadReachHome() = runTest {
        home.home.value = HomeState.Ready(HomePreviewData.snapshot)
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        home.stillReading.value = 42
        assertEquals(42, (viewModel.state.value as HomeUiState.Ready).stillReading)

        home.stillReading.value = 0
        assertEquals(0, (viewModel.state.value as HomeUiState.Ready).stillReading)
    }

    @Test
    fun answeringIsThisYouHidesTheQuestionAndKeepsTheAnswer() = runTest {
        val asked = HomePreviewData.snapshot.copy(
            ownNameQuestion = OwnNameAsk("ARJUN K MEHTA", Money.ofMajor(70_000, Currency.INR), payments = 2),
        )
        home.home.value = HomeState.Ready(asked)
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(asked.ownNameQuestion, (viewModel.state.value as HomeUiState.Ready).snapshot.ownNameQuestion)

        viewModel.onAnswerOwnName("ARJUN K MEHTA", isOwn = true)
        advanceUntilIdle()

        assertEquals(null, (viewModel.state.value as HomeUiState.Ready).snapshot.ownNameQuestion)
        assertEquals(listOf("ARJUN K MEHTA" to true), home.ownNameAnswers)
    }

    /** After the splash loaded the snapshot, Home's first frame already has it: no skeleton flash. */
    @Test
    fun startsFromTheSnapshotAlreadyInMemory() {
        home.home.value = HomeState.Ready(HomePreviewData.snapshot)

        val viewModel = viewModel()

        assertEquals(
            HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet),
            viewModel.state.value,
        )
    }

    @Test
    fun safeToSpendShowsWhenTheEngineHasANumber() = runTest {
        home.home.value = HomeState.Ready(HomePreviewData.snapshot)
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        val available = SafeToSpend.Available(Money.ofMajor(1_480, Currency.INR), payday = null)
        safeToSpend.safeToSpend.value = available

        assertEquals(HomeUiState.Ready(HomePreviewData.snapshot, available), viewModel.state.value)
    }

    @Test
    fun theDailyRatesSwitchReachesHome() = runTest {
        home.home.value = HomeState.Ready(HomePreviewData.snapshot)
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(false, (viewModel.state.value as HomeUiState.Ready).dailyRatesOn)

        preferences.setDailyRates(true)

        assertEquals(true, (viewModel.state.value as HomeUiState.Ready).dailyRatesOn)
    }

    @Test
    fun currenciesWithoutARateAreGatheredFromEveryCard() {
        val ready = HomeUiState.Ready(HomePreviewData.noRateSnapshot, HomePreviewData.safeToSpendIncomplete)
        assertEquals(listOf("INR"), ready.currenciesWithoutRate)
        val partly = HomeUiState.Ready(HomePreviewData.partlyConvertedSnapshot, HomePreviewData.safeToSpendAvailable)
        assertEquals(listOf("AED"), partly.currenciesWithoutRate)
        val converted = HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet)
        assertEquals(emptyList<String>(), converted.currenciesWithoutRate)
    }

    @Test
    fun coverageReadsTheSameSnapshot() = runTest {
        home.home.value = HomeState.Ready(HomePreviewData.snapshot)
        val viewModel = CoverageViewModel(home)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        assertEquals(
            CoverageUiState.Ready(HomePreviewData.snapshot.period, HomePreviewData.snapshot.coverage),
            viewModel.state.value,
        )
        home.home.value = HomeState.Empty
        assertEquals(CoverageUiState.Empty, viewModel.state.value)
    }

    @Test
    fun aNumberReportSavesOnlyTheProblemAndTheTotal() = runTest {
        val subject = ReportSubject.total(HomeTotals.SPENT, "2026-12")

        viewModel().onReportNumber(subject, NumberProblem.DUPLICATE)

        assertEquals(listOf(NumberProblem.DUPLICATE to subject), reports.reports.value.map { it.problem to it.subject })
    }
}
