package com.manikant.valo.debug

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.manikant.valo.core.data.dataModule
import com.manikant.valo.feature.debug.impl.DeveloperEntry
import com.manikant.valo.feature.debug.impl.debugModule
import com.manikant.valo.feature.debug.impl.debugScreens
import com.manikant.valo.feature.debug.impl.navigateToDebug
import org.koin.core.module.Module

/**
 * Debug builds: the developer screens (T-11) and the data layer they run on. Release build
 * types compile `src/nonDebug` instead, where this object adds nothing, and `:core:data` and
 * `:features:debug:*` are `debugImplementation` only, so release APKs contain none of it.
 */
internal object DeveloperScreens {

    val modules: List<Module> = listOf(dataModule, debugModule)

    /** The card on Home that opens the developer screens. */
    val entry: ((NavController) -> @Composable () -> Unit)? = { navController ->
        { DeveloperEntry(onClick = { navController.navigateToDebug() }) }
    }

    val destinations: NavGraphBuilder.(NavController) -> Unit = { navController -> debugScreens(navController) }
}
