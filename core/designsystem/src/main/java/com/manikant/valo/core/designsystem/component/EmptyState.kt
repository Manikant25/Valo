package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * What a list or screen shows when it has nothing yet (APP_SPEC §10.7, §10.8): Valo, a [title],
 * an optional line of [body] in Valo's voice, and an optional action. Centred, and it wraps at
 * any font scale (no fixed heights).
 *
 * The illustration is Valo's mark until the drawn `ValoCharacter` arrives (S4); it is decorative,
 * so screen readers hear the title (a heading) and the body.
 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_valo_mark),
            contentDescription = null,
            modifier = Modifier
                .padding(bottom = ValoTheme.spacing.sm)
                .size(ILLUSTRATION_SIZE),
        )
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { heading() },
            style = ValoTheme.typography.headlineSm,
            color = ValoTheme.colors.content.primary,
            textAlign = TextAlign.Center,
        )
        if (body != null) {
            Text(
                text = body,
                modifier = Modifier.fillMaxWidth(),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.padding(top = ValoTheme.spacing.sm)) {
                Text(actionLabel, style = ValoTheme.typography.labelLg)
            }
        }
    }
}

/** The mark fills about half of its 108-unit canvas, so Valo itself is about 70 dp across. */
private val ILLUSTRATION_SIZE = 144.dp

@ValoPreviews
@Composable
private fun EmptyStatePreview() {
    ValoPreviewTheme {
        EmptyState(
            title = "No transactions yet",
            body = "When your bank messages arrive, I'll list every payment here, grouped by day.",
            actionLabel = "Import a statement",
            onAction = {},
        )
    }
}

@ValoPreviews
@Composable
private fun EmptyStateTitleOnlyPreview() {
    ValoPreviewTheme {
        EmptyState(title = "Nothing to review")
    }
}
