package com.manikant.valo.feature.onboarding.impl

import android.content.Context
import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.data.regions.BankingRegions
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.model.NotificationApps
import com.manikant.valo.domain.regions.RegionPackRegistry
import com.manikant.valo.feature.alerts.api.AlertPreferences
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.time.Clock

/** Every onboarding definition resolves from what the app graph provides. */
@OptIn(KoinExperimentalAPI::class)
class OnboardingModuleTest {
    @Test
    fun everyDefinitionCanBeResolved() {
        onboardingModule.verify(
            extraTypes = listOf(
                Context::class,
                AppPreferencesRepository::class,
                ModelStore::class,
                UserProfileRepository::class,
                PipelineRepository::class,
                PlanRepository::class,
                RegionPackRegistry::class,
                // Where the user may bank, from dataModule (#243 QA-31).
                BankingRegions::class,
                AlertPreferences::class,
                NotificationApps::class,
                Function0::class,
                // Passed by the module itself.
                Clock::class,
                CoroutineDispatcher::class,
            ),
        )
    }
}
