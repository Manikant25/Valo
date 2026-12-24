package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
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
 * keeps it clear of the top bar and the system bars, and those insets are consumed, so an
 * `imePadding()` inside adds only what the keyboard covers beyond them.
 *
 * The top bar is glass (#211): apply the padding inside the scroll
 * (`verticalScroll(…).padding(padding)`) and the content scrolls under the bar, blurred, while
 * the first item still starts below it.
 */
@Composable
fun ValoScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val glass = rememberGlassState()
    Scaffold(
        modifier = modifier,
        topBar = { ValoTopBar(title = title, onBack = onBack, glass = glass, actions = actions) },
        containerColor = ValoTheme.colors.background.canvas,
        contentColor = ValoTheme.colors.content.primary,
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding)
                .glassSource(glass),
        ) {
            content(padding)
        }
    }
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
