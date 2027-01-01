package com.manikant.valo.feature.home.impl

import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.datastore.feedback.NumberReport
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The money map, set by the test. */
internal class FakeHomeRepository(initial: HomeState = HomeState.Loading) : HomeRepository {
    override val home = MutableStateFlow(initial)
    override val stillReading = MutableStateFlow(0)
    val ownNameAnswers = mutableListOf<Pair<String, Boolean>>()

    override suspend fun answerOwnName(payee: String, isOwn: Boolean) {
        ownNameAnswers += payee to isOwn
    }
}

internal class FakeSafeToSpendSource(initial: SafeToSpend = SafeToSpend.NotAvailableYet) : SafeToSpendSource {
    override val safeToSpend = MutableStateFlow(initial)
}

/** Preferences in memory; remembers every theme written. */
internal class FakePreferences(initial: AppPreferences = AppPreferences()) : AppPreferencesRepository {
    val stored = MutableStateFlow(initial)
    val themeWrites = mutableListOf<ThemePreference>()

    override val preferences = stored

    override suspend fun setTheme(theme: ThemePreference) {
        themeWrites += theme
        stored.update { it.copy(theme = theme) }
    }

    override suspend fun setAppLockEnabled(enabled: Boolean) = Unit

    override suspend fun setLockTimeout(timeout: LockTimeout) = Unit

    override suspend fun setBlockScreenshots(enabled: Boolean) = Unit

    override suspend fun setPrivacyMode(enabled: Boolean) = Unit

    override suspend fun setDailyRates(enabled: Boolean) = stored.update { it.copy(dailyRates = enabled) }

    override suspend fun setReadAnswersAloud(enabled: Boolean) = stored.update { it.copy(readAnswersAloud = enabled) }

    override suspend fun setNumberingStyle(style: NumberingStyle?) = Unit

    override suspend fun setRegionPacks(ids: Set<String>?) = Unit

    override suspend fun setHomeCurrency(currency: Currency?) = Unit

    override suspend fun setOnboardingStep(step: OnboardingStep) = Unit

    override suspend fun completeOnboarding() = Unit
}

/** "Looks wrong" reports in memory. */
internal class FakeNumberReportStore : NumberReportStore {
    override val reports = MutableStateFlow(emptyList<NumberReport>())

    override suspend fun record(problem: NumberProblem, subject: ReportSubject): NumberReport =
        NumberReport(problem, subject, "test", 0L).also { report -> reports.update { it + report } }

    override suspend fun clear() = reports.update { emptyList() }
}
