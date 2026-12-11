package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The bottom bar on compact widths (APP_SPEC §7): Home · Activity · [Valo] · Plan · Accounts.
 * Fill it with [ValoBottomBarItem]s and one [ValoBottomBarCentre], the raised Valo button.
 *
 * The bar is `surface.raised` with a `border.subtle` rule on top. The centre button rises
 * [CENTRE_RAISE] above it; that strip is part of the bar's bounds (transparent beside the
 * button), so the whole button takes touches and screen content never hides behind it.
 * Every item is a tab with its label always visible and at least 48 dp of touch target, and
 * the row is a selectable group, so screen readers say "Tab, 2 of 5, selected".
 */
@Composable
fun ValoBottomBar(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    content: @Composable RowScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val top = CENTRE_RAISE.toPx()
                drawRect(colors.surface.raised, topLeft = Offset(0f, top), size = Size(size.width, size.height - top))
                drawRect(colors.border.subtle, topLeft = Offset(0f, top), size = Size(size.width, 1.dp.toPx()))
            }
            .windowInsetsPadding(windowInsets)
            .selectableGroup(),
        verticalAlignment = Alignment.Bottom,
        content = content,
    )
}

/** One section in [ValoBottomBar]: an icon in a pill that fills when [selected], and its label. */
@Composable
fun RowScope.ValoBottomBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: Painter,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .weight(1f)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(top = ITEM_TOP_PADDING, bottom = ITEM_BOTTOM_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LABEL_GAP),
    ) {
        SectionIcon(selected, icon)
        SectionLabel(selected, label)
    }
}

/**
 * The raised Valo button in the middle of [ValoBottomBar]: Valo's mark on an `accent.primary`
 * circle, with its label underneath like the other sections.
 */
@Composable
fun RowScope.ValoBottomBarCentre(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .weight(1f)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(bottom = ITEM_BOTTOM_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LABEL_GAP),
    ) {
        CentreDisc()
        SectionLabel(selected, label)
    }
}

@Composable
private fun PreviewBottomBar(selected: String) {
    ValoBottomBar(windowInsets = WindowInsets(0)) {
        ValoBottomBarItem(selected == "Home", {}, painterResource(R.drawable.ic_valo_nav_home), "Home")
        ValoBottomBarItem(selected == "Activity", {}, painterResource(R.drawable.ic_valo_nav_activity), "Activity")
        ValoBottomBarCentre(selected == "Valo", {}, "Valo")
        ValoBottomBarItem(selected == "Plan", {}, painterResource(R.drawable.ic_valo_nav_plan), "Plan")
        ValoBottomBarItem(selected == "Accounts", {}, painterResource(R.drawable.ic_valo_nav_accounts), "Accounts")
    }
}

@ValoPreviews
@Composable
private fun ValoBottomBarPreview() {
    ValoPreviewTheme {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg)) {
            PreviewBottomBar(selected = "Home")
            PreviewBottomBar(selected = "Valo")
        }
    }
}
