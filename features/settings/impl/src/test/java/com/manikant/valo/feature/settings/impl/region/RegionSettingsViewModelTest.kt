package com.manikant.valo.feature.settings.impl.region

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.data.regions.BankingRegions
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.model.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #243 QA-31, decision D5: region, home currency and number style can be changed after onboarding,
 * and saving does what onboarding does. Countries "AA" (a pack, euros) and "BB" (no pack, pounds)
 * are made up.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RegionSettingsViewModelTest {

    private val preferences = Preferences(AppPreferences(homeCurrency = Currency.EUR, regionPacks = setOf("aa-pack")))
    private val profile = Profile(UserProfile.EMPTY.copy(bankingCountries = listOf("AA")))

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = RegionSettingsViewModel(Regions(), preferences, profile)

    @Test
    fun opensOnWhatOnboardingStored() {
        val state = viewModel().state.value
        assertEquals(listOf("AA"), state.chosen)
        assertEquals(Currency.EUR, state.currency)
        assertEquals(null, state.numbering)
        assertFalse(state.changed)
    }

    @Test
    fun movingToAnotherCountrySwitchesPacksCurrencyAndProfileThenRestarts() {
        val viewModel = viewModel()
        viewModel.toggleCountry("BB")
        viewModel.toggleCountry("AA")
        // The new country's currency is offered; the old one stays offered, to switch back.
        assertEquals(listOf("GBP", "USD", "EUR"), viewModel.state.value.currencyChoices.map { it.code })
        viewModel.pickCurrency(Currency.GBP)
        viewModel.pickNumbering(NumberingStyle.International)
        assertTrue(viewModel.state.value.currencyChanged)

        viewModel.save()

        val stored = preferences.stored.value
        // No pack covers "BB": the packs are now none, as onboarding would set them.
        assertEquals(emptySet<String>(), stored.regionPacks)
        assertEquals(Currency.GBP, stored.homeCurrency)
        assertEquals(NumberingStyle.International, stored.numberingStyle)
        assertEquals(listOf("BB"), profile.stored.value.bankingCountries)
        assertTrue(viewModel.state.value.restartNeeded)
    }

    @Test
    fun nothingChangedSavesNothing() {
        val viewModel = viewModel()
        viewModel.toggleCountry("BB")
        viewModel.toggleCountry("BB")
        viewModel.save()
        assertFalse(viewModel.state.value.restartNeeded)
        assertEquals(0, preferences.writes)
    }

    @Test
    fun addingACountryWithAPackKeepsItsPack() {
        val viewModel = viewModel()
        viewModel.toggleCountry("BB")
        viewModel.save()
        assertEquals(setOf("aa-pack"), preferences.stored.value.regionPacks)
        // The currency wasn't touched: it stays euros.
        assertEquals(Currency.EUR, preferences.stored.value.homeCurrency)
    }

    private class Regions : BankingRegions {
        override fun suggestedCountries() = listOf("AA")

        override fun allCountries() = listOf("AA", "BB")

        override fun hasPack(country: String) = country == "AA"

        override fun packsFor(countries: Collection<String>) = if ("AA" in countries) setOf("aa-pack") else emptySet()

        override fun currencyFor(country: String): Currency? = when (country) {
            "AA" -> Currency.EUR
            "BB" -> Currency.GBP
            else -> null
        }

        override fun fallbackCurrency(): Currency = Currency.USD
    }

    private class Profile(initial: UserProfile) : UserProfileRepository {
        val stored = MutableStateFlow(initial)
        override val profile = stored

        override suspend fun current(): UserProfile = stored.value

        override suspend fun update(change: (UserProfile) -> UserProfile) = stored.update(change)

        override suspend fun forget() {
            stored.value = UserProfile.EMPTY
        }
    }

    private class Preferences(initial: AppPreferences) : AppPreferencesRepository {
        val stored = MutableStateFlow(initial)
        var writes = 0
        override val preferences = stored

        override suspend fun setNumberingStyle(style: NumberingStyle?) = write { it.copy(numberingStyle = style) }

        override suspend fun setRegionPacks(ids: Set<String>?) = write { it.copy(regionPacks = ids) }

        override suspend fun setHomeCurrency(currency: Currency?) = write { it.copy(homeCurrency = currency) }

        private fun write(change: (AppPreferences) -> AppPreferences) {
            writes++
            stored.update(change)
        }

        override suspend fun setDailyRates(enabled: Boolean) = Unit

        override suspend fun setReadAnswersAloud(enabled: Boolean) = Unit

        override suspend fun setTheme(theme: ThemePreference) = Unit

        override suspend fun setAppLockEnabled(enabled: Boolean) = Unit

        override suspend fun setLockTimeout(timeout: LockTimeout) = Unit

        override suspend fun setBlockScreenshots(enabled: Boolean) = Unit

        override suspend fun setPrivacyMode(enabled: Boolean) = Unit

        override suspend fun setOnboardingStep(step: OnboardingStep) = Unit

        override suspend fun completeOnboarding() = Unit
    }
}
