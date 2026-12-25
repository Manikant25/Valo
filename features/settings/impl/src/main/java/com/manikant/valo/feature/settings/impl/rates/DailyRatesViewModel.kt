package com.manikant.valo.feature.settings.impl.rates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.fx.DailyRates
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.dailyRates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** The daily exchange-rates switch, and the day of the latest rates downloaded (`null`: none yet). */
data class DailyRatesUiState(val on: Boolean = false, val latestDay: LocalDate? = null)

/**
 * T-12's daily exchange rates: the switch, and when the rates it downloads are from ([latestDay]:
 * the day of the latest downloaded rates, from [DailyRates.rates]).
 */
class DailyRatesViewModel(private val preferences: AppPreferencesRepository, latestDay: Flow<LocalDate?>) :
    ViewModel() {

    val state: StateFlow<DailyRatesUiState> = combine(
        preferences.dailyRates,
        latestDay.onStart { emit(null) }.catch { emit(null) },
    ) { on, latest -> DailyRatesUiState(on, latest) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DailyRatesUiState())

    fun setOn(on: Boolean) {
        viewModelScope.launch { preferences.setDailyRates(on) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
