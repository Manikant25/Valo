package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.Composable
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews

// K-01 in each state, with the synthetic chats in AssistantPreviewData.

@ValoPreviews
@Composable
private fun AssistantAnsweredPreview() {
    ValoPreviewTheme { PreviewScreen(AssistantPreviewData.answered) }
}

@ValoPreviews
@Composable
private fun AssistantFilterChipPreview() {
    ValoPreviewTheme { PreviewScreen(AssistantPreviewData.fuzzy) }
}

@ValoPreviews
@Composable
private fun AssistantCheckingPreview() {
    ValoPreviewTheme { PreviewScreen(AssistantPreviewData.checking) }
}

@ValoPreviews
@Composable
private fun AssistantEmptyPreview() {
    ValoPreviewTheme { PreviewScreen(AssistantPreviewData.empty) }
}

@ValoPreviews
@Composable
private fun AssistantRestingPreview() {
    ValoPreviewTheme { PreviewScreen(AssistantPreviewData.resting) }
}

@ValoPreviews
@Composable
private fun AssistantLiteDeclinePreview() {
    ValoPreviewTheme { PreviewScreen(AssistantPreviewData.liteDecline) }
}

// K-03 with each verdict.

@ValoPreviews
@Composable
private fun ScamCheckScamPreview() {
    ValoPreviewTheme {
        ScamCheckScreen(
            ScamCheckUiState(
                text = "Your KYC has expired and your account will be blocked today. Update at kyc-update.example/now",
                verdict = ScamVerdict.Scam("scam-kyc", ScamText.GENERIC),
            ),
            onTextChange = {},
            onCheck = {},
        )
    }
}

@ValoPreviews
@Composable
private fun ScamCheckClearPreview() {
    ValoPreviewTheme {
        ScamCheckScreen(
            ScamCheckUiState(text = "Your order has shipped and arrives Friday.", verdict = ScamVerdict.NoKnownPattern),
            onTextChange = {},
            onCheck = {},
        )
    }
}

@Composable
private fun PreviewScreen(state: ChatUiState) {
    AssistantScreen(
        state,
        onInputChange = {},
        onSend = {},
        onSuggestion = {},
        onStop = {},
        onClear = {},
        onEditFilter = { _, _, _ -> },
    )
}
