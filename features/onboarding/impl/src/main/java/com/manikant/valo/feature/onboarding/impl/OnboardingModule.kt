package com.manikant.valo.feature.onboarding.impl

import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.feature.onboarding.api.OnboardingStatus
import com.manikant.valo.feature.onboarding.impl.flow.DataStoreOnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.ONBOARDING_STATE_FILE
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingGate
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingViewModel
import com.manikant.valo.feature.onboarding.impl.flow.RestoreMarker
import com.manikant.valo.feature.onboarding.impl.flow.SourceAccess
import com.manikant.valo.feature.onboarding.impl.flow.TourViewModel
import com.manikant.valo.feature.onboarding.impl.sources.DataSourcesViewModel
import com.manikant.valo.feature.onboarding.impl.steps.AboutYouViewModel
import com.manikant.valo.feature.onboarding.impl.steps.AlertChoicesViewModel
import com.manikant.valo.feature.onboarding.impl.steps.BankingRegions
import com.manikant.valo.feature.onboarding.impl.steps.BrainViewModel
import com.manikant.valo.feature.onboarding.impl.steps.DeviceBankingRegions
import com.manikant.valo.feature.onboarding.impl.steps.GoalViewModel
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundViewModel
import com.manikant.valo.feature.onboarding.impl.steps.NoticedViewModel
import com.manikant.valo.feature.onboarding.impl.steps.RegionViewModel
import com.manikant.valo.feature.onboarding.impl.steps.SourcesViewModel
import com.manikant.valo.feature.settings.api.BackupRestoredListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

/**
 * Onboarding's Koin module, added to the graph by `:app`. [OnboardingStatus] is one per process
 * and starts reading the stored progress when the splash asks for it. Onboarding's own progress
 * (path, sources, the tour) lives in its own DataStore file. The pipeline is only touched through
 * [SourceAccess] and the step ViewModels, when a step needs it.
 */
val onboardingModule: Module = module {
    single<OnboardingStatus> {
        OnboardingGate(preferences = get(), scope = CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }
    single<OnboardingStateStore> {
        val context = androidContext()
        DataStoreOnboardingStateStore(
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { context.preferencesDataStoreFile(ONBOARDING_STATE_FILE) },
            ),
        )
    }
    factory { SourceAccess { get<PipelineRepository>().captureSources() } }
    // A restore started from the moving-phones transfer screen resumes at permissions after the restart.
    factory { RestoreMarker(preferences = get(), store = get()) } bind BackupRestoredListener::class
    factory<BankingRegions> { DeviceBankingRegions(androidContext(), registry = get()) }

    viewModelOf(::OnboardingViewModel)
    viewModelOf(::TourViewModel)
    viewModelOf(::RegionViewModel)
    viewModel { BrainViewModel(store = get(), ioDispatcher = Dispatchers.IO) }
    viewModelOf(::SourcesViewModel)
    viewModelOf(::MoneyFoundViewModel)
    viewModel { NoticedViewModel(pipeline = get(), profile = get(), clock = Clock.System) }
    viewModelOf(::AboutYouViewModel)
    viewModel { GoalViewModel(plan = get()) }
    viewModelOf(::AlertChoicesViewModel)
    viewModel {
        DataSourcesViewModel(pipeline = get(), notificationApps = get(), workDispatcher = Dispatchers.Default)
    }
}
