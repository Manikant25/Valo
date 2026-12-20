package com.manikant.valo.debug

import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.llm.ExtractionModel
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
            single<ExtractionModel> { LiteRtExtractionModel(androidContext()) }
            single<ExampleEmbedderSource> { LiteRtExampleEmbedder(androidContext()) }
        },
    )
}
