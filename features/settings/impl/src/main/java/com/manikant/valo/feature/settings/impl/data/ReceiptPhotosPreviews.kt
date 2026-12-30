package com.manikant.valo.feature.settings.impl.data

import androidx.compose.runtime.Composable
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.model.ReceiptPhoto
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

// Receipt photos (#304) with a made-up receipt, and with none kept.

@ValoPreviews
@Composable
private fun ReceiptPhotosListPreview() {
    ValoPreviewTheme {
        ReceiptPhotosScreen(
            ReceiptPhotosUiState.Shown(
                listOf(
                    ReceiptPhoto(
                        id = "raw-1",
                        savedAt = Instant.parse("2026-12-28T13:00:00Z"),
                        merchant = "Kestrel Mart",
                        amount = Money(PREVIEW_MINOR, Currency.INR),
                        date = LocalDate.parse("2026-12-28"),
                        bytes = PREVIEW_BYTES,
                    ),
                    ReceiptPhoto(
                        id = "raw-2",
                        savedAt = Instant.parse("2026-12-20T09:00:00Z"),
                        merchant = null,
                        amount = Money(PREVIEW_SMALL_MINOR, Currency.INR),
                        date = LocalDate.parse("2026-12-20"),
                        bytes = PREVIEW_SMALL_BYTES,
                    ),
                ),
            ),
            onBack = {},
            onOpen = {},
        )
    }
}

@ValoPreviews
@Composable
private fun ReceiptPhotosEmptyPreview() {
    ValoPreviewTheme { ReceiptPhotosScreen(ReceiptPhotosUiState.Shown(emptyList()), onBack = {}, onOpen = {}) }
}

private const val PREVIEW_MINOR = 23_625L
private const val PREVIEW_BYTES = 214_000
private const val PREVIEW_SMALL_MINOR = 4_000L
private const val PREVIEW_SMALL_BYTES = 96_000
