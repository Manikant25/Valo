package com.manikant.valo.debug

import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.feature.debug.impl.perf.PerfModelOverride
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Debug builds (play and full): the pipeline extracts with Gemma 4 E2B on LiteRT-LM, and the chat
 * picks its examples with EmbeddingGemma when that file is pushed too. The runtime
 * is `debugImplementation` only until release builds may carry it (`checkReleaseContents`); release
 * build types compile `src/nonDebug`, where the pipeline runs templates only.
 */
internal object ModelRuntime {
    val modules: List<Module> = listOf(
        module {
            single { LiteRtExtractionModel(androidContext()) }
            single<ExtractionModel> { get<LiteRtExtractionModel>() }
            // The #41 perf runs load other files and backends through the same model.
            single<PerfModelOverride> { get<LiteRtExtractionModel>() }
            single<ExampleEmbedderSource> { LiteRtExampleEmbedder(androidContext()) }
        },
    )
}
