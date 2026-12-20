package com.manikant.valo.debug

import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.core.data.llm.NoExtractionModel
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Release build types: no model runtime in the APK yet (`checkReleaseContents`), so messages no
 * template reads wait in review (lite mode), and the chat picks examples by word overlap. Debug builds bind LiteRT-LM in `src/debug`.
 */
internal object ModelRuntime {
    val modules: List<Module> = listOf(
        module {
            single<ExtractionModel> { NoExtractionModel }
            single<ExampleEmbedderSource> { ExampleEmbedderSource.NONE }
        },
    )
}
