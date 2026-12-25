package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import com.manikant.valo.core.designsystem.component.GlassEdge
import com.manikant.valo.core.designsystem.component.GlassPanel
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.glassSource
import com.manikant.valo.core.designsystem.component.rememberGlassState
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The chat's frame (#211): a glass [header] at the top and a glass [composer] at the bottom (with
 * [aboveComposer], the suggestions, just over it) stay put, while the [conversation] fills the
 * screen and scrolls under them and under the shell's bars. The conversation gets the content
 * padding that keeps its first and last bubbles clear of all of them at rest, and the modifier
 * that makes it the glass's source and keeps it above the keyboard.
 */
@Composable
internal fun ChatFrame(
    header: @Composable () -> Unit,
    aboveComposer: @Composable ColumnScope.() -> Unit,
    composer: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    conversation: @Composable (contentPadding: PaddingValues, modifier: Modifier) -> Unit,
) {
    val glass = rememberGlassState()
    val bars = LocalBarsPadding.current
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    var headerHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    Box(
        modifier
            .fillMaxSize()
            .padding(start = bars.calculateStartPadding(direction), end = bars.calculateEndPadding(direction)),
    ) {
        conversation(
            with(density) {
                PaddingValues(
                    start = ValoTheme.spacing.gutter,
                    end = ValoTheme.spacing.gutter,
                    top = bars.calculateTopPadding() + headerHeight.toDp() + ValoTheme.spacing.md,
                    bottom = bars.calculateBottomPadding() + bottomHeight.toDp() + ValoTheme.spacing.md,
                )
            },
            // The shell has consumed the bars' insets, so imePadding adds only what the keyboard
            // covers beyond the bottom bar: the list shrinks by that much and stays clear of it.
            Modifier
                .fillMaxSize()
                .glassSource(glass)
                .imePadding(),
        )
        GlassPanel(
            glass,
            GlassEdge.Bottom,
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = bars.calculateTopPadding())
                .fillMaxWidth()
                .onSizeChanged { headerHeight = it.height },
        ) { header() }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = bars.calculateBottomPadding())
                .imePadding()
                .onSizeChanged { bottomHeight = it.height },
        ) {
            aboveComposer()
            GlassPanel(glass, GlassEdge.Top, Modifier.fillMaxWidth()) { composer() }
        }
    }
}
