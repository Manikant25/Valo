package com.manikant.valo.feature.alerts.impl

import android.content.Context
import com.manikant.valo.core.data.pipeline.PipelineRepository
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.time.Clock

@OptIn(KoinExperimentalAPI::class)
class AlertsModuleTest {

    /** `:core:data` and Koin's Android context provide the rest when `:app` assembles the graph. */
    @Test
    fun alertsModuleNeedsOnlyThePipeline() {
        alertsModule.verify(
            extraTypes = listOf(
                Context::class,
                PipelineRepository::class,
                // Plain values the module passes itself.
                CoroutineDispatcher::class,
                Clock::class,
            ),
        )
    }
}
