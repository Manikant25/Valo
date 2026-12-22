package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.ai.assistant.SafetyGate
import com.manikant.valo.ai.assistant.ScamCheck
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.data.assistant.Safety
import com.manikant.valo.core.data.assistant.SafetySource
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScamCheckTest {

    @get:Rule
    val rule = createComposeRule()

    private fun show(safety: SafetySource = SafetySource.CORE, shared: String? = null) = rule.setContent {
        ValoTheme {
            val viewModel = remember { ScamCheckViewModel(safety, shared) }
            val state by viewModel.state.collectAsStateWithLifecycle()
            ScamCheckScreen(state, viewModel::onTextChange, viewModel::check)
        }
    }

    @Test
    fun `a pasted scam gets the fixed scam help`() {
        show()
        rule.onNodeWithText("Check").assertIsNotEnabled()
        rule.onNodeWithTag(SCAM_CHECK_FIELD_TEST_TAG).performTextInput(KYC_SCAM)
        rule.onNodeWithText("Check").performClick()
        rule.onNodeWithText("Looks like a scam").assertExists()
        rule.onNodeWithText("This looks like a scam", substring = true).assertExists()
        rule.onNodeWithText("Checked with Valo's scam rules, not the AI", substring = true).assertExists()
    }

    @Test
    fun `a message with no known pattern still gets the reminder, never "safe"`() {
        show()
        rule.onNodeWithTag(SCAM_CHECK_FIELD_TEST_TAG).performTextInput("Your order has shipped and arrives Friday.")
        rule.onNodeWithText("Check").performClick()
        rule.onNodeWithText("No known scam pattern").assertExists()
        rule.onNodeWithText("never share an OTP", substring = true).assertExists()
    }

    @Test
    fun `a shared message is checked at once, with the pack's helpline`() {
        val india = SafetySource {
            Safety(SafetyGate(), ScamText("scam_help_in", "1930", "cybercrime.gov.in"), ScamCheck { "scam-kyc" })
        }
        show(india, shared = KYC_SCAM)
        rule.onNodeWithText(KYC_SCAM).assertExists()
        rule.onNodeWithText("call 1930 or go to cybercrime.gov.in", substring = true).assertExists()
    }

    @Test
    fun `changing the message clears the verdict, and a long one is cut`() {
        val viewModel = ScamCheckViewModel(SafetySource.CORE)
        viewModel.onTextChange("x".repeat(ScamCheckRoute.MAX_LENGTH + 10))
        assertEquals(ScamCheckRoute.MAX_LENGTH, viewModel.state.value.text.length)
        viewModel.onTextChange("hello")
        assertNull(viewModel.state.value.verdict)
    }

    private companion object {
        const val KYC_SCAM = "Dear customer, your KYC has expired and your account will be blocked today. Update now"
    }
}
