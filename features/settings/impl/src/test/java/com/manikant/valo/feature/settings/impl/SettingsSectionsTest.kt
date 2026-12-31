package com.manikant.valo.feature.settings.impl

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.appearance.AppearanceCard
import com.manikant.valo.feature.settings.impl.appearance.SETTINGS_APPEARANCE_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T-01 shows only real sections (#243 QA-44), and the theme lives here, not on Home (QA-45). */
@RunWith(AndroidJUnit4::class)
class SettingsSectionsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun noPlaceholderAboveTheSections() {
        compose.setContent { ValoTheme { SettingsScreen(onBack = {}, onOpenDataSources = {}, onOpenYourData = {}) } }

        compose.onNodeWithText("Settings are on their way", substring = true).assertDoesNotExist()
        compose.onNodeWithText("change the theme on Home", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(SETTINGS_DATA_SOURCES_TAG).assertExists()
    }

    @Test
    fun appearancePicksATheme() {
        var picked: ThemePreference? = null
        compose.setContent {
            ValoTheme {
                SettingsScreen(
                    onBack = {},
                    appearanceSection = {
                        AppearanceCard(theme = ThemePreference.Light, onThemeSelected = { picked = it })
                    },
                )
            }
        }

        compose.onNodeWithTag(SETTINGS_APPEARANCE_TAG).performScrollTo()
        compose.onNodeWithText("Light").assertIsSelected()
        compose.onNodeWithText("Dark").performClick()
        assertEquals(ThemePreference.Dark, picked)
    }
}
