package com.manikant.valo.feature.alerts.impl

import android.content.Context
import com.manikant.valo.core.data.assistant.SafetySource
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.review.MonthlyReviewRepository
import com.manikant.valo.core.datastore.AppPreferencesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.definition
import org.koin.test.verify.injectedParameters
import org.koin.test.verify.verify
import kotlin.time.Clock

@OptIn(KoinExperimentalAPI::class)
class AlertsModuleTest {

    /** `:core:data`, `:core:datastore` and Koin's Android context provide the rest when `:app` assembles the graph. */
    @Test
    fun alertsModuleNeedsOnlyThePipelineSafetyAndPreferences() {
        alertsModule.verify(
            extraTypes = listOf(
                Context::class,
                PipelineRepository::class,
                MonthlyReviewRepository::class,
                SafetySource::class,
                AppPreferencesRepository::class,
                // Plain values the module passes itself.
                CoroutineScope::class,
                CoroutineDispatcher::class,
                Clock::class,
            ),
            injections = injectedParameters(definition<ScamWarningViewModel>(String::class)),
        )
    }
}
