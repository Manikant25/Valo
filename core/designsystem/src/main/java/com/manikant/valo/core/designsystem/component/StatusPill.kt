package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.motion.gentlePulse
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * A short status label such as "On track" or "Due in 3 days" (APP_SPEC §10.7): the tone's
 * container, its icon and [text] in `content.primary`. The icon is decorative, since [text]
 * already says what the status is; screen readers hear the text once. [pulseIcon] gives the icon
 * a [gentlePulse]: only for a scam.
 */
@Composable
fun StatusPill(text: String, tone: StatusTone, modifier: Modifier = Modifier, pulseIcon: Boolean = false) {
    val colors = tone.colors
    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .background(colors.container, ValoTheme.shapes.chip)
            .padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        Icon(
            painter = painterResource(tone.icon),
            contentDescription = null,
            tint = colors.icon,
            modifier = Modifier
                .then(if (pulseIcon) Modifier.gentlePulse() else Modifier)
                .size(PILL_ICON_SIZE),
        )
        Text(text = text, style = ValoTheme.typography.labelSm, color = ValoTheme.colors.content.primary)
    }
}

private val PILL_ICON_SIZE = 16.dp

@ValoPreviews
@Composable
private fun StatusPillPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            StatusPill("On track", StatusTone.Positive)
            StatusPill("Due in 3 days", StatusTone.Caution)
            StatusPill("Overdue", StatusTone.Critical)
            StatusPill("New", StatusTone.Info)
        }
    }
}
