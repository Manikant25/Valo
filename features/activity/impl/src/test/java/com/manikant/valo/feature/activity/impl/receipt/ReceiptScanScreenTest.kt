package com.manikant.valo.feature.activity.impl.receipt

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.InstrumentType
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReceiptScanScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private var camera = 0
    private var picker = 0
    private var byHand = 0
    private var saves = 0
    private val amounts = mutableListOf<String>()
    private val paidWith = mutableListOf<InstrumentType>()

    private val actions = ReceiptActions(
        onTakePhoto = { camera++ },
        onChoosePhoto = { picker++ },
        onFillInByHand = { byHand++ },
        form = ReceiptFormActions(
            onAmountChange = { amounts += it },
            onPaidWithChange = { paidWith += it },
            onSave = { saves++ },
        ),
    )

    private fun show(state: ReceiptScanUiState) = rule.setContent { ValoTheme { ReceiptScanScreen(state, actions) } }

    private val form = ReceiptForm(
        merchant = "Kestrel Mart",
        amount = "110.52",
        currency = "INR",
        date = LocalDate(2026, 12, 28),
    )

    @Test
    fun `the first step offers the camera and the photo picker`() {
        show(ReceiptScanUiState())
        rule.onNodeWithText("Take a photo").performClick()
        rule.onNodeWithText("Choose a photo").performClick()
        assertEquals(1, camera)
        assertEquals(1, picker)
    }

    @Test
    fun `a photo with no text offers filling in by hand`() {
        show(ReceiptScanUiState(problem = ReceiptProblem.NO_TEXT))
        rule.onNodeWithText("Fill in by hand").performClick()
        assertEquals(1, byHand)
    }

    @Test
    fun `a photo that isn't a receipt says so`() {
        show(ReceiptScanUiState(problem = ReceiptProblem.NOT_A_RECEIPT))
        rule.onNodeWithText("This doesn’t look like a receipt or bill", substring = true).assertExists()
        rule.onNodeWithText("Fill in by hand").performClick()
        assertEquals(1, byHand)
    }

    @Test
    fun `while reading it says the photo is read on the phone`() {
        show(ReceiptScanUiState(step = ReceiptStep.READING))
        rule.onNodeWithText("Reading the receipt on this phone…").assertExists()
    }

    @Test
    fun `the draft's fields are editable and save`() {
        show(ReceiptScanUiState(step = ReceiptStep.EDIT, form = form))
        rule.onNodeWithText("Kestrel Mart").assertExists()
        rule.onNodeWithText("28 Dec 2026").assertExists()
        rule.onNodeWithTag(RECEIPT_AMOUNT_TEST_TAG).performTextReplacement("99.00")
        rule.onNodeWithText("Credit card").performScrollTo().performClick()
        rule.onNodeWithTag(RECEIPT_SAVE_TEST_TAG).performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf("99.00"), amounts)
        assertEquals(listOf(InstrumentType.CREDIT_CARD), paidWith)
        assertEquals(1, saves)
    }

    @Test
    fun `a draft without an amount can't be saved`() {
        show(ReceiptScanUiState(step = ReceiptStep.EDIT, form = form.copy(amount = "")))
        rule.onNodeWithTag(RECEIPT_SAVE_TEST_TAG).performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `the keep-photo question offers keep and don't keep`() {
        val answers = mutableListOf<Boolean>()
        rule.setContent {
            ValoTheme {
                ReceiptScanScreen(
                    ReceiptScanUiState(step = ReceiptStep.EDIT, form = form, askKeepPhoto = true),
                    ReceiptActions(onKeepPhoto = { answers += it }),
                )
            }
        }
        rule.onNodeWithText("Keep the receipt photo?").assertExists()
        rule.onNodeWithText("Keep photo").performClick()
        assertEquals(listOf(true), answers)
    }

    @Test
    fun `a guessed amount is pointed out`() {
        show(ReceiptScanUiState(step = ReceiptStep.EDIT, form = form.copy(amountGuessed = true)))
        rule.onNodeWithText(
            "I couldn’t find a total, so this is the largest amount on the receipt. Please check it.",
        ).assertExists()
    }
}
