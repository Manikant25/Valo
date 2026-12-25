package com.manikant.valo.feature.lock.impl

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull

/**
 * L-01 App lock (APP_SPEC §3): Valo holding a padlock, "Unlock Valo", and the button that shows
 * `BiometricPrompt` again after the user closes it. The splash's coin lands on this Valo when Valo
 * starts locked. [message] is the system's text for a failed attempt, such as its lockout: a new
 * one shakes Valo and plays the reject haptic.
 *
 * [opening] (after a successful unlock) plays the way out: the confirm haptic, Valo lifts the
 * shackle, drops the padlock, opens its eyes and hops, then the screen fades and [onOpened] lets
 * the app through. Under reduced motion Valo is simply open and the screen goes at once.
 */
@Composable
internal fun LockScreen(
    action: LockAction,
    message: String?,
    onUnlock: () -> Unit,
    onOpenWithoutScreenLock: () -> Unit,
    modifier: Modifier = Modifier,
    opening: Boolean = false,
    onOpened: () -> Unit = {},
) {
    val spacing = ValoTheme.spacing
    val motion = rememberLockMotion(opening, message, onOpened)
    Column(
        modifier = modifier
            .testTag(LOCK_TEST_TAG)
            .graphicsLayer { alpha = motion.fade.value }
            .fillMaxSize()
            .background(ValoTheme.colors.background.canvas)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.gutter, vertical = spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.md, Alignment.CenterVertically),
    ) {
        LockedValo(motion)
        Text(
            text = stringResource(R.string.lock_title),
            modifier = Modifier
                .padding(top = spacing.xs)
                .semantics { heading() },
            style = ValoTheme.typography.headlineLg,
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

/** Valo with the padlock on its flat disc; it shakes and opens with [motion]. */
@Composable
private fun LockedValo(motion: LockMotion) {
    Box(
        modifier = Modifier
            .size(LOCK_DISC)
            .background(ValoTheme.colors.surface.card, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        ValoCharacter(
            mood = ValoMood.Locked,
            size = ValoCharacterSize.Hero,
            contentDescription = stringResource(R.string.lock_character),
            modifier = Modifier
                .valoLandingSpot(LocalValoLandingSpot.current)
                .graphicsLayer { translationX = motion.shake.value * SHAKE_DISTANCE.toPx() },
            unlock = { motion.unlock.value },
        )
    }
}

/** The lock screen's moving parts: the padlock coming off, the screen's fade, Valo's shake. */
private class LockMotion {
    val unlock = Animatable(0f)
    val fade = Animatable(1f)
    val shake = Animatable(0f)
}

/**
 * Plays [opening] (confirm, padlock off, fade, then [onOpened]) and a shake with the reject haptic
 * for each new [message]: one there before the screen showed stays still.
 */
@Composable
private fun rememberLockMotion(opening: Boolean, message: String?, onOpened: () -> Unit): LockMotion {
    val motion = ValoTheme.motion
    val haptics = LocalValoHaptics.current
    val parts = remember { LockMotion() }
    val opened by rememberUpdatedState(onOpened)
    LaunchedEffect(opening) {
        if (!opening) {
            parts.unlock.snapTo(0f)
            parts.fade.snapTo(1f)
            return@LaunchedEffect
        }
        haptics.perform(ValoHapticEvent.Confirm)
        if (!motion.reduceMotion) {
            parts.unlock.animateTo(1f, tween(UNLOCK_MILLIS, easing = motion.standardEasing))
            parts.fade.animateTo(0f, tween(motion.mediumMillis))
        }
        opened()
    }
    val currentMessage by rememberUpdatedState(message)
    LaunchedEffect(Unit) {
        snapshotFlow { currentMessage }.drop(1).filterNotNull().collect {
            haptics.perform(ValoHapticEvent.Reject)
            if (!motion.reduceMotion) parts.shake.shake()
        }
    }
    return parts
}

@Composable
private fun LockButton(label: String, onClick: () -> Unit) {
    // The press only opens the system's prompt: the unlock itself confirms, a failure rejects.
    ValoButton(
        onClick = onClick,
        haptic = ValoHapticEvent.Tick,
        modifier = Modifier
            .padding(top = ValoTheme.spacing.sm)
            .widthIn(max = TEXT_WIDTH)
            .fillMaxWidth()
            .testTag(LOCK_BUTTON_TEST_TAG),
    ) {
        Text(label)
    }
}

/** Lets UI tests find the screen and its button. */
const val LOCK_TEST_TAG = "lock"
internal const val LOCK_BUTTON_TEST_TAG = "lock-button"

private val TEXT_WIDTH = 360.dp

/** The flat disc Valo sits on, as wide as the drawing. */
private val LOCK_DISC = 160.dp

/** How long Valo takes to put the padlock down before the screen fades. */
private const val UNLOCK_MILLIS = 650
private val SHAKE_DISTANCE = 12.dp

/** A short side-to-side shake, settling back to 0 (the value is a fraction of the distance). */
private suspend fun Animatable<Float, AnimationVector1D>.shake() {
    animateTo(
        0f,
        keyframes {
            durationMillis = SHAKE_MILLIS
            SHAKE_STEPS.forEachIndexed { index, x -> x at SHAKE_MILLIS * (index + 1) / (SHAKE_STEPS.size + 1) }
        },
    )
}

private const val SHAKE_MILLIS = 420
private val SHAKE_STEPS = listOf(-1f, 1f, -0.66f, 0.66f, -0.33f, 0.33f)

@ValoPreviews
@Composable
private fun LockScreenPreview() {
    ValoPreviewTheme {
        LockScreen(action = LockAction.Unlock, message = null, onUnlock = {}, onOpenWithoutScreenLock = {})
    }
}
