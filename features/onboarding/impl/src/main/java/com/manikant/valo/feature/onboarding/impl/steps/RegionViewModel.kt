package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.data.regions.BankingRegions
import com.manikant.valo.core.datastore.AppPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** O-01's choices: the countries the user banks in, the home currency, and the country search. */
internal data class RegionUiState(
    val suggested: List<String> = emptyList(),
    val chosen: List<String> = emptyList(),
    val query: String = "",
    /** Countries matching [query] by code (the screen matches names too). */
    val all: List<String> = emptyList(),
    val withPack: Set<String> = emptySet(),
    val currency: Currency? = null,
    /** The currencies of the chosen countries, then the fallback: the one-tap choices. */
    val currencyChoices: List<Currency> = emptyList(),
    /** The user picked [currency] themselves, so choosing countries no longer changes it. */
    val currencyPicked: Boolean = false,
)

/**
 * O-01 Language and region (APP_SPEC §4). English is the only language for now, so there is no
 * language to choose. Countries start from what the phone suggests (or what was saved before a
 * restart); the home currency follows the first chosen country until the user picks one.
 * [save] writes the packs and currency to the preferences and the countries to the profile.
 */
internal class RegionViewModel(
    private val regions: BankingRegions,
    private val preferences: AppPreferencesRepository,
    private val profile: UserProfileRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(RegionUiState())
    val state: StateFlow<RegionUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val suggested = regions.suggestedCountries()
            val saved = profile.current().bankingCountries
            val chosen = saved.ifEmpty { suggested.take(1) }
            val storedCurrency = preferences.preferences.first().homeCurrency
            _state.value = RegionUiState(
                suggested = suggested,
                chosen = chosen,
                all = regions.allCountries(),
                withPack = regions.allCountries().filterTo(mutableSetOf(), regions::hasPack),
                currencyPicked = storedCurrency != null,
            ).withCurrency(storedCurrency)
        }
    }

    fun toggleCountry(country: String) = _state.update { state ->
        val chosen = if (country in state.chosen) state.chosen - country else state.chosen + country
        state.copy(chosen = chosen).withCurrency(state.currency.takeIf { state.currencyPicked })
    }

    fun search(query: String) = _state.update { it.copy(query = query) }

    fun pickCurrency(currency: Currency) = _state.update { it.copy(currencyPicked = true).withCurrency(currency) }

    fun save() {
        val state = _state.value
        viewModelScope.launch {
            preferences.setRegionPacks(regions.packsFor(state.chosen))
            state.currency?.let { preferences.setHomeCurrency(it) }
            profile.update { it.copy(bankingCountries = state.chosen) }
        }
    }

    private fun RegionUiState.withCurrency(picked: Currency?): RegionUiState {
        val choices = (chosen.mapNotNull(regions::currencyFor) + regions.fallbackCurrency()).distinctBy { it.code }
        val currency = picked ?: choices.first()
        return copy(currency = currency, currencyChoices = (choices + currency).distinctBy { it.code })
    }
}
