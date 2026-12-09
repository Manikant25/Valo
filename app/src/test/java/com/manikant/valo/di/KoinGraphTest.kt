package com.manikant.valo.di

import android.content.Context
import com.manikant.valo.startup.StartupTask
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

    @Test
    fun everyDefinitionCanBeResolved() {
        module { includes(valoModules) }.verify(extraTypes = MAY_HAVE_NO_BINDINGS)
    }

    private companion object {
        /**
         * For a `List<T>` parameter verify() requires a binding of `T`. Startup tasks come from
         * `getAll()`, which may legitimately return none. `Context` is bound by `androidContext()`
         * when Koin starts in `ValoApplication`, which this graph check doesn't run.
         */
        val MAY_HAVE_NO_BINDINGS = listOf(StartupTask::class, Context::class)
    }
}
