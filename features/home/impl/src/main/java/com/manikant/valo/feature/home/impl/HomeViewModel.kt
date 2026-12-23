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

    data class Ready(val snapshot: HomeSnapshot, val safeToSpend: SafeToSpend) : HomeUiState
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
    ) { snapshot, safe -> snapshot.toUiState(safe) }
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

private fun HomeState.toUiState(safeToSpend: SafeToSpend): HomeUiState = when (this) {
    HomeState.Loading -> HomeUiState.Loading
    HomeState.Empty -> HomeUiState.Empty
    is HomeState.Ready -> HomeUiState.Ready(snapshot, safeToSpend)
}
