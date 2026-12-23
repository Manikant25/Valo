package com.manikant.valo.feature.lock.impl

import com.manikant.valo.core.datastore.AppPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class LockModuleTest {

    /**
     * Core modules provide the preferences; the controller's scope and clock are built in the
     * module itself, so they're listed as given.
     */
    @Test
    fun lockModuleNeedsOnlyCoreBindings() {
        lockModule.verify(
            extraTypes = listOf(AppPreferencesRepository::class, CoroutineScope::class, Function0::class),
        )
    }
}
