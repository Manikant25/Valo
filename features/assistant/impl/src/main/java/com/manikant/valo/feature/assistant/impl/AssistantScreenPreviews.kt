package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.Composable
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
