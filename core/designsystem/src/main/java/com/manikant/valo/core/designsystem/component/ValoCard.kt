package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The standard card (APP_SPEC §10.7): `radius.xl`, `surface.card`, `border.card`.
 * The content colour flows to `Text` and icons through `LocalContentColor`, so they switch with
 * the theme. Light theme gets a soft 1 dp shadow; dark theme relies on tonal surfaces only.
 */
@Composable
fun ValoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    val shadow = if (colors.isDark) 0.dp else 1.dp
    val border = BorderStroke(1.dp, colors.border.card)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(ValoTheme.spacing.lg), content = content)
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = ValoTheme.shapes.card,
            color = colors.surface.card,
            contentColor = colors.content.primary,
            shadowElevation = shadow,
            border = border,
            content = body,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = ValoTheme.shapes.card,
            color = colors.surface.card,
            contentColor = colors.content.primary,
            shadowElevation = shadow,
            border = border,
            content = body,
        )
    }
}

@ValoPreviews
@Composable
private fun ValoCardPreview() {
    ValoPreviewTheme {
        ValoCard(Modifier.padding(16.dp)) {
            Text("Spent this month", style = ValoTheme.typography.titleMd)
            Text("₹46,800", style = ValoTheme.typography.amountLg)
            Text(
                "92% of spending accounted for",
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
        }
    }
}
