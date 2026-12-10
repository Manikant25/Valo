package com.manikant.valo.di

import android.content.Context
import com.manikant.valo.debug.DeveloperScreens
import com.manikant.valo.startup.StartupTask
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.module
import org.koin.test.verify.verify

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
        module { includes(valoModules) }.verify(extraTypes = MAY_HAVE_NO_BINDINGS + PROVIDED_BY_START_KOIN)
    }

    /**
     * Release builds compile `src/nonDebug`, whose [DeveloperScreens] adds no module (and there
     * are no release unit tests to run it), so check that the rest stands without them.
     */
    @Test
    fun theReleaseGraphStandsWithoutTheDeveloperScreens() {
        val release = valoModules - DeveloperScreens.modules.toSet()
        module { includes(release) }.verify(extraTypes = MAY_HAVE_NO_BINDINGS + PROVIDED_BY_START_KOIN)
    }

    private companion object {
        /** `androidContext()` is registered by `startKoin` in `ValoApplication`, not by a module. */
        val PROVIDED_BY_START_KOIN = listOf(Context::class)

        /**
         * For a `List<T>` parameter verify() requires a binding of `T`. Startup tasks come from
         * `getAll()`, which may legitimately return none.
         */
        val MAY_HAVE_NO_BINDINGS = listOf(StartupTask::class)
    }
}
