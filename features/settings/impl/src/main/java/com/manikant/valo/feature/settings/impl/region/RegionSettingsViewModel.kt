package com.manikant.valo.feature.settings.impl.region

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.data.regions.BankingRegions
import com.manikant.valo.core.datastore.AppPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What Settings → Region and currency shows, and what the user changed on it. */
internal data class RegionSettingsState(
    val loaded: Boolean = false,
    val suggested: List<String> = emptyList(),
    val chosen: List<String> = emptyList(),
    val query: String = "",
    val all: List<String> = emptyList(),
    val withPack: Set<String> = emptySet(),
    val currency: Currency? = null,
    /** The chosen countries' currencies, the fallback and the current one: the one-tap choices. */
    val currencyChoices: List<Currency> = emptyList(),
    /** Null: amounts follow the phone's region. */
    val numbering: NumberingStyle? = null,
    /** What is stored now, to tell whether anything changed. */
    val saved: Saved = Saved(),
    /** The new choices are stored: the screen restarts Valo so every total is worked out again. */
    val restartNeeded: Boolean = false,
) {
    data class Saved(
        val chosen: List<String> = emptyList(),
        val currency: Currency? = null,
        val numbering: NumberingStyle? = null,
    )

    val changed: Boolean
        get() = loaded && (
            chosen.toSet() != saved.chosen.toSet() || currency?.code != saved.currency?.code ||
                numbering != saved.numbering
            )

    val currencyChanged: Boolean get() = loaded && currency?.code != saved.currency?.code
}

/** What the screen's controls do, passed down as one. */
internal class RegionSettingsActions(
    val onToggleCountry: (String) -> Unit = {},
    val onSearch: (String) -> Unit = {},
    val onPickCurrency: (Currency) -> Unit = {},
    val onPickNumbering: (NumberingStyle?) -> Unit = {},
    val onSave: () -> Unit = {},
)

/**
 * Settings → Region and currency (#243 QA-31, decision D5): the countries the user banks in, the
 * home currency and the number style, as onboarding O-01 set them. Saving does what O-01 does
 * (the region packs for the chosen countries, the currency, the countries in the profile), then
 * Valo restarts: the ledger is read again in the new home currency, past amounts converted with the
 * stored exchange rates (the originals are kept), and new messages are read with the new packs.
 */
internal class RegionSettingsViewModel(
    private val regions: BankingRegions,
    private val preferences: AppPreferencesRepository,
    private val profile: UserProfileRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(RegionSettingsState())
    val state: StateFlow<RegionSettingsState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val stored = preferences.preferences.first()
            val suggested = regions.suggestedCountries()
            val chosen = profile.current().bankingCountries.ifEmpty { suggested.take(1) }
            val all = regions.allCountries()
            val currency =
                stored.homeCurrency ?: (chosen.mapNotNull(regions::currencyFor) + regions.fallbackCurrency()).first()
            mutableState.value = RegionSettingsState(
                loaded = true,
                suggested = suggested,
                chosen = chosen,
                all = all,
                withPack = all.filterTo(mutableSetOf(), regions::hasPack),
                currency = currency,
                numbering = stored.numberingStyle,
                saved = RegionSettingsState.Saved(chosen, currency, stored.numberingStyle),
            ).withChoices()
        }
    }

    fun toggleCountry(country: String) = edit { state ->
        val chosen = if (country in state.chosen) state.chosen - country else state.chosen + country
        state.copy(chosen = chosen).withChoices()
    }

    fun search(query: String) = edit { it.copy(query = query) }

    fun pickCurrency(currency: Currency) = edit { it.copy(currency = currency).withChoices() }

    fun pickNumbering(style: NumberingStyle?) = edit { it.copy(numbering = style) }

    /** Stores the choices as onboarding does, then asks for the restart. Nothing when nothing changed. */
    fun save() {
        val state = mutableState.value
        if (!state.changed || state.restartNeeded) return
        viewModelScope.launch {
            preferences.setRegionPacks(regions.packsFor(state.chosen))
            state.currency?.let { preferences.setHomeCurrency(it) }
            preferences.setNumberingStyle(state.numbering)
            profile.update { it.copy(bankingCountries = state.chosen) }
            mutableState.update { it.copy(restartNeeded = true) }
        }
    }

    private fun edit(change: (RegionSettingsState) -> RegionSettingsState) = mutableState.update { state ->
        if (!state.loaded || state.restartNeeded) state else change(state)
    }

    private fun RegionSettingsState.withChoices(): RegionSettingsState {
        val choices = chosen.mapNotNull(regions::currencyFor) + regions.fallbackCurrency() +
            listOfNotNull(currency, saved.currency)
        return copy(currencyChoices = choices.distinctBy { it.code })
    }
}
