package com.manikant.valo.feature.debug.impl

import android.content.Context
import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.ExtractionPromptSource
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.feature.debug.impl.perf.PerfModelOverride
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
                // The spot check's: the model host and prompts and the example embedder from
                // `dataModule`, the personas' packs from `:app`, and its device and model lambdas.
                ExtractionModelHost::class,
                ExtractionPromptSource::class,
                ExampleEmbedderSource::class,
                FixtureRegions::class,
                Function0::class,
                // The perf run's: its intent extras as a parameter, and the model override `:app`
                // binds in debug builds (optional: without one the run says so).
                Map::class,
                PerfModelOverride::class,
            ),
        )
    }
}
