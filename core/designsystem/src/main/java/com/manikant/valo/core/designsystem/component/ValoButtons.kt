package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The primary button (APP_SPEC §10.7, restyled for #211): a flat bronze pill, 56 dp tall, with a
 * 16 sp label. One per screen at most; secondary actions use [ValoOutlinedButton] or a text button.
 * [colors] is for the rare destructive confirm (`status.critical`); everything else keeps the
 * default bronze.
 */
@Composable
fun ValoButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ValoButtonDefaults.primaryColors(),
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = ValoButtonDefaults.PrimaryHeight),
        enabled = enabled,
        shape = ValoTheme.shapes.button,
        colors = colors,
        elevation = null,
        contentPadding = ValoButtonDefaults.ContentPadding,
    ) {
        ProvideTextStyle(ValoTheme.typography.button) { content() }
    }
}

/**
 * The secondary button: a hairline pill, 48 dp tall, with the label in `content.primary`. The
 * outline is `border.strong` so the pill reads as a control (3:1) on every ground.
 */
@Composable
fun ValoOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = ValoButtonDefaults.SecondaryHeight),
        enabled = enabled,
        shape = ValoTheme.shapes.button,
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = colors.content.primary,
            disabledContentColor = colors.content.disabled,
        ),
        border = BorderStroke(ValoTheme.spacing.hairline, if (enabled) colors.border.strong else colors.border.subtle),
        contentPadding = ValoButtonDefaults.ContentPadding,
    ) {
        ProvideTextStyle(ValoTheme.typography.button) { content() }
    }
}

/** Sizes and colours shared by Valo's buttons. */
object ValoButtonDefaults {
    val PrimaryHeight: Dp = 56.dp
    val SecondaryHeight: Dp = 48.dp
    val ContentPadding: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 8.dp)

    /** Bronze fill with its dark label; disabled sits back as a quiet grey pill. */
    @Composable
    fun primaryColors(): ButtonColors {
        val colors = ValoTheme.colors
        return ButtonDefaults.buttonColors(
            containerColor = colors.accent.fill,
            contentColor = colors.accent.onFill,
            disabledContainerColor = colors.surface.quiet,
            disabledContentColor = colors.content.disabled,
        )
    }
}

/** The hairline between grouped rows: `border.subtle`, 1 dp. */
@Composable
fun ValoDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = ValoTheme.spacing.hairline,
        color = ValoTheme.colors.border.subtle,
    )
}

@ValoPreviews
@Composable
private fun ValoButtonsPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            ValoButton(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("Get started") }
            ValoButton(onClick = {}, modifier = Modifier.fillMaxWidth(), enabled = false) { Text("Continue") }
            ValoOutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("Choose a file") }
            ValoDivider()
            TextButton(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("Moving from another phone?") }
        }
    }
}
