package com.manikant.valo.feature.onboarding.impl

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.ui.PRIVACY_DIALOG_TEXT_TAG
import com.manikant.valo.feature.onboarding.impl.ui.PrivacyStep
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** #243 QA-46: O-03's policy and terms are a real, honest draft, marked as one, not placeholders. */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class PrivacyDraftTest {

    @get:Rule
    val compose = createComposeRule()

    private fun open(link: String): String {
        compose.setContent { ValoTheme { PrivacyStep(onAgree = {}) } }
        // Tapped as a screen reader does: low on the screen it can sit under the button bar.
        compose.onNodeWithText(link).performSemanticsAction(SemanticsActions.OnClick)
        return compose.onNodeWithTag(PRIVACY_DIALOG_TEXT_TAG).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
    }

    @Test
    fun thePolicySaysWhatTheAppDoes() {
        val text = open("Privacy policy")
        assertFalse("still a placeholder", text.contains("published before launch"))
        assertTrue(text.startsWith("DRAFT"))
        listOf("no Valo server", "European Central Bank", "Hugging Face", "Delete everything").forEach {
            assertTrue("the policy doesn't mention \"$it\"", text.contains(it))
        }
    }

    @Test
    fun theTermsAreADraftToo() {
        val text = open("Terms")
        assertFalse("still a placeholder", text.contains("published before launch"))
        assertTrue(text.startsWith("DRAFT"))
        assertTrue(text.contains("doesn't give investment, tax or loan advice"))
    }
}
