package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.LocalValoVisualTier
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.ValoVisualTier

/**
 * Both glass bars over content that runs under them, as in the shell mid-scroll: the screenshot
 * test shows what the blur and its tint draw on Robolectric. The screenshot tests turn animations
 * off, which is the Basic tier (solid tint), so this preview asks for Full to show the blur.
 */
@ValoPreviews
@Composable
private fun GlassBarsPreview() {
    ValoPreviewTheme {
        CompositionLocalProvider(LocalValoVisualTier provides ValoVisualTier.Full) { GlassBars() }
    }
}

@Composable
private fun GlassBars() {
    val glass = rememberGlassState()
    Box(Modifier.height(PREVIEW_HEIGHT)) {
        Column(
            modifier = Modifier
                .glassSource(glass)
                .fillMaxWidth()
                .offset(y = -CONTENT_UNDER_BAR)
                .padding(horizontal = ValoTheme.spacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            ValoTheme.colors.chart.series.forEachIndexed { index, colour ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(STRIPE_HEIGHT)
                        .background(colour, RoundedCornerShape(ValoTheme.spacing.sm)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        "Row ${index + 1}",
                        modifier = Modifier.padding(horizontal = ValoTheme.spacing.md),
                        style = ValoTheme.typography.titleMd,
                        color = ValoTheme.colors.content.onAccent,
                    )
                }
            }
        }
        ValoTopBar(title = "Home", glass = glass, windowInsets = WindowInsets(0)) {
            PrivacyToggleAction(hidden = false, onHiddenChange = {})
        }
        ValoBottomBar(
            modifier = Modifier.align(Alignment.BottomCenter),
            glass = glass,
            windowInsets = WindowInsets(0),
        ) {
            ValoBottomBarItem(true, {}, painterResource(R.drawable.ic_valo_nav_home), "Home")
            ValoBottomBarItem(false, {}, painterResource(R.drawable.ic_valo_nav_activity), "Activity")
            ValoBottomBarCentre(false, {}, "Valo")
            ValoBottomBarItem(false, {}, painterResource(R.drawable.ic_valo_nav_plan), "Plan")
            ValoBottomBarItem(false, {}, painterResource(R.drawable.ic_valo_nav_accounts), "Accounts")
        }
    }
}

private val PREVIEW_HEIGHT = 400.dp
private val STRIPE_HEIGHT = 56.dp
private val CONTENT_UNDER_BAR = 24.dp
