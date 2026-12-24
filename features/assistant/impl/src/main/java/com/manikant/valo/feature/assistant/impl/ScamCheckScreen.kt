package com.manikant.valo.feature.assistant.impl

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoButtonDefaults
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.delay

/**
 * K-03 Scam check (APP_SPEC §8.3): a field for the message, a Check button and the verdict. Every
 * verdict text is fixed and human-reviewed (`safety_strings.xml`); the model never sees the
 * message or words the result. The app shell supplies the title and the back arrow.
 */
@Composable
internal fun ScamCheckScreen(
    state: ScamCheckUiState,
    onTextChange: (String) -> Unit,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    // The padding goes inside the scroll, so the message scrolls under the glass top bar.
    Column(
        modifier
            .testTag(SCAM_CHECK_TEST_TAG)
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Text(
            stringResource(R.string.scam_check_intro),
            modifier = Modifier.riseIn(0),
            style = ValoTheme.typography.bodyLg,
            color = ValoTheme.colors.content.secondary,
        )
        OutlinedTextField(
            value = state.text,
            onValueChange = onTextChange,
            modifier = Modifier
                .riseIn(1)
                .fillMaxWidth()
                .testTag(SCAM_CHECK_FIELD_TEST_TAG),
            label = { Text(stringResource(R.string.scam_check_field)) },
            placeholder = { Text(stringResource(R.string.scam_check_hint)) },
            minLines = FIELD_MIN_LINES,
            maxLines = FIELD_MAX_LINES,
        )
        CheckButton(state, onCheck)
        // The verdict cross-fades in, and from one verdict to the next.
        Crossfade(
            targetState = state.verdict,
            animationSpec = tween(ValoTheme.motion.mediumMillis),
            label = "verdict",
        ) { verdict ->
            if (verdict != null) {
                Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) { Verdict(verdict) }
            }
        }
    }
}

/**
 * Check: a spinner while the rules run, then for a moment a tick on the positive fill once a
 * verdict arrives. The label stays (invisible) under them, so the button keeps its size and its
 * name for screen readers. The press itself plays ValoButton's confirm.
 */
@Composable
private fun CheckButton(state: ScamCheckUiState, onCheck: () -> Unit) {
    val done = rememberVerdictArrived(state.verdict)
    val colors = ValoTheme.colors
    ValoButton(
        onClick = onCheck,
        // Stays bronze while it spins, rather than turning grey.
        enabled = state.canCheck || state.checking || done,
        modifier = Modifier
            .riseIn(2)
            .fillMaxWidth(),
        colors = if (done) {
            ButtonDefaults.buttonColors(
                containerColor = colors.status.positive,
                contentColor = colors.status.onPositive,
            )
        } else {
            ValoButtonDefaults.primaryColors()
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.scam_check_button),
                modifier = Modifier.alpha(if (state.checking || done) 0f else 1f),
            )
            when {
                state.checking -> BusyRing(colors.accent.onFill, Modifier.size(SPINNER), stroke = SPINNER_STROKE)
                done -> TickPop(colors.status.onPositive, size = TICK)
            }
        }
    }
}

/** True for a moment after a verdict arrives for a check made here (not one shown on opening). */
@Composable
private fun rememberVerdictArrived(verdict: ScamVerdict?): Boolean {
    var seen by remember { mutableStateOf(verdict) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(verdict) {
        val arrived = verdict != null && seen == null
        seen = verdict
        if (!arrived) {
            done = false
            return@LaunchedEffect
        }
        done = true
        try {
            delay(DONE_MILLIS)
        } finally {
            done = false
        }
    }
    return done
}

@Composable
private fun Verdict(verdict: ScamVerdict) {
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (verdict) {
        // Brick only here, on a scam: calm but serious, its icon pulsing gently.
        is ScamVerdict.Scam -> Banner(
            title = stringResource(R.string.scam_check_scam_title),
            message = scamHelpText(verdict.help),
            tone = StatusTone.Critical,
            modifier = live,
            pulseIcon = true,
        )

        ScamVerdict.NoKnownPattern -> Banner(
            title = stringResource(R.string.scam_check_clear_title),
            message = stringResource(R.string.scam_check_clear),
            tone = StatusTone.Info,
            modifier = live,
        )
    }
    Text(
        stringResource(R.string.scam_check_how),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.secondary,
    )
}

/** Lets UI tests find the screen and its field. */
const val SCAM_CHECK_TEST_TAG = "scam_check"
internal const val SCAM_CHECK_FIELD_TEST_TAG = "scam_check_field"

private const val FIELD_MIN_LINES = 5
private const val FIELD_MAX_LINES = 12
private const val DONE_MILLIS = 1_100L
private val SPINNER = 18.dp
private val SPINNER_STROKE = 2.5.dp
private val TICK = 20.dp
