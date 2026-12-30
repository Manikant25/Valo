package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.regions.PreferencesRegionPacks
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.domain.regions.RegionPackRegistry
import com.manikant.valo.domain.regions.RegionSignals
import com.manikant.valo.packs.india.IndiaPack
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RegionPackSourceTest {

    private val registry = RegionPackRegistry(listOf(IndiaPack))

    private fun source(chosen: Set<String>?, signals: RegionSignals): PreferencesRegionPacks =
        PreferencesRegionPacks(StoredPreferences(AppPreferences(regionPacks = chosen)), registry) {
            signals
        }

    @Test
    fun `until the user chooses, the SIM, network or locale country picks the packs`() = runTest {
        assertEquals(setOf("in"), source(null, RegionSignals(simCountries = listOf("in"))).activeRegions().ids)
        assertEquals(setOf("in"), source(null, RegionSignals(localeCountry = "IN")).activeRegions().ids)
        assertEquals(emptySet<String>(), source(null, RegionSignals(localeCountry = "KE")).activeRegions().ids)
    }

    @Test
    fun `the user's choice wins, and choosing none means the generic path`() = runTest {
        val inIndia = RegionSignals(simCountries = listOf("IN"), networkCountry = "in")
        assertEquals(emptySet<String>(), source(emptySet(), inIndia).activeRegions().ids)
        assertEquals(setOf("in"), source(setOf("in"), RegionSignals(localeCountry = "US")).activeRegions().ids)
    }

    /** Read-only preferences: the source never writes. */
    private class StoredPreferences(stored: AppPreferences) : AppPreferencesRepository {
        override val preferences = flowOf(stored)

        override suspend fun setTheme(theme: ThemePreference) = error("read only")

        override suspend fun setAppLockEnabled(enabled: Boolean) = error("read only")

        override suspend fun setLockTimeout(timeout: LockTimeout) = error("read only")

        override suspend fun setBlockScreenshots(enabled: Boolean) = error("read only")

        override suspend fun setPrivacyMode(enabled: Boolean) = error("read only")

        override suspend fun setDailyRates(enabled: Boolean) = error("read only")

        override suspend fun setReadAnswersAloud(enabled: Boolean) = error("read only")

        override suspend fun setNumberingStyle(style: NumberingStyle?) = error("read only")

        override suspend fun setRegionPacks(ids: Set<String>?) = error("read only")

        override suspend fun setHomeCurrency(currency: Currency?) = error("read only")

        override suspend fun setOnboardingStep(step: OnboardingStep) = error("read only")

        override suspend fun completeOnboarding() = error("read only")
    }
}
