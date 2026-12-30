package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.ai.modelstore.CatalogModel
import com.manikant.valo.ai.modelstore.DeviceCheck
import com.manikant.valo.ai.modelstore.DeviceTier
import com.manikant.valo.ai.modelstore.LiteCause
import com.manikant.valo.ai.modelstore.ModelCatalog
import com.manikant.valo.ai.modelstore.ModelSettings
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.pipeline.CaptureSourceStatus
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.core.model.NotificationApps
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.UserProfile
import com.manikant.valo.feature.alerts.api.AlertPreferences
import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.onboarding.impl.steps.BankingRegions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** Preferences in memory; the onboarding, region, currency and daily-rates setters are recorded. */
internal class FakePreferences(initial: AppPreferences = AppPreferences()) : AppPreferencesRepository {
    val stored = MutableStateFlow(initial)
    override val preferences = stored

    override suspend fun setOnboardingStep(step: OnboardingStep) =
        stored.update { it.copy(onboarding = it.onboarding.copy(currentStep = step)) }

    override suspend fun completeOnboarding() =
        stored.update { it.copy(onboarding = it.onboarding.copy(currentStep = OnboardingStep.Done, completed = true)) }

    override suspend fun setRegionPacks(ids: Set<String>?) = stored.update { it.copy(regionPacks = ids) }

    override suspend fun setHomeCurrency(currency: Currency?) = stored.update { it.copy(homeCurrency = currency) }

    override suspend fun setDailyRates(enabled: Boolean) = stored.update { it.copy(dailyRates = enabled) }

    override suspend fun setReadAnswersAloud(enabled: Boolean) = stored.update { it.copy(readAnswersAloud = enabled) }

    override suspend fun setTheme(theme: ThemePreference) = Unit

    override suspend fun setAppLockEnabled(enabled: Boolean) = Unit

    override suspend fun setLockTimeout(timeout: LockTimeout) = Unit

    override suspend fun setBlockScreenshots(enabled: Boolean) = Unit

    override suspend fun setPrivacyMode(enabled: Boolean) = Unit

    override suspend fun setNumberingStyle(style: NumberingStyle?) = Unit
}

internal class FakeProfile(initial: UserProfile = UserProfile.EMPTY) : UserProfileRepository {
    val stored = MutableStateFlow(initial)
    override val profile = stored

    override suspend fun current(): UserProfile = stored.value

    override suspend fun update(change: (UserProfile) -> UserProfile) = stored.update(change)

    override suspend fun forget() {
        stored.value = UserProfile.EMPTY
    }
}

/** Valo's brain's store in memory: records what onboarding asked of it. */
internal class FakeModelStore(private val tier: DeviceTier = DeviceTier.Supported) : ModelStore {
    override val model: CatalogModel = ModelCatalog.brain
    override val state = MutableStateFlow<ModelState>(ModelState.NotDownloaded())
    override val settings = MutableStateFlow(ModelSettings())
    var downloads = 0

    override fun deviceCheck() = DeviceCheck(tier, memoryGb = 8, freeBytes = 1L shl 34)

    override fun download() {
        downloads++
        state.value = ModelState.Waiting(wifiOnly = !settings.value.allowMobileData, downloadedBytes = 0)
    }

    override fun cancel() = Unit

    override fun delete() = Unit

    override fun setAllowMobileData(allow: Boolean) = settings.update { it.copy(allowMobileData = allow) }

    override fun setUseLite(useLite: Boolean) {
        settings.update { it.copy(useLite = useLite) }
        if (useLite) state.value = ModelState.Lite(LiteCause.UserChoice)
    }

    override fun liteCause(): LiteCause? = null

    override fun readyFile(): File? = null
}

/** Capture sources whose access a test can flip, as the user would in system settings. */
internal class FakeSources(sms: Boolean, smsAccess: Boolean = false, notificationAccess: Boolean = false) {
    var smsAccess = smsAccess
    var notificationAccess = notificationAccess
    private val hasSms = sms

    fun statuses(): List<CaptureSourceStatus> = buildList {
        if (hasSms) add(CaptureSourceStatus(SourceType.SMS, smsAccess, listOf(READ_SMS)))
        add(CaptureSourceStatus(SourceType.NOTIFICATION, notificationAccess, emptyList()))
    }

    companion object {
        const val READ_SMS = "test.permission.READ_MESSAGES"
    }
}

/** Two countries: one with a pack ("AA", currency EUR), one without ("BB", currency GBP). */
internal class FakeRegions(private val suggested: List<String> = listOf("AA")) : BankingRegions {
    override fun suggestedCountries() = suggested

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

/** The alert switches in memory, as Alerts settings would keep them. */
internal class FakeAlertPreferences(initial: Set<AlertType> = emptySet()) : AlertPreferences {
    override val enabled = MutableStateFlow(initial)

    override suspend fun setEnabled(type: AlertType, on: Boolean) = enabled.update { if (on) it + type else it - type }
}

/** The notification app list in memory: switches flip `read`, as the capture module's store would. */
internal class FakeNotificationApps(vararg initial: NotificationApp) : NotificationApps {
    override val apps = MutableStateFlow(initial.toList())

    override suspend fun setRead(packageName: String, read: Boolean) =
        apps.update { list -> list.map { if (it.packageName == packageName) it.copy(read = read) else it } }
}
