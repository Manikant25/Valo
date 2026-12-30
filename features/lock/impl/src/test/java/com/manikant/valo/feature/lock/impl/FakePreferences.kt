package com.manikant.valo.feature.lock.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Preferences held in memory; only the app lock's setters matter here. */
internal class FakePreferences(lock: AppLockSettings = AppLockSettings()) : AppPreferencesRepository {
    val stored = MutableStateFlow(AppPreferences(appLock = lock))

    override val preferences = stored

    override suspend fun setAppLockEnabled(enabled: Boolean) =
        stored.update { it.copy(appLock = it.appLock.copy(enabled = enabled)) }

    override suspend fun setLockTimeout(timeout: LockTimeout) =
        stored.update { it.copy(appLock = it.appLock.copy(timeout = timeout)) }

    override suspend fun setBlockScreenshots(enabled: Boolean) =
        stored.update { it.copy(appLock = it.appLock.copy(blockScreenshots = enabled)) }

    override suspend fun setTheme(theme: ThemePreference) = Unit

    override suspend fun setPrivacyMode(enabled: Boolean) = Unit

    override suspend fun setDailyRates(enabled: Boolean) = Unit

    override suspend fun setReadAnswersAloud(enabled: Boolean) = Unit

    override suspend fun setNumberingStyle(style: NumberingStyle?) = Unit

    override suspend fun setRegionPacks(ids: Set<String>?) = Unit

    override suspend fun setHomeCurrency(currency: Currency?) = Unit

    override suspend fun setOnboardingStep(step: OnboardingStep) = Unit

    override suspend fun completeOnboarding() = Unit
}
