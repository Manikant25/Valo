package com.manikant.valo.feature.home.impl.coverage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.home.CoverageSummary
import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.domain.engines.DateRange
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What H-03 shows. */
internal sealed interface CoverageUiState {
    data object Loading : CoverageUiState

    data object Empty : CoverageUiState

    data class Ready(val period: DateRange, val coverage: CoverageSummary) : CoverageUiState
}

/** H-03 reads the same cached snapshot as Home, so it opens with no work to do. */
internal class CoverageViewModel(home: HomeRepository) : ViewModel() {

    val state: StateFlow<CoverageUiState> = home.home
        .map { it.toCoverageState() }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = home.home.value.toCoverageState(),
        )

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

private fun HomeState.toCoverageState(): CoverageUiState = when (this) {
    HomeState.Loading -> CoverageUiState.Loading
    HomeState.Empty -> CoverageUiState.Empty
    is HomeState.Ready -> CoverageUiState.Ready(snapshot.period, snapshot.coverage)
}
