package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The navigation rail on medium and expanded widths (tablets, an unfolded foldable). The Valo
 * button ([ValoNavRailCentre]) leads, then the sections as [ValoNavRailItem]s. `surface.raised`
 * with a `border.subtle` rule on the edge that faces the content.
 */
@Composable
fun ValoNavRail(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
    header: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    Surface(color = colors.surface.raised, modifier = modifier.fillMaxHeight()) {
        Row {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .windowInsetsPadding(windowInsets)
                    .widthIn(min = RAIL_WIDTH)
                    .padding(vertical = ValoTheme.spacing.lg)
                    .selectableGroup(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
            ) {
                header()
                Spacer(Modifier.size(ValoTheme.spacing.sm))
                content()
            }
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(colors.border.subtle),
            )
        }
    }
}

/** One section in [ValoNavRail]. */
@Composable
fun ValoNavRailItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: Painter,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .widthIn(min = RAIL_WIDTH)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(vertical = ValoTheme.spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LABEL_GAP),
    ) {
        SectionIcon(selected, icon)
        SectionLabel(selected, label)
    }
}

/** The Valo button at the top of [ValoNavRail]. */
@Composable
fun ValoNavRailCentre(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .widthIn(min = RAIL_WIDTH)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LABEL_GAP),
    ) {
        CentreDisc()
        SectionLabel(selected, label)
    }
}

@ValoPreviews
@Composable
private fun ValoNavRailPreview() {
    ValoPreviewTheme {
        ValoNavRail(
            windowInsets = WindowInsets(0),
            header = { ValoNavRailCentre(selected = false, onClick = {}, label = "Valo") },
        ) {
            ValoNavRailItem(false, {}, painterResource(R.drawable.ic_valo_nav_home), "Home")
            ValoNavRailItem(true, {}, painterResource(R.drawable.ic_valo_nav_activity), "Activity")
            ValoNavRailItem(false, {}, painterResource(R.drawable.ic_valo_nav_plan), "Plan")
            ValoNavRailItem(false, {}, painterResource(R.drawable.ic_valo_nav_accounts), "Accounts")
        }
    }
}
