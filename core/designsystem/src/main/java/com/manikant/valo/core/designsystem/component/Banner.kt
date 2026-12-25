package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.motion.gentlePulse
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * A notice across the top of a screen or card (APP_SPEC §10.7): low coverage, lite mode, a
 * revoked permission. Info, caution or critical, on the tone's container with its icon.
 *
 * [actionLabel] and [onAction] add one text button; [onDismiss] adds a close button (48 dp,
 * labelled "Dismiss"). Screen readers announce the banner politely when it appears. [pulseIcon]
 * gives the icon a [gentlePulse]: only for a scam warning.
 */
@Composable
fun Banner(
    message: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    pulseIcon: Boolean = false,
) {
    val colors = tone.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = ValoTheme.shapes.lg,
        color = colors.container,
        contentColor = ValoTheme.colors.content.primary,
    ) {
        Row(
            modifier = Modifier.padding(
                start = ValoTheme.spacing.lg,
                top = ValoTheme.spacing.md,
                end = if (onDismiss == null) ValoTheme.spacing.lg else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            Icon(
                painter = painterResource(tone.icon),
                contentDescription = null,
                tint = colors.icon,
                modifier = Modifier
                    .padding(top = ValoTheme.spacing.xxs)
                    .then(if (pulseIcon) Modifier.gentlePulse() else Modifier)
                    .size(BANNER_ICON_SIZE),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = if (actionLabel == null) ValoTheme.spacing.md else 0.dp),
            ) {
                if (title != null) Text(title, style = ValoTheme.typography.titleSm)
                Text(message, style = ValoTheme.typography.bodyMd)
                if (actionLabel != null && onAction != null) {
                    TextButton(
                        onClick = onAction,
                        colors = ButtonDefaults.textButtonColors(contentColor = ValoTheme.colors.content.primary),
                    ) {
                        Text(actionLabel, style = ValoTheme.typography.labelLg)
                    }
                }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.Top)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_valo_close),
                        contentDescription = stringResource(R.string.valo_dismiss),
                        tint = ValoTheme.colors.content.secondary,
                    )
                }
            }
        }
    }
}

private val BANNER_ICON_SIZE = 20.dp

@ValoPreviews
@Composable
private fun BannerPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            Banner(
                message = "I can account for 71% of this month's spending.",
                tone = StatusTone.Caution,
                title = "Some money is unexplained",
                actionLabel = "See what's missing",
                onAction = {},
                onDismiss = {},
            )
            Banner(message = "Download Valo's brain for open questions.", tone = StatusTone.Info, onDismiss = {})
            Banner(message = "This message looks like a scam.", tone = StatusTone.Critical)
            Banner(message = "You're under budget in every category.", tone = StatusTone.Positive)
        }
    }
}
