package com.manikant.valo.core.data.money

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class HomeCurrencyTest {

    @Test
    fun theRegionsCurrencyIsTheDefault() {
        mapOf(
            "en-IN" to "INR",
            "hi-IN" to "INR",
            "en-US" to "USD",
            "en-GB" to "GBP",
            "de-DE" to "EUR",
            "ja-JP" to "JPY",
            "ar-KW" to "KWD",
            "pt-BR" to "BRL",
            "sw-KE" to "KES",
        ).forEach { (tag, code) ->
            assertEquals(tag, Currency.of(code), HomeCurrencies.forLocale(Locale.forLanguageTag(tag)))
        }
    }

    @Test
    fun aLocaleWithoutARegionFallsBackInsteadOfAssumingRupees() {
        assertEquals(HomeCurrencies.FALLBACK, HomeCurrencies.forLocale(Locale.forLanguageTag("en")))
        assertEquals(Currency.USD, HomeCurrencies.FALLBACK)
    }

    @Test
    fun theLocaleSourceReadsTheDeviceLocaleEachTime() = runTest {
        var locale = Locale.forLanguageTag("en-IN")
        val source = LocaleHomeCurrency { locale }
        assertEquals(Currency.INR, source.homeCurrency())
        locale = Locale.forLanguageTag("fr-FR")
        assertEquals(Currency.EUR, source.homeCurrency())
    }

    @Test
    fun theUsersChoiceWinsOverTheRegion() = runTest {
        val preferences = FakePreferences()
        val source = PreferencesHomeCurrency(preferences, DeviceCountries { listOf("gb") }) {
            Locale.forLanguageTag("en-IN")
        }
        assertEquals(Currency.GBP, source.homeCurrency())
        preferences.setHomeCurrency(Currency.INR)
        assertEquals(Currency.INR, source.homeCurrency())
        preferences.setHomeCurrency(Currency.JPY)
        assertEquals(Currency.JPY, source.homeCurrency())
    }

    @Test
    fun theSimCountryWinsOverTheDisplayLanguage() = runTest {
        // An Indian SIM in a phone set to British English: the money is in rupees.
        val source = PreferencesHomeCurrency(FakePreferences(), DeviceCountries { listOf("in", "in") }) {
            Locale.forLanguageTag("en-GB")
        }
        assertEquals(Currency.INR, source.homeCurrency())
    }

    @Test
    fun theNetworkCountryIsUsedWhenTheSimNamesNone() = runTest {
        val source = PreferencesHomeCurrency(FakePreferences(), DeviceCountries { listOf("zz", "ke") }) {
            Locale.forLanguageTag("en-US")
        }
        assertEquals(Currency.of("KES"), source.homeCurrency())
    }

    @Test
    fun withoutASimOrNetworkTheDisplayRegionDecides() = runTest {
        val source = PreferencesHomeCurrency(FakePreferences(), DeviceCountries.NONE) {
            Locale.forLanguageTag("de-DE")
        }
        assertEquals(Currency.EUR, source.homeCurrency())
    }

    @Test
    fun countryCodesMapToTheirCurrency() {
        assertEquals(Currency.INR, HomeCurrencies.forCountry("in"))
        assertEquals(Currency.GBP, HomeCurrencies.forCountry("GB"))
        assertEquals(Currency.JPY, HomeCurrencies.forCountry("jp"))
        assertEquals(null, HomeCurrencies.forCountry(""))
        assertEquals(null, HomeCurrencies.forCountry("zz"))
        assertEquals(null, HomeCurrencies.forCountry("india"))
    }

    private class FakePreferences : AppPreferencesRepository {
        private val stored = MutableStateFlow(AppPreferences())
        override val preferences: Flow<AppPreferences> = stored
        override suspend fun setTheme(theme: ThemePreference) = Unit
        override suspend fun setAppLockEnabled(enabled: Boolean) = Unit
        override suspend fun setLockTimeout(timeout: LockTimeout) = Unit
        override suspend fun setBlockScreenshots(enabled: Boolean) = Unit
        override suspend fun setPrivacyMode(enabled: Boolean) = Unit

        override suspend fun setDailyRates(enabled: Boolean) = Unit

        override suspend fun setReadAnswersAloud(enabled: Boolean) = Unit
        override suspend fun setNumberingStyle(style: NumberingStyle?) = Unit
        override suspend fun setRegionPacks(ids: Set<String>?) = Unit
        override suspend fun setHomeCurrency(currency: Currency?) = stored.update { it.copy(homeCurrency = currency) }
        override suspend fun setOnboardingStep(step: OnboardingStep) = Unit
        override suspend fun completeOnboarding() = Unit
    }
}
