package com.manikant.valo.feature.home.impl.trends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.domain.engines.TrendsView
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What the Trends page shows. */
internal sealed interface TrendsUiState {
    data object Loading : TrendsUiState

    /** No month to compare with yet (or nothing captured this month). */
    data object NotEnoughHistory : TrendsUiState

    data class Ready(val trends: TrendsView) : TrendsUiState
}

/** The Trends page reads the trends already worked out in Home's snapshot, so it opens at once. */
internal class TrendsViewModel(home: HomeRepository) : ViewModel() {

    val state: StateFlow<TrendsUiState> = home.home
        .map { it.toTrendsState() }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = home.home.value.toTrendsState(),
        )

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

internal fun HomeState.toTrendsState(): TrendsUiState = when (this) {
    HomeState.Loading -> TrendsUiState.Loading

    HomeState.Empty -> TrendsUiState.NotEnoughHistory

    is HomeState.Ready ->
        snapshot.trends
            ?.takeIf { it.hasPage }
            ?.let(TrendsUiState::Ready)
            ?: TrendsUiState.NotEnoughHistory
}

/** There is something for the Trends page: a trend, or a month to compare this one with. */
internal val TrendsView.hasPage: Boolean get() = pace != null || trends.isNotEmpty()
