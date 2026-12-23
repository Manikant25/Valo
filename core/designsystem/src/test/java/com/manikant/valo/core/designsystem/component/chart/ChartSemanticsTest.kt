package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Screen readers get the whole chart in one description, and every mark on its own. */
@RunWith(AndroidJUnit4::class)
class ChartSemanticsTest {

    @get:Rule
    val rule = createComposeRule()

    private val rows = listOf(
        ChartMark("Groceries", ChartValue("₹7,420", spoken = "7,420 rupees", masked = "₹ ••••"), 7420f),
        ChartMark("Fuel", ChartValue("₹3,900", spoken = "3,900 rupees", masked = "₹ ••••"), 3900f),
    )

    @Test
    fun `the chart reads out every value and each mark reads its own`() {
        rule.setContent { ValoTheme { RankedBars(rows, description = "Spending by merchant", animate = false) } }

        rule.onNodeWithContentDescription(
            "Spending by merchant. Groceries: 7,420 rupees. Fuel: 3,900 rupees.",
        ).assertExists()
        rule.onNodeWithContentDescription("Groceries: 7,420 rupees").assertIsNotSelected()
    }

    @Test
    fun `tapping a mark selects it and tapping again clears it`() {
        rule.setContent { ValoTheme { RankedBars(rows, description = "Spending", animate = false) } }

        val fuel = rule.onNodeWithContentDescription("Fuel: 3,900 rupees")
        fuel.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        fuel.performClick().assertIsSelected()
        fuel.performClick().assertIsNotSelected()
    }

    @Test
    fun `in privacy mode marks read out that the amount is hidden`() {
        rule.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalPrivacyMode provides true) {
                    RankedBars(rows, description = "Spending", animate = false)
                }
            }
        }

        rule.onNodeWithContentDescription("Groceries: Amount hidden").assertExists()
    }

    @Test
    fun `stacked segments are marks of their own, named with their row`() {
        rule.setContent {
            ValoTheme {
                StackedBars(
                    listOf(
                        StackedRow(
                            "Saffron Card",
                            ChartValue("₹24,300"),
                            listOf(
                                ChartMark("Bill unpaid", ChartValue("₹16,800"), 16800f),
                                ChartMark("Not billed yet", ChartValue("₹7,500"), 7500f, fill = MarkFill.Hatched),
                            ),
                        ),
                    ),
                    description = "Owed",
                    animate = false,
                )
            }
        }

        rule.onNodeWithContentDescription("Saffron Card · Not billed yet: ₹7,500").performClick().assertIsSelected()
    }
}
