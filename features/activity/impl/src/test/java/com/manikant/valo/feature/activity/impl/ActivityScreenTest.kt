package com.manikant.valo.feature.activity.impl

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A-01's sheets on a phone: a row opens Edit payment, which hands over to "This number looks wrong". */
@RunWith(AndroidJUnit4::class)
class ActivityScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val wrong = mutableListOf<Pair<String, WrongNumber>>()

    private fun show() {
        compose.setContent {
            ValoTheme {
                ActivityScreen(
                    state = ActivityPreviewData.state,
                    today = ActivityPreviewData.today,
                    wrongActions = WrongActions(
                        bankMessage = { "Rs 640 debited at Green Basket" },
                        onSave = { row, fix -> wrong += row.id to fix },
                    ),
                )
            }
        }
    }

    @Test
    fun aCapturedRowsNumberThatLooksWrongIsCorrected() {
        show()
        compose.onNodeWithText("Green Basket").performClick()
        compose.onNodeWithText("Edit payment").assertIsDisplayed()

        compose.onNodeWithTag(ACTIVITY_WRONG_OPEN_TEST_TAG).performScrollTo().performClick()

        compose.onNodeWithText("What looks wrong?").assertIsDisplayed()
        compose.onNodeWithTag(ACTIVITY_WRONG_MESSAGE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(
            "$ACTIVITY_WRONG_PROBLEM_TEST_TAG-${NumberProblem.WRONG_AMOUNT.code}",
        ).performScrollTo().performClick()
        compose.onNodeWithTag(ACTIVITY_WRONG_AMOUNT_TEST_TAG).performScrollTo().performTextReplacement("604")
        compose.onNodeWithTag(ACTIVITY_WRONG_SAVE_TEST_TAG).assertIsEnabled().assertIsDisplayed().performClick()

        assertEquals(
            listOf("t1" to WrongNumber(NumberProblem.WRONG_AMOUNT, amount = Money.ofMajor(604, Currency.INR))),
            wrong,
        )
    }
}
