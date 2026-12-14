package com.manikant.valo.feature.debug.impl

import android.content.Context
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.feature.debug.impl.playground.PlaygroundRuntime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class DebugModuleTest {

    /**
     * The screens need the repository and the fixture files (from `dataModule`), and the LLM
     * playground a [PlaygroundRuntime] (bound by `:app`) and the context for its assets. The detail
     * screens get their id as a parameter; dispatchers and the playground's scope are created in
     * the definitions.
     */
    @Test
    fun debugModuleNeedsTheRepositoryAndThePlaygroundRuntime() {
        debugModule.verify(
            extraTypes = listOf(
                PipelineRepository::class,
                FixtureFiles::class,
                PlaygroundRuntime::class,
                Context::class,
                String::class,
                CoroutineDispatcher::class,
                CoroutineScope::class,
            ),
        )
    }
}
