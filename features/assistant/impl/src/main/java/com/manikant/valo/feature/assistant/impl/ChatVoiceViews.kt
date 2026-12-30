package com.manikant.valo.feature.assistant.impl

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.motion.pressScale
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.R as DesignR

/** The mic in the question field: a quiet icon when off, a bronze disc while listening. */
@Composable
internal fun ChatMicButton(listening: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val icon = painterResource(DesignR.drawable.ic_valo_mic)
    val colors = ValoTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val modifier = Modifier
        .pressScale(interactionSource)
        .testTag(CHAT_MIC_TEST_TAG)
    if (listening) {
        FilledIconButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.accent.fill,
                contentColor = colors.accent.onFill,
            ),
            interactionSource = interactionSource,
        ) {
            Icon(icon, stringResource(R.string.chat_voice_stop))
        }
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(contentColor = colors.content.secondary),
            interactionSource = interactionSource,
        ) {
            Icon(icon, stringResource(R.string.chat_voice_speak))
        }
    }
}

/** Under the field while listening: how to finish, and that the audio stays on the phone. */
@Composable
internal fun ChatVoiceHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.chat_voice_hint),
        modifier = modifier
            .fillMaxWidth()
            .testTag(CHAT_VOICE_HINT_TEST_TAG)
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.secondary,
    )
}

/** Over the question field: why Valo wants the microphone, or why voice didn't work. */
@Composable
internal fun ChatVoicePanel(voice: ChatVoiceUiState, actions: ChatVoiceActions) {
    val modifier = Modifier
        .padding(horizontal = ValoTheme.spacing.gutter)
        .padding(bottom = ValoTheme.spacing.sm)
    when {
        voice.askForMic -> ChatMicRationale(actions, modifier)
        voice.problem != null -> ChatVoiceProblemBanner(voice.problem, actions, modifier)
    }
}

/** Why Valo wants the microphone, before the system asks: Continue opens the system prompt. */
@Composable
private fun ChatMicRationale(actions: ChatVoiceActions, modifier: Modifier = Modifier) {
    ValoCard(modifier.testTag(CHAT_MIC_RATIONALE_TEST_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            Text(stringResource(R.string.chat_voice_mic_title), style = ValoTheme.typography.titleSm)
            Text(
                stringResource(R.string.chat_voice_mic_body),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                ValoButton(onClick = actions.onMicContinue, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.chat_voice_mic_continue))
                }
                ValoOutlinedButton(onClick = actions.onMicNotNow, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.chat_voice_mic_not_now))
                }
            }
        }
    }
}

@Composable
private fun ChatVoiceProblemBanner(problem: VoiceFailure, actions: ChatVoiceActions, modifier: Modifier = Modifier) {
    val tryAgain = stringResource(R.string.chat_voice_try_again)
    val tagged = modifier.testTag(CHAT_VOICE_PROBLEM_TEST_TAG)
    val dismiss = actions.onDismissProblem
    when (problem) {
        VoiceFailure.NO_RECOGNIZER -> Banner(
            title = stringResource(R.string.chat_voice_no_recognizer_title),
            message = stringResource(R.string.chat_voice_no_recognizer),
            tone = StatusTone.Info,
            modifier = tagged,
            onDismiss = dismiss,
        )

        VoiceFailure.PERMISSION_DENIED -> Banner(
            message = stringResource(R.string.chat_voice_mic_denied),
            tone = StatusTone.Caution,
            modifier = tagged,
            actionLabel = stringResource(R.string.chat_voice_open_settings),
            onAction = actions.onOpenSettings,
            onDismiss = dismiss,
        )

        VoiceFailure.LANGUAGE_UNAVAILABLE -> Banner(
            message = stringResource(R.string.chat_voice_language_unavailable),
            tone = StatusTone.Info,
            modifier = tagged,
            onDismiss = dismiss,
        )

        VoiceFailure.NO_MATCH -> Banner(
            message = stringResource(R.string.chat_voice_not_heard),
            tone = StatusTone.Info,
            modifier = tagged,
            actionLabel = tryAgain,
            onAction = actions.onMicTap,
            onDismiss = dismiss,
        )

        VoiceFailure.BUSY -> Banner(
            message = stringResource(R.string.chat_voice_busy),
            tone = StatusTone.Caution,
            modifier = tagged,
            actionLabel = tryAgain,
            onAction = actions.onMicTap,
            onDismiss = dismiss,
        )

        VoiceFailure.OTHER -> Banner(
            message = stringResource(R.string.chat_voice_failed),
            tone = StatusTone.Caution,
            modifier = tagged,
            actionLabel = tryAgain,
            onAction = actions.onMicTap,
            onDismiss = dismiss,
        )
    }
}

internal fun micAllowed(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

internal fun appSettings(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

/** The chat's mic button, its hint, rationale and problem banner, for UI tests. */
const val CHAT_MIC_TEST_TAG = "chat_mic"
const val CHAT_VOICE_HINT_TEST_TAG = "chat_voice_hint"
const val CHAT_MIC_RATIONALE_TEST_TAG = "chat_mic_rationale"
const val CHAT_VOICE_PROBLEM_TEST_TAG = "chat_voice_problem"
