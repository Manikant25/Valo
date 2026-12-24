package com.manikant.valo.feature.widgets.impl

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class WidgetsScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun showsTheChoiceAndReportsANewOne() {
        val picked = mutableListOf<HideAmounts>()
        compose.setContent {
            ValoTheme {
                WidgetsScreen(hideAmounts = HideAmounts.WhenLocked, onHideAmountsSelected = {
                    picked += it
                }, onBack = {})
            }
        }
        compose.onNodeWithTag(hideOptionTag(HideAmounts.WhenLocked)).assertIsSelected()
        compose.onNodeWithTag(hideOptionTag(HideAmounts.Always)).assertIsNotSelected()
        compose.onNodeWithText("While privacy mode is on, the widget always hides the amount.").assertExists()
        compose.onNodeWithText("While app lock is on, the widget shows no money at all, only a way to open Valo.")
            .assertExists()

        compose.onNodeWithText("Always").performClick()
        assertEquals(listOf(HideAmounts.Always), picked)
    }

    @Test
    fun nothingIsSelectedUntilTheOptionIsRead() {
        compose.setContent {
            ValoTheme { WidgetsScreen(hideAmounts = null, onHideAmountsSelected = {}, onBack = {}) }
        }
        HideAmounts.entries.forEach { compose.onNodeWithTag(hideOptionTag(it)).assertIsNotSelected() }
    }
}
