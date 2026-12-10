package com.manikant.valo.feature.debug.impl

import com.manikant.valo.core.data.pipeline.PipelineRepository
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class DebugModuleTest {

    /**
     * The screens need only the repository (from `dataModule`). The detail screens get their id as
     * a parameter, and the month view its work dispatcher (`Dispatchers.Default`) in the definition.
     */
    @Test
    fun debugModuleNeedsOnlyTheRepository() {
        debugModule.verify(extraTypes = listOf(PipelineRepository::class, String::class, CoroutineDispatcher::class))
    }
}
