package com.manikant.valo.core.ui.share

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.component.AmountText
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** D-05: a shared chart hides amounts and names until the user shows them. */
@RunWith(AndroidJUnit4::class)
class ShareChartPanelTest {

    @get:Rule
    val compose = createComposeRule()

    private var shared = 0

    private fun show(hasNames: Boolean) = compose.setContent {
        var options by remember { mutableStateOf(ShareChartOptions()) }
        ValoTheme {
            ShareChartPanel(
                options = options,
                onOptionsChange = { options = it },
                hasNames = hasNames,
                busy = false,
                failed = false,
                onShare = { shared++ },
            ) { chosen ->
                Text(if (chosen.showNames) "Corner Bakery" else "Name 1")
                AmountText(text = "€420", spokenText = "420 euros", maskedText = maskedAmount("€"))
            }
        }
    }

    @Test
    fun amountsAndNamesAreHiddenByDefault() {
        val options = ShareChartOptions()
        assertEquals(false, options.showAmounts)
        assertEquals(false, options.showNames)
        assertEquals(true, options.footer)
    }

    @Test
    fun thePreviewMasksAmountsAndNamesUntilShown() {
        show(hasNames = true)
        compose.onNodeWithTag(SHARE_CHART_AMOUNTS_TAG).assertIsOff()
        compose.onNodeWithTag(SHARE_CHART_NAMES_TAG).assertIsOff()
        compose.onNodeWithText("€420", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("€ ••••", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Corner Bakery", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Made with Valo", useUnmergedTree = true).assertExists()

        compose.onNodeWithTag(SHARE_CHART_AMOUNTS_TAG).performClick().assertIsOn()
        compose.onNodeWithTag(SHARE_CHART_NAMES_TAG).performClick().assertIsOn()

        compose.onNodeWithText("€420", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Corner Bakery", useUnmergedTree = true).assertExists()
    }

    @Test
    fun theFooterCanBeLeftOut() {
        show(hasNames = false)
        compose.onNodeWithTag(SHARE_CHART_FOOTER_TAG).performScrollTo().performClick().assertIsOff()
        compose.onNodeWithText("Made with Valo", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aChartWithoutNamesHasNoNamesSwitch() {
        show(hasNames = false)
        compose.onNodeWithTag(SHARE_CHART_NAMES_TAG).assertDoesNotExist()
        compose.onNodeWithTag(SHARE_CHART_SEND_TAG).performScrollTo().performClick()
        assertEquals(1, shared)
    }
}
