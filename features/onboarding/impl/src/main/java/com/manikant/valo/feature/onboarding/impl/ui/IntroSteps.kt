package com.manikant.valo.feature.onboarding.impl.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R

/** O-02 Welcome. */
@Composable
internal fun WelcomeStep(onStart: () -> Unit, onMoving: () -> Unit) = WelcomeContent(onStart, onMoving)

@Composable
internal fun WelcomeContent(onStart: () -> Unit, onMoving: () -> Unit, modifier: Modifier = Modifier) {
    StepLayout(
        title = stringResource(R.string.onboarding_welcome_title),
        primaryLabel = stringResource(R.string.onboarding_welcome_start),
        onPrimary = onStart,
        secondaryLabel = stringResource(R.string.onboarding_welcome_moving),
        onSecondary = onMoving,
        modifier = modifier,
        hero = {
            ValoCharacter(
                mood = ValoMood.Happy,
                size = ValoCharacterSize.Hero,
                contentDescription = stringResource(R.string.onboarding_valo_waving),
            )
        },
    ) {
        listOf(
            "🔒" to R.string.onboarding_welcome_on_phone,
            "👁" to R.string.onboarding_welcome_reads,
            "💬" to R.string.onboarding_welcome_plain,
            "📴" to R.string.onboarding_welcome_offline,
        ).forEach { (icon, text) -> PromiseRow(icon, text) }
    }
}

@Composable
private fun PromiseRow(icon: String, @StringRes text: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Decorative: the words carry the meaning.
        Text(icon, style = ValoTheme.typography.titleMd, modifier = Modifier.padding(end = ValoTheme.spacing.xs))
        Text(stringResource(text), style = ValoTheme.typography.bodyLg)
    }
}

/** O-03 Privacy promise and terms. Agreeing covers the terms only; each source is asked for in O-07. */
@Composable
internal fun PrivacyStep(onAgree: () -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    StepLayout(
        title = stringResource(R.string.onboarding_privacy_title),
        primaryLabel = stringResource(R.string.onboarding_privacy_agree),
        onPrimary = onAgree,
        modifier = modifier,
    ) {
        ValoCard {
            SectionHeading(stringResource(R.string.onboarding_privacy_does))
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                Bullet(stringResource(R.string.onboarding_privacy_does_read))
                Bullet(stringResource(R.string.onboarding_privacy_does_picture))
                Bullet(stringResource(R.string.onboarding_privacy_does_answer))
            }
        }
        ValoCard {
            SectionHeading(stringResource(R.string.onboarding_privacy_never))
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                Bullet(stringResource(R.string.onboarding_privacy_never_move))
                Bullet(stringResource(R.string.onboarding_privacy_never_passwords))
                Bullet(stringResource(R.string.onboarding_privacy_never_upload))
                Bullet(stringResource(R.string.onboarding_privacy_never_advice))
            }
        }
        Note(stringResource(R.string.onboarding_privacy_disclaimer))
        Note(stringResource(R.string.onboarding_privacy_consent))
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            TextButton(onClick = { open = R.string.onboarding_privacy_policy_body }) {
                Text(stringResource(R.string.onboarding_privacy_policy))
            }
            TextButton(onClick = { open = R.string.onboarding_privacy_terms_body }) {
                Text(stringResource(R.string.onboarding_privacy_terms))
            }
        }
        Banner(message = stringResource(R.string.onboarding_privacy_tip), tone = StatusTone.Info)
    }
    open?.let { body ->
        AlertDialog(
            onDismissRequest = { open = null },
            confirmButton = {
                TextButton(onClick = { open = null }) { Text(stringResource(R.string.onboarding_close)) }
            },
            title = {
                val title = if (body == R.string.onboarding_privacy_policy_body) {
                    R.string.onboarding_privacy_policy
                } else {
                    R.string.onboarding_privacy_terms
                }
                Text(stringResource(title))
            },
            text = { Text(stringResource(body)) },
        )
    }
}

/**
 * O-04 Protect Valo: the lock feature's own settings card ([setup]), so turning app lock on goes
 * through the same fingerprint, face or screen-lock prompt as Settings. Skipping is allowed, with
 * the one-line warning.
 */
@Composable
internal fun AppLockStep(setup: @Composable () -> Unit, onContinue: () -> Unit, modifier: Modifier = Modifier) {
    StepLayout(
        title = stringResource(R.string.onboarding_lock_title),
        body = stringResource(R.string.onboarding_lock_body),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = onContinue,
        modifier = modifier,
    ) {
        setup()
        Note(stringResource(R.string.onboarding_lock_skip_warning))
    }
}

/**
 * The moving-phones path's transfer: restoring a backup file (D-03) opens the restore screen, which
 * restarts the app when it is done (onboarding then resumes at permissions); cancelling or a failure
 * comes back here. Phone-to-phone transfer (D-01) is shown as coming soon. Or the user can set up
 * fresh. After a restore ([restored], seen again only by going back) the screen just moves on.
 */
@Composable
internal fun TransferStep(
    restored: Boolean,
    onRestoreBackup: () -> Unit,
    onContinue: () -> Unit,
    onSetUpFresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StepLayout(
        title = stringResource(R.string.onboarding_transfer_title),
        body = stringResource(R.string.onboarding_transfer_body),
        primaryLabel = stringResource(
            if (restored) R.string.onboarding_continue else R.string.onboarding_transfer_restore,
        ),
        onPrimary = if (restored) onContinue else onRestoreBackup,
        secondaryLabel = stringResource(R.string.onboarding_transfer_fresh).takeUnless { restored },
        onSecondary = onSetUpFresh.takeUnless { restored },
        modifier = modifier,
        hero = {
            ValoCharacter(mood = if (restored) ValoMood.Happy else ValoMood.Thinking, size = ValoCharacterSize.Hero)
        },
    ) {
        if (restored) {
            Banner(message = stringResource(R.string.onboarding_transfer_restored), tone = StatusTone.Positive)
        } else {
            ValoCard {
                SectionHeading(stringResource(R.string.onboarding_transfer_backup))
                Note(stringResource(R.string.onboarding_transfer_backup_line))
            }
            ValoCard {
                SectionHeading(stringResource(R.string.onboarding_transfer_direct))
                Note(stringResource(R.string.onboarding_transfer_direct_soon))
            }
        }
    }
}

@ValoPreviews
@Composable
private fun WelcomePreview() {
    ValoPreviewTheme { WelcomeContent(onStart = {}, onMoving = {}) }
}

@ValoPreviews
@Composable
private fun PrivacyPreview() {
    ValoPreviewTheme { PrivacyStep(onAgree = {}) }
}

@ValoPreviews
@Composable
private fun AppLockPreview() {
    // The lock feature's own settings card is drawn by `:app`; a stand-in here.
    ValoPreviewTheme {
        AppLockStep(setup = { ValoCard { Note("Use fingerprint or face to open Valo") } }, onContinue = {})
    }
}

@ValoPreviews
@Composable
private fun TransferPreview() {
    ValoPreviewTheme { TransferStep(restored = false, onRestoreBackup = {}, onContinue = {}, onSetUpFresh = {}) }
}

@ValoPreviews
@Composable
private fun TransferRestoredPreview() {
    ValoPreviewTheme { TransferStep(restored = true, onRestoreBackup = {}, onContinue = {}, onSetUpFresh = {}) }
}
