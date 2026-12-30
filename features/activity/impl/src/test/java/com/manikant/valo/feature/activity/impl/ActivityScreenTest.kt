package com.manikant.valo.feature.activity.impl

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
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
import java.io.ByteArrayOutputStream

/** A-01 on a phone: a row opens A-02, which edits in place and opens "This number looks wrong". */
@RunWith(AndroidJUnit4::class)
class ActivityScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val wrong = mutableListOf<Pair<String, WrongNumber>>()
    private val saved = mutableListOf<Pair<String, RowChange>>()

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
                    detailOf = ActivityPreviewData::detail,
                    editActions = { row -> EditActions(onSave = { saved += row.id to it }) },
                )
            }
        }
    }

    @Test
    fun aCapturedRowsNumberThatLooksWrongIsCorrected() {
        show()
        compose.onAllNodesWithText("Green Basket")[0].performClick()
        // A-02 first: where Valo saw it, what it is linked with.
        compose.onNodeWithTag(ACTIVITY_DETAIL_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithText("An SMS from VM-KESTRL", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Refunded by").performScrollTo().assertIsDisplayed()
        // Edited in place: the note is saved when the user presses Done.
        compose.onNodeWithTag(ACTIVITY_EDIT_NOTE_TEST_TAG).performScrollTo().performTextReplacement("For the party")
        compose.onNodeWithTag(ACTIVITY_EDIT_NOTE_TEST_TAG).performImeAction()
        assertEquals("For the party", saved.single().second.note)
        assertEquals("t1", saved.single().first)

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

    @Test
    fun aReceiptPhotoThumbnailOpensThePhoto() {
        val opened = mutableListOf<String>()
        compose.setContent {
            ValoTheme {
                ReceiptPhotoThumbnail(
                    id = "receipt-1",
                    load = { receiptTestJpeg() },
                    onOpen = { opened += it },
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithTag(ACTIVITY_RECEIPT_PHOTO_TEST_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Receipt photo").assertIsDisplayed()
        compose.onNodeWithTag(ACTIVITY_RECEIPT_PHOTO_TEST_TAG).performClick()
        assertEquals(listOf("receipt-1"), opened)
    }

    private fun receiptTestJpeg(): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Test
    fun openingAPaymentFromTheSearchFieldDoesNotFocusItsName() {
        show()
        compose.onNodeWithTag(ACTIVITY_SEARCH_TEST_TAG).performClick()
        compose.onNodeWithTag(ACTIVITY_SEARCH_TEST_TAG).assertIsFocused()

        compose.onAllNodesWithText("Green Basket")[0].performClick()

        compose.onNodeWithTag(ACTIVITY_DETAIL_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(ACTIVITY_EDIT_PAYEE_TEST_TAG).assertIsNotFocused()
    }

    @Test
    fun openingAPaymentDoesNotFocusItsName() {
        show()
        compose.onAllNodesWithText("Green Basket")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(ACTIVITY_EDIT_PAYEE_TEST_TAG).assertIsNotFocused()
    }
}
