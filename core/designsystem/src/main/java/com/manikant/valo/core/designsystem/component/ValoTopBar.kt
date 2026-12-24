package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.pressScale
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The top bar (APP_SPEC §7): the screen [title] (a heading for screen readers), an optional
 * back arrow (a press shrinks it, a tap plays the tick haptic), and [actions] at the end. On
 * the app's main sections the actions are [PrivacyToggleAction], [AlertsAction] and
 * [AvatarAction], in that order.
 *
 * It is glass (#211): give it the screen's [glass] and the content scrolls under it, blurred
 * through the canvas tint, with a hairline where the bar meets it. Without [glass] it is the
 * nearly solid tint.
 */
@Composable
fun ValoTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    glass: GlassState? = null,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(modifier) {
        GlassLayer(glass, GlassEdge.Bottom, Modifier.matchParentSize())
        TopAppBarContent(title, onBack, windowInsets, actions)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopAppBarContent(
    title: String,
    onBack: (() -> Unit)?,
    windowInsets: WindowInsets,
    actions: @Composable RowScope.() -> Unit,
) {
    val colors = ValoTheme.colors
    TopAppBar(
        title = {
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.headlineSm,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            if (onBack != null) {
                val haptics = LocalValoHaptics.current
                val interactionSource = remember { MutableInteractionSource() }
                IconButton(
                    onClick = {
                        haptics.perform(ValoHapticEvent.Tick)
                        onBack()
                    },
                    modifier = Modifier.pressScale(interactionSource),
                    interactionSource = interactionSource,
                ) {
                    Icon(painterResource(R.drawable.ic_valo_back), stringResource(R.string.valo_back))
                }
            }
        },
        actions = actions,
        windowInsets = windowInsets,
        colors = TopAppBarDefaults.topAppBarColors(
            // The glass behind draws the bar.
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = colors.content.primary,
            navigationIconContentColor = colors.content.primary,
            actionIconContentColor = colors.content.primary,
        ),
    )
}

/**
 * Privacy mode (T-04): an eye that hides every amount in the app. A toggle for screen readers:
 * "Hide amounts", on or off. The icon shows the current state: an open eye while amounts show,
 * a crossed-out eye while they're hidden. Showing amounts plays the reveal haptic, hiding them a
 * tick. The amounts themselves only swap their text (see `AmountText`).
 */
@Composable
fun PrivacyToggleAction(hidden: Boolean, onHiddenChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.valo_privacy_mode)
    val state = stringResource(if (hidden) R.string.valo_privacy_on else R.string.valo_privacy_off)
    val haptics = LocalValoHaptics.current
    IconToggleButton(
        checked = hidden,
        onCheckedChange = { hide ->
            haptics.perform(if (hide) ValoHapticEvent.Tick else ValoHapticEvent.Reveal)
            onHiddenChange(hide)
        },
        modifier = modifier.semantics {
            contentDescription = label
            stateDescription = state
        },
    ) {
        Icon(
            painter = painterResource(if (hidden) R.drawable.ic_valo_eye_off else R.drawable.ic_valo_eye),
            contentDescription = null,
            tint = ValoTheme.colors.content.primary,
        )
    }
}

/**
 * The alerts bell (N-01) with a badge while [unread] is above zero. Screen readers hear
 * "Alerts" or "Alerts, 3 new". Counts above 99 show as "99+".
 */
@Composable
fun AlertsAction(unread: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = if (unread > 0) {
        pluralStringResource(R.plurals.valo_alerts_unread, unread, unread)
    } else {
        stringResource(R.string.valo_alerts)
    }
    IconButton(onClick = onClick, modifier = modifier.semantics { contentDescription = description }) {
        BadgedBox(
            badge = {
                if (unread > 0) {
                    Badge(
                        containerColor = ValoTheme.colors.accent.primary,
                        contentColor = ValoTheme.colors.content.onAccent,
                    ) {
                        Text(if (unread > MAX_BADGE_COUNT) "$MAX_BADGE_COUNT+" else unread.toString())
                    }
                }
            },
        ) {
            Icon(painterResource(R.drawable.ic_valo_bell), contentDescription = null)
        }
    }
}

/** The avatar at the end of the top bar; it opens Settings (T-01). */
@Composable
fun AvatarAction(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(painterResource(R.drawable.ic_valo_person), stringResource(R.string.valo_settings))
    }
}

private const val MAX_BADGE_COUNT = 99

@ValoPreviews
@Composable
private fun ValoTopBarPreview() {
    ValoPreviewTheme {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            ValoTopBar(title = "Activity", windowInsets = WindowInsets(0)) {
                PrivacyToggleAction(hidden = false, onHiddenChange = {})
                AlertsAction(unread = 3, onClick = {})
                AvatarAction(onClick = {})
            }
            ValoTopBar(title = "Home", windowInsets = WindowInsets(0)) {
                PrivacyToggleAction(hidden = true, onHiddenChange = {})
                AlertsAction(unread = 0, onClick = {})
                AvatarAction(onClick = {})
            }
            ValoTopBar(title = "Settings", onBack = {}, windowInsets = WindowInsets(0))
        }
    }
}
