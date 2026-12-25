package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.pressScale
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The standard card (APP_SPEC §10.7, restyled for #211): flat, `radius.xl`, `surface.card`, with
 * no outline and no shadow; the card's tone against the canvas sets it apart in both themes.
 * The content colour flows to `Text` and icons through `LocalContentColor`, so they switch with
 * the theme.
 *
 * A card with [onClick] shrinks a little while pressed ([pressScale]) and plays [haptic] when
 * tapped: none by default, a tick where the tap opens or selects something.
 */
@Composable
fun ValoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    haptic: ValoHapticEvent? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(ValoTheme.spacing.lg), content = content)
    }
    if (onClick != null) {
        val haptics = LocalValoHaptics.current
        val interactionSource = remember { MutableInteractionSource() }
        Surface(
            onClick = {
                haptic?.let(haptics::perform)
                onClick()
            },
            modifier = modifier.pressScale(interactionSource),
            interactionSource = interactionSource,
            shape = ValoTheme.shapes.card,
            color = colors.surface.card,
            contentColor = colors.content.primary,
            content = body,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = ValoTheme.shapes.card,
            color = colors.surface.card,
            contentColor = colors.content.primary,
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
