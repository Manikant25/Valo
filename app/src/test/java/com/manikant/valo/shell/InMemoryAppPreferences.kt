package com.manikant.valo.shell

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Preferences held in memory, standing in for DataStore in the shell's tests. */
internal class InMemoryAppPreferences(initial: AppPreferences = AppPreferences()) : AppPreferencesRepository {
    val stored = MutableStateFlow(initial)

    override val preferences = stored

    override suspend fun setTheme(theme: ThemePreference) = stored.update { it.copy(theme = theme) }

    override suspend fun setAppLockEnabled(enabled: Boolean) =
        stored.update { it.copy(appLock = it.appLock.copy(enabled = enabled)) }

    override suspend fun setLockTimeout(timeout: LockTimeout) =
        stored.update { it.copy(appLock = it.appLock.copy(timeout = timeout)) }

    override suspend fun setBlockScreenshots(enabled: Boolean) =
        stored.update { it.copy(appLock = it.appLock.copy(blockScreenshots = enabled)) }

    override suspend fun setPrivacyMode(enabled: Boolean) = stored.update { it.copy(privacyMode = enabled) }

    override suspend fun setDailyRates(enabled: Boolean) = stored.update { it.copy(dailyRates = enabled) }

    override suspend fun setReadAnswersAloud(enabled: Boolean) = stored.update { it.copy(readAnswersAloud = enabled) }

    override suspend fun setNumberingStyle(style: NumberingStyle?) = stored.update { it.copy(numberingStyle = style) }

    override suspend fun setRegionPacks(ids: Set<String>?) = stored.update { it.copy(regionPacks = ids) }

    override suspend fun setHomeCurrency(currency: Currency?) = stored.update { it.copy(homeCurrency = currency) }

    override suspend fun setOnboardingStep(step: OnboardingStep) =
        stored.update { it.copy(onboarding = it.onboarding.copy(currentStep = step)) }

    override suspend fun completeOnboarding() = stored.update {
        it.copy(onboarding = it.onboarding.copy(completed = true))
    }
}
