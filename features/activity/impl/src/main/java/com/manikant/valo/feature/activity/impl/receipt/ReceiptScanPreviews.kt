package com.manikant.valo.feature.activity.impl.receipt

import androidx.compose.runtime.Composable
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.model.InstrumentType
import kotlinx.datetime.LocalDate

// Receipt scanning (#304) in each step, with a made-up receipt.

@ValoPreviews
@Composable
private fun ReceiptChoosePreview() {
    ValoPreviewTheme { ReceiptScanScreen(ReceiptScanUiState(), ReceiptActions()) }
}

@ValoPreviews
@Composable
private fun ReceiptNoTextPreview() {
    ValoPreviewTheme { ReceiptScanScreen(ReceiptScanUiState(problem = ReceiptProblem.NO_TEXT), ReceiptActions()) }
}

@ValoPreviews
@Composable
private fun ReceiptReadingPreview() {
    ValoPreviewTheme { ReceiptScanScreen(ReceiptScanUiState(step = ReceiptStep.READING), ReceiptActions()) }
}

@ValoPreviews
@Composable
private fun ReceiptDraftPreview() {
    ValoPreviewTheme {
        ReceiptScanScreen(
            ReceiptScanUiState(
                step = ReceiptStep.EDIT,
                form = ReceiptForm(
                    merchant = "Kestrel Mart",
                    amount = "110.52",
                    currency = "INR",
                    date = LocalDate.parse("2026-12-28"),
                    paidWith = InstrumentType.DEBIT_CARD,
                ),
            ),
            ReceiptActions(),
        )
    }
}

@ValoPreviews
@Composable
private fun ReceiptGuessedAmountPreview() {
    ValoPreviewTheme {
        ReceiptScanScreen(
            ReceiptScanUiState(
                step = ReceiptStep.EDIT,
                form = ReceiptForm(
                    merchant = "Corner Stall",
                    amount = "30.00",
                    currency = "INR",
                    date = LocalDate.parse("2026-12-30"),
                    amountGuessed = true,
                ),
            ),
            ReceiptActions(),
        )
    }
}
