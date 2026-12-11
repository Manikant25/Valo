package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * A screen outside the main sections (Settings, Alerts, a detail screen): [ValoTopBar] with an
 * optional back arrow and [actions], on `background.canvas`. [content] gets the padding that
 * keeps it clear of the top bar and the system bars.
 */
@Composable
fun ValoScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = { ValoTopBar(title = title, onBack = onBack, actions = actions) },
        containerColor = ValoTheme.colors.background.canvas,
        contentColor = ValoTheme.colors.content.primary,
        content = content,
    )
}

@ValoPreviews
@Composable
private fun ValoScaffoldPreview() {
    ValoPreviewTheme {
        ValoScaffold(title = "Alerts", onBack = {}) { padding ->
            EmptyState(
                title = "No alerts yet",
                body = "Pace alerts, due dates and scam warnings will collect here.",
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .fillMaxWidth(),
            )
        }
    }
}
