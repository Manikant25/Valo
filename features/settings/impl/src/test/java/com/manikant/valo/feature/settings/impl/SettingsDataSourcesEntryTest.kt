package com.manikant.valo.feature.settings.impl

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsDataSourcesEntryTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun settingsOpensDataSources() {
        var opened = 0
        compose.setContent { ValoTheme { SettingsScreen(onBack = {}, onOpenDataSources = { opened++ }) } }

        compose.onNodeWithTag(SETTINGS_DATA_SOURCES_TAG).performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun withoutTheHookThereIsNoEntry() {
        compose.setContent { ValoTheme { SettingsScreen(onBack = {}) } }

        compose.onNodeWithTag(SETTINGS_DATA_SOURCES_TAG).assertDoesNotExist()
    }
}
