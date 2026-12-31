package com.manikant.valo.feature.home.impl

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.feature.home.impl.coverage.CoverageUiState
import com.manikant.valo.feature.home.impl.coverage.CoverageViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val preferences = FakePreferences(AppPreferences(theme = ThemePreference.Light))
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
    fun showsTheStoredThemeAndSavesANewChoice() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.theme.collect {} }
        assertEquals(ThemePreference.Light, viewModel.theme.value)

        viewModel.onThemeSelected(ThemePreference.Dark)

        assertEquals(ThemePreference.Dark, preferences.stored.value.theme)
        assertEquals(ThemePreference.Dark, viewModel.theme.value)
    }

    /** The picker's `null` and default states are display-only: only a tap may write the theme. */
    @Test
    fun readingTheThemeNeverWritesIt() = runTest {
        val viewModel = viewModel()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.theme.collect {} }
        preferences.stored.update { it.copy(theme = ThemePreference.System) }
        collector.cancel()

        assertEquals(emptyList<ThemePreference>(), preferences.themeWrites)
    }

    @Test
    fun aNumberReportSavesOnlyTheProblemAndTheTotal() = runTest {
        val subject = ReportSubject.total(HomeTotals.SPENT, "2026-12")

        viewModel().onReportNumber(subject, NumberProblem.DUPLICATE)

        assertEquals(listOf(NumberProblem.DUPLICATE to subject), reports.reports.value.map { it.problem to it.subject })
    }
}
