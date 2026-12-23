package com.manikant.valo.feature.widgets.impl

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WidgetSettingsRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.repository(file: File = folder.root.resolve("widget.preferences_pb")) =
        DataStoreWidgetSettingsRepository(createWidgetSettingsDataStore(backgroundScope) { file })

    @Test
    fun hidesOnTheLockScreenByDefault() = runTest(UnconfinedTestDispatcher()) {
        assertEquals(HideAmounts.WhenLocked, repository().hideAmounts.first())
    }

    @Test
    fun keepsTheChoice() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        repository.setHideAmounts(HideAmounts.Always)
        assertEquals(HideAmounts.Always, repository.hideAmounts.first())
        repository.setHideAmounts(HideAmounts.Never)
        assertEquals(HideAmounts.Never, repository.hideAmounts.first())
    }
}
