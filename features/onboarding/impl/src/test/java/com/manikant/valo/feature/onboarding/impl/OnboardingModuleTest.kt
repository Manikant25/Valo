package com.manikant.valo.feature.onboarding.impl

import android.content.Context
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.ModelSetupPreferences
import com.manikant.valo.domain.regions.RegionPackRegistry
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
                ModelSetupPreferences::class,
                UserProfileRepository::class,
                PipelineRepository::class,
                PlanRepository::class,
                RegionPackRegistry::class,
                Function0::class,
                // Passed by the module itself.
                Clock::class,
            ),
        )
    }
}
