package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.theme.ValoTheme

/* Pieces shared by ValoBottomBar and ValoNavRail. */

@Composable
internal fun SectionIcon(selected: Boolean, icon: Painter) {
    val colors = ValoTheme.colors
    Box(
        modifier = Modifier
            .size(width = INDICATOR_WIDTH, height = INDICATOR_HEIGHT)
            .background(
                if (selected) colors.content.primary.copy(alpha = SELECTED_ALPHA) else Color.Transparent,
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = if (selected) colors.content.primary else colors.content.secondary,
        )
    }
}

@Composable
internal fun SectionLabel(selected: Boolean, label: String) {
    val colors = ValoTheme.colors
    Text(
        text = label,
        style = ValoTheme.typography.labelSm,
        color = if (selected) colors.content.primary else colors.content.secondary,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun CentreDisc() {
    val colors = ValoTheme.colors
    Surface(
        shape = CircleShape,
        color = colors.accent.fill,
        contentColor = colors.accent.onFill,
        modifier = Modifier.size(CENTRE_SIZE),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_valo_mark_monochrome),
            contentDescription = null,
            modifier = Modifier.size(CENTRE_SIZE),
        )
    }
}

internal val CENTRE_SIZE: Dp = 56.dp

/** The selected section's pill: a faint wash of the content colour, as in the flat look. */
private const val SELECTED_ALPHA = 0.09f
internal val INDICATOR_WIDTH: Dp = 56.dp
internal val INDICATOR_HEIGHT: Dp = 32.dp
internal val ITEM_TOP_PADDING: Dp = 8.dp
internal val ITEM_BOTTOM_PADDING: Dp = 12.dp
internal val LABEL_GAP: Dp = 4.dp
internal val RAIL_WIDTH: Dp = 88.dp

/**
 * How far the centre button rises above the bar. Side items and the centre end at the same
 * baseline, so the difference in their heights is the disc minus the side item's pill and top
 * padding, whatever the font scale.
 */
internal val CENTRE_RAISE: Dp = CENTRE_SIZE - INDICATOR_HEIGHT - ITEM_TOP_PADDING
