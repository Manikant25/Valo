package com.manikant.valo.di

import android.util.Log
import com.manikant.valo.core.datastore.dataStoreModule
import com.manikant.valo.startup.StartupLogger
import com.manikant.valo.startup.StartupTask
import com.manikant.valo.startup.StartupViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** `Dispatchers.Default`, injected so tests can swap in a test dispatcher. */
val DefaultDispatcher = named("DefaultDispatcher")

/**
 * `:app`'s own definitions. Startup work is contributed as `StartupTask` bindings and collected
 * with `getAll()`, so adding a task never touches [StartupViewModel]. Koin gives no ordering
 * guarantee for `getAll()`: each task must be independent of the others.
 */
val appModule = module {
    single<CoroutineDispatcher>(DefaultDispatcher) { Dispatchers.Default }
    single<StartupLogger> { StartupLogger { Log.w("Startup", it) } }

    viewModel {
        StartupViewModel(
            tasks = getAll<StartupTask>(),
            workDispatcher = get(DefaultDispatcher),
            logger = get(),
        )
    }
}

/**
 * The whole graph, started in `ValoApplication`: `:app` plus one module per core and `:impl`
 * module. Definitions are lazy, so listing a module here costs nothing until something asks for it.
 */
val valoModules: List<Module> = listOf(
    appModule,
    dataStoreModule,
)
