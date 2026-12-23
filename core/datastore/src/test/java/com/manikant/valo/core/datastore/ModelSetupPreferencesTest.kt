package com.manikant.valo.core.datastore

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModelSetupPreferencesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val file: File get() = File(tmp.root, "model_setup.preferences_pb")

    private fun TestScope.preferences() =
        DataStoreModelSetupPreferences(createAppPreferencesDataStore(backgroundScope) { file })

    @Test
    fun noChoiceUntilTheUserMakesOne() = runTest {
        assertEquals(null, preferences().setup.first())
    }

    @Test
    fun everyChoiceIsReadBack() = runTest {
        val prefs = preferences()
        ModelSetupChoice.entries.forEach { choice ->
            prefs.setSetup(ModelSetup(choice, wifiOnly = false))
            assertEquals(ModelSetup(choice, wifiOnly = false), prefs.setup.first())
        }
        prefs.setSetup(ModelSetup(ModelSetupChoice.Later))
        assertEquals(ModelSetup(ModelSetupChoice.Later, wifiOnly = true), prefs.setup.first())
    }
}
