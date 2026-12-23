package com.manikant.valo.debug

import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.llm.ExtractionModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Release build types: the pipeline and the chat use the model Valo's brain downloaded
 * ([DownloadedExtractionModel], LiteRT-LM in the `:llm` process); until it is there, or in Valo
 * Lite, messages no template reads wait in review. The chat picks examples by word overlap (no
 * EmbeddingGemma in the catalogue yet). Debug builds bind the adb-pushed files in `src/debug`.
 */
internal object ModelRuntime {
    val modules: List<Module> = listOf(
        module {
            single<ExtractionModel> { DownloadedExtractionModel(androidContext(), get()) }
            single<ExampleEmbedderSource> { ExampleEmbedderSource.NONE }
        },
    )
}
