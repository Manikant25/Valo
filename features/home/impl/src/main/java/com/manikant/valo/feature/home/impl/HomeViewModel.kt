package com.manikant.valo.feature.home.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.HomeSnapshot
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.datastore.dailyRates
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import com.manikant.valo.core.datastore.theme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What H-01 shows. */
internal sealed interface HomeUiState {
    /** The ledger hasn't been read yet: skeletons. */
    data object Loading : HomeUiState

    /** Nothing captured yet. */
    data object Empty : HomeUiState

    data class Ready(
        val snapshot: HomeSnapshot,
        val safeToSpend: SafeToSpend,
        /** Daily exchange rates are on (T-12): amounts with no rate then lack one the rate file doesn't have. */
        val dailyRatesOn: Boolean = false,
        /** Messages the on-device model is still reading: the figures may still change (QA-33). */
        val stillReading: Int = 0,
    ) : HomeUiState {
        /**
         * The currencies some amount on Home has no exchange rate for, by code: left out of the
         * totals and shown in their own currency (#243 QA-06, QA-29).
         */
        val currenciesWithoutRate: List<String>
            get() {
                val safe = when (safeToSpend) {
                    is SafeToSpend.Available -> safeToSpend.notCounted
                    is SafeToSpend.Incomplete -> safeToSpend.balances + safeToSpend.dues
                    SafeToSpend.NotAvailableYet -> emptyList()
                }
                val amounts = snapshot.spent.notCounted + snapshot.owed.notCounted +
                    snapshot.reallyYours.notCounted + snapshot.coverage.notConverted + safe
                return amounts.map { it.currency.code }.distinct().sorted()
            }
    }
}

/**
 * Home's state: the money map from [HomeRepository] (already worked out, often during the splash)
 * with safe-to-spend beside it, plus the theme choice, which can be tried here until Settings
 * (T-01) has it. "Does a number look wrong?" saves a beta report through [reports]: the kind of
 * problem and which total, never the amount.
 */
internal class HomeViewModel(
    private val preferences: AppPreferencesRepository,
    home: HomeRepository,
    safeToSpend: SafeToSpendSource,
    private val reports: NumberReportStore,
) : ViewModel() {

    /** Starts from the snapshot already in memory, so a warm Home never flashes its skeletons. */
    val state: StateFlow<HomeUiState> = combine(
        home.home,
        safeToSpend.safeToSpend.onStart { emit(SafeToSpend.NotAvailableYet) },
        preferences.dailyRates.onStart { emit(false) },
        home.stillReading.onStart { emit(0) },
    ) { snapshot, safe, dailyRates, reading -> snapshot.toUiState(safe, dailyRates, reading) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = home.home.value.toUiState(SafeToSpend.NotAvailableYet),
        )

    /** `null` until preferences are read, so the picker never shows a wrong selection. */
    val theme: StateFlow<ThemePreference?> = preferences.theme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), initialValue = null)

    fun onThemeSelected(theme: ThemePreference) {
        viewModelScope.launch { preferences.setTheme(theme) }
    }

    fun onReportNumber(subject: ReportSubject, problem: NumberProblem) {
        viewModelScope.launch { reports.record(problem, subject) }
    }

    private companion object {
        /** Survives a configuration change without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

private fun HomeState.toUiState(
    safeToSpend: SafeToSpend,
    dailyRates: Boolean = false,
    stillReading: Int = 0,
): HomeUiState = when (this) {
    HomeState.Loading -> HomeUiState.Loading
    HomeState.Empty -> HomeUiState.Empty
    is HomeState.Ready -> HomeUiState.Ready(snapshot, safeToSpend, dailyRates, stillReading)
}
