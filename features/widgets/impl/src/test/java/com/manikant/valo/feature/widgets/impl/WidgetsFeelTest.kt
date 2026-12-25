package com.manikant.valo.feature.widgets.impl

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** W-01's options (#211): a new pick ticks, picking the current one doesn't, and Back ticks. */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class WidgetsFeelTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aNewPickTicksTheCurrentOneDoesNotAndBackTicks() {
        val felt = mutableListOf<ValoHapticEvent>()
        var backs = 0
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalValoHaptics provides ValoHaptics { felt += it }) {
                    WidgetsScreen(hideAmounts = HideAmounts.WhenLocked, onHideAmountsSelected = {
                    }, onBack = { backs++ })
                }
            }
        }

        compose.onNodeWithText("On the lock screen only").performClick()
        assertEquals(emptyList<ValoHapticEvent>(), felt)

        compose.onNodeWithText("Never").performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(ValoHapticEvent.Tick, ValoHapticEvent.Tick), felt)
        assertEquals(1, backs)
    }
}
