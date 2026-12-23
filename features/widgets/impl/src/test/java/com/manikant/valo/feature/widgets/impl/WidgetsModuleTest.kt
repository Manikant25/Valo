package com.manikant.valo.feature.widgets.impl

import android.content.Context
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.datastore.AppPreferencesRepository
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class WidgetsModuleTest {

    /** Core modules and `startKoin` provide the rest when `:app` assembles the graph. */
    @Test
    fun widgetsModuleNeedsOnlyCoreBindings() {
        widgetsModule.verify(
            extraTypes = listOf(Context::class, AppPreferencesRepository::class, SafeToSpendSource::class),
        )
    }
}
