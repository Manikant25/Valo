package com.manikant.valo.di

import android.content.Context
import androidx.lifecycle.Lifecycle
import com.manikant.valo.debug.DeveloperScreens
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.startup.StartupTask
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.module
import org.koin.test.verify.verify
import kotlin.time.Clock

/**
 * Fails when a definition asks for a type nothing in the graph provides, so a missing binding
 * shows up here instead of as a crash on first use. `verify()` reads constructor signatures only;
 * nothing is created.
 *
 * `verify()` accepts any constructor parameter that has a default value without looking for a
 * binding, so injected classes declare no defaults (see `StartupViewModel`).
 */
@OptIn(KoinExperimentalAPI::class)
class KoinGraphTest {

    /** Unit tests run the debug build type: this is the graph with the developer screens. */
    @Test
    fun everyDefinitionCanBeResolved() {
        assertTrue("debug builds add the developer screens", DeveloperScreens.modules.isNotEmpty())
        module { includes(valoModules) }.verify(
            extraTypes =
            MAY_HAVE_NO_BINDINGS + PROVIDED_BY_START_KOIN + CONSTANT_ARGUMENTS,
        )
    }

    /**
     * Release builds compile `src/nonDebug`, whose [DeveloperScreens] adds no module (and there
     * are no release unit tests to run it), so check that the rest stands without them.
     */
    @Test
    fun theReleaseGraphStandsWithoutTheDeveloperScreens() {
        val release = valoModules - DeveloperScreens.modules.toSet()
        module { includes(release) }.verify(
            extraTypes =
            MAY_HAVE_NO_BINDINGS + PROVIDED_BY_START_KOIN + CONSTANT_ARGUMENTS,
        )
    }

    private companion object {
        /** `androidContext()` is registered by `startKoin` in `ValoApplication`, not by a module. */
        val PROVIDED_BY_START_KOIN = listOf(Context::class)

        /**
         * For a `List<T>` parameter verify() requires a binding of `T`. Startup tasks come from
         * `getAll()`, which may legitimately return none.
         */
        val MAY_HAVE_NO_BINDINGS = listOf(StartupTask::class)

        /**
         * Built from the bundled packs ([BUNDLED_PACKS]) in [regionsModule], not taken from the graph:
         * the registry's pack list, the personas' `ActiveRegions` and the app allow-list's package set.
         * The app lock's clock (`elapsedRealtime`, a `() -> Long`) is set in `lockModule`.
         */
        val CONSTANT_ARGUMENTS = listOf(
            Collection::class,
            ActiveRegions::class,
            Set::class,
            Function0::class,
            // The alerts module passes its clock, dispatcher and the watcher's own scope itself.
            Clock::class,
            CoroutineDispatcher::class,
            CoroutineScope::class,
            // The debug perf run's intent extras, passed as a parameter by PerfRunActivity.
            Map::class,
            // Settings' daily exchange rates: the latest rates' day, mapped from DailyRates in the module.
            Flow::class,
            // Receipt scanning (#304): the home currency (a suspend getter) and the photo clean-up,
            // built in activityModule.
            Function1::class,
            // The chat's question runner (#292) follows the app's lifecycle, set in assistantModule.
            Lifecycle::class,
        )
    }
}
