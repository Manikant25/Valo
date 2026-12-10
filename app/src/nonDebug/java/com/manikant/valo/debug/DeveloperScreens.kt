package com.manikant.valo.debug

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import org.koin.core.module.Module

/**
 * Release build types (release and the profiling copies of it): no developer screens, no data
 * layer for them, and no entry on Home. The debug build type's version is in `src/debug`.
 */
internal object DeveloperScreens {

    val modules: List<Module> = emptyList()

    val entry: ((NavController) -> @Composable () -> Unit)? = null

    val destinations: NavGraphBuilder.(NavController) -> Unit = {}
}
