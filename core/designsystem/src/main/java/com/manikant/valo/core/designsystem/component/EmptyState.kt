package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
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
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * What a list or screen shows when it has nothing yet (APP_SPEC §10.7, §10.8): Valo, a [title],
 * an optional line of [body] in Valo's voice, and an optional action. Centred, and it wraps at
 * any font scale (no fixed heights).
 *
 * [art] picks the picture: Valo's mark, or (#211) Valo the coin breathing on a flat disc, with the
 * words rising in after it. Either is decorative, so screen readers hear the title (a heading)
 * and the body.
 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    art: EmptyStateArt = EmptyStateArt.Mark,
) {
    val seated = art == EmptyStateArt.ValoOnDisc
    Column(
        modifier = modifier.padding(
            horizontal = ValoTheme.spacing.gutter,
            // The disc reads as a lighter top than the mark: a little more air around it.
            vertical = if (seated) ValoTheme.spacing.xxxl else ValoTheme.spacing.xxl,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (seated) ValoTheme.spacing.md else ValoTheme.spacing.sm),
    ) {
        if (seated) {
            ValoOnDisc(Modifier.padding(bottom = ValoTheme.spacing.xl))
        } else {
            Image(
                painter = painterResource(R.drawable.ic_valo_mark),
                contentDescription = null,
                modifier = Modifier
                    .padding(bottom = ValoTheme.spacing.sm)
                    .size(ILLUSTRATION_SIZE),
            )
        }
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (seated) Modifier.riseIn(index = 1) else Modifier)
                .semantics { heading() },
            style = ValoTheme.typography.headlineSm,
            color = ValoTheme.colors.content.primary,
            textAlign = TextAlign.Center,
        )
        if (body != null) {
            Text(
                text = body,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (seated) Modifier.riseIn(index = 2) else Modifier),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            ValoButton(
                onClick = onAction,
                modifier = Modifier
                    .padding(top = ValoTheme.spacing.sm)
                    .then(if (seated) Modifier.riseIn(index = 3) else Modifier),
            ) {
                Text(actionLabel)
            }
        }
    }
}

/** The picture at the top of an [EmptyState]. */
enum class EmptyStateArt {
    /** Valo's mark, the launcher icon's coin. */
    Mark,

    /** Valo the coin alone (no hands or feet), idle, resting on a flat `surface.card` disc. */
    ValoOnDisc,
}

/** Valo idle, the coin alone, on a flat disc in the card colour, centre on centre. */
@Composable
private fun ValoOnDisc(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(DISC_SIZE)
            .background(ValoTheme.colors.surface.card, ValoTheme.shapes.full),
        contentAlignment = Alignment.Center,
    ) {
        ValoCharacter(
            mood = ValoMood.Idle,
            size = SEATED_VALO_SIZE,
            // Valo's canvas is wider than the disc (the coin is what has to fit), and the coin
            // sits a little above the canvas's middle.
            modifier = Modifier
                .wrapContentSize(unbounded = true)
                .offset(y = SEATED_VALO_SIZE * COIN_CENTRE_OFFSET),
            limbs = false,
        )
    }
}

/** The mark fills about half of its 108-unit canvas, so Valo itself is about 70 dp across. */
private val ILLUSTRATION_SIZE = 144.dp

/** As on the artboards: a 120 dp disc with Valo's coin, 80 dp across, on it. */
private val DISC_SIZE = 120.dp

/** The coin is 62 % of Valo's canvas. */
private val SEATED_VALO_SIZE = 129.dp

/** Valo's canvas centre (y 50 of 100) less its coin's centre (y 48): centres the coin itself. */
private const val COIN_CENTRE_OFFSET = 0.02f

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
private fun EmptyStateValoOnDiscPreview() {
    ValoPreviewTheme {
        EmptyState(
            title = "No transactions yet",
            body = "When your bank messages arrive, I'll list every payment here, grouped by day.",
            art = EmptyStateArt.ValoOnDisc,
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
