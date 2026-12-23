package com.manikant.valo.feature.lock.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.character.LocalValoLandingSpot
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.character.valoLandingSpot
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * L-01 App lock (APP_SPEC §3): Valo holding a padlock, "Unlock Valo", and the button that shows
 * `BiometricPrompt` again after the user closes it. The splash's coin lands on this Valo when Valo
 * starts locked. [message] is the system's text for a failed attempt, such as its lockout.
 */
@Composable
internal fun LockScreen(
    action: LockAction,
    message: String?,
    onUnlock: () -> Unit,
    onOpenWithoutScreenLock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = ValoTheme.spacing
    Column(
        modifier = modifier
            .testTag(LOCK_TEST_TAG)
            .fillMaxSize()
            .background(ValoTheme.colors.background.canvas)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.gutter, vertical = spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.md, Alignment.CenterVertically),
    ) {
        ValoCharacter(
            mood = ValoMood.Locked,
            size = ValoCharacterSize.Hero,
            contentDescription = stringResource(R.string.lock_character),
            modifier = Modifier.valoLandingSpot(LocalValoLandingSpot.current),
        )
        Text(
            text = stringResource(R.string.lock_title),
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.headlineSm,
            color = ValoTheme.colors.content.primary,
            textAlign = TextAlign.Center,
        )
        val body = if (action == LockAction.OpenWithoutScreenLock) R.string.lock_no_screen_lock else R.string.lock_body
        Text(
            text = stringResource(body),
            modifier = Modifier.widthIn(max = TEXT_WIDTH),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
            textAlign = TextAlign.Center,
        )
        if (message != null) {
            Text(
                text = message,
                modifier = Modifier
                    .widthIn(max = TEXT_WIDTH)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.status.critical,
                textAlign = TextAlign.Center,
            )
        }
        when (action) {
            LockAction.None -> Unit

            LockAction.Unlock -> LockButton(stringResource(R.string.lock_unlock), onUnlock)

            LockAction.OpenWithoutScreenLock -> LockButton(
                stringResource(R.string.lock_open_without_lock),
                onOpenWithoutScreenLock,
            )
        }
    }
}

@Composable
private fun LockButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .padding(top = ValoTheme.spacing.sm)
            .widthIn(max = TEXT_WIDTH)
            .fillMaxWidth()
            .testTag(LOCK_BUTTON_TEST_TAG),
    ) {
        Text(label, style = ValoTheme.typography.labelLg)
    }
}

/** Lets UI tests find the screen and its button. */
const val LOCK_TEST_TAG = "lock"
internal const val LOCK_BUTTON_TEST_TAG = "lock-button"

private val TEXT_WIDTH = 360.dp

@ValoPreviews
@Composable
private fun LockScreenPreview() {
    ValoPreviewTheme {
        LockScreen(action = LockAction.Unlock, message = null, onUnlock = {}, onOpenWithoutScreenLock = {})
    }
}
