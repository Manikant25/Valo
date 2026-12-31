package com.manikant.valo.feature.assistant.impl.notify

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [34])
@RunWith(AndroidJUnit4::class)
class AnswerPermissionOfferTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun freshPhone() {
        context.getSharedPreferences("valo.chat", Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun backAfterLeavingAQuestionRunningOffersOnce() {
        var seen = 0
        var leftRunning by mutableStateOf(true)
        rule.setContent {
            AnswerPermissionOffer(leftRunning, onSeen = {
                seen++
                leftRunning = false
            })
        }
        rule.onNodeWithText("Want a nudge when an answer's ready?").assertIsDisplayed()
        assertEquals(1, seen)

        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithText("Want a nudge when an answer's ready?").assertDoesNotExist()

        // The next time a question is left running, it isn't offered again.
        leftRunning = true
        rule.waitForIdle()
        rule.onNodeWithText("Want a nudge when an answer's ready?").assertDoesNotExist()
        assertFalse(shouldOffer(context))
    }

    @Test
    fun nothingIsOfferedWhenValoMayAlreadyNotify() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        var seen = 0
        rule.setContent { AnswerPermissionOffer(leftRunning = true, onSeen = { seen++ }) }
        rule.onNodeWithText("Want a nudge when an answer's ready?").assertDoesNotExist()
        assertEquals(1, seen)
    }

    @Test
    fun nothingIsOfferedWithoutAQuestionLeftRunning() {
        rule.setContent { AnswerPermissionOffer(leftRunning = false, onSeen = {}) }
        rule.onNodeWithText("Want a nudge when an answer's ready?").assertDoesNotExist()
    }
}
