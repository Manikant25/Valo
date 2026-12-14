package com.manikant.valo.debug

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.manikant.valo.core.data.dataModule
import com.manikant.valo.feature.debug.impl.DeveloperEntry
import com.manikant.valo.feature.debug.impl.debugModule
import com.manikant.valo.feature.debug.impl.debugScreens
import com.manikant.valo.feature.debug.impl.navigateToDebug
import com.manikant.valo.feature.debug.impl.playground.PlaygroundRuntime
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Debug builds: the developer screens (T-11), the data layer they run on and the LLM playground's
 * runtime. Release build types compile `src/nonDebug` instead, where this object adds nothing, and
 * `:core:data`, `:features:debug:*` and `:ai:llm-litertlm` are `debugImplementation` only, so
 * release APKs contain none of it (`checkReleaseContents`).
 */
internal object DeveloperScreens {

    /** The playground's model on LiteRT-LM; the feature sees only `:ai:llm`'s interfaces. */
    private val playgroundModule = module {
        single<PlaygroundRuntime> { LiteRtPlaygroundRuntime(androidContext()) }
    }

    val modules: List<Module> = listOf(dataModule, debugModule, playgroundModule)

    /** The card on Home that opens the developer screens. */
    val entry: ((NavController) -> @Composable () -> Unit)? = { navController ->
        { DeveloperEntry(onClick = { navController.navigateToDebug() }) }
    }

    val destinations: NavGraphBuilder.(NavController) -> Unit = { navController -> debugScreens(navController) }
}
