package com.manikant.valo.feature.onboarding.impl.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.designsystem.component.GlassEdge
import com.manikant.valo.core.designsystem.component.GlassPanel
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.rememberGlassState
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingEvent
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingPath
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingUiState
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingViewModel
import org.koin.compose.viewmodel.koinViewModel
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * O-01 to O-14 Onboarding (APP_SPEC §4) as one screen: the saved step, a progress bar, Back, and
 * Skip where the rules allow it. Draws nothing until the saved progress is read.
 */
@Composable
internal fun OnboardingScreen(hooks: OnboardingHooks, modifier: Modifier = Modifier) {
    val viewModel: OnboardingViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event -> if (event == OnboardingEvent.Finished) hooks.onFinished() }
    }
    val current = state
    Box(
        modifier
            .fillMaxSize()
            .background(ValoTheme.colors.background.canvas)
            .testTag(ONBOARDING_TEST_TAG),
    ) {
        if (current == null) return@Box
        BackHandler(enabled = current.canGoBack) { viewModel.back() }
        OnboardingFrame(
            state = current,
            onBack = { viewModel.back() },
            onSkip = viewModel::skip,
            onSkipRest = viewModel::skipRest,
        ) {
            AnimatedContent(
                targetState = current.step,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "onboarding-step",
            ) { step ->
                StepContent(
                    step = step,
                    path = current.path,
                    restored = current.restoredFromBackup,
                    viewModel = viewModel,
                    hooks = hooks,
                )
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod") // One branch per screen.
@Composable
private fun StepContent(
    step: OnboardingStep,
    path: OnboardingPath,
    restored: Boolean,
    viewModel: OnboardingViewModel,
    hooks: OnboardingHooks,
) {
    val next = viewModel::next
    when (step) {
        OnboardingStep.Language -> RegionStep(onContinue = next)

        OnboardingStep.Welcome -> WelcomeStep(onStart = viewModel::startFresh, onMoving = viewModel::startMovingPhones)

        OnboardingStep.PrivacyPromise -> PrivacyStep(onAgree = viewModel::acceptTerms)

        OnboardingStep.AppLock -> AppLockStep(setup = hooks.appLockSetup, onContinue = next)

        OnboardingStep.Transfer -> TransferStep(
            restored = restored,
            onRestoreBackup = hooks.onRestoreBackup,
            onContinue = next,
            onSetUpFresh = viewModel::switchToFresh,
        )

        OnboardingStep.ModelSetup -> BrainStep(onDone = next)

        OnboardingStep.DataSources -> DataSourcesStep(onContinue = next)

        OnboardingStep.Permissions -> PermissionsStep(onContinue = next)

        OnboardingStep.Import -> ImportStep(onContinue = next)

        OnboardingStep.ConfirmAccounts -> ConfirmAccountsStep(onReview = hooks.onOpenAccounts, onContinue = next)

        OnboardingStep.ConfirmFacts -> NoticedStep(onContinue = next)

        OnboardingStep.AboutYou -> AboutYouStep(onDone = next)

        OnboardingStep.FirstGoal -> GoalStep(onDone = next)

        OnboardingStep.Notifications -> NotificationsStep(onContinue = next)

        OnboardingStep.Done -> DoneStep(
            movingPhones = path == OnboardingPath.MovingPhones,
            onFinish = viewModel::finish,
        )
    }
}

/**
 * The top bar every step shares: Back, the progress bar and Skip / Skip the rest, on glass that
 * the step's content scrolls under (#211). The progress springs to each new step; every tap here
 * ticks.
 */
@Composable
internal fun OnboardingFrame(
    state: OnboardingUiState,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onSkipRest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val glass = rememberGlassState()
    val haptics = LocalValoHaptics.current
    val tick: (() -> Unit) -> () -> Unit = { action ->
        {
            haptics.perform(ValoHapticEvent.Tick)
            action()
        }
    }
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalStepGlass provides glass,
            LocalBarsPadding provides PaddingValues(top = FRAME_BAR_HEIGHT),
        ) {
            Box(Modifier.fillMaxSize()) { content() }
        }
        GlassPanel(
            state = glass,
            edge = GlassEdge.Bottom,
            modifier = Modifier
                .fillMaxWidth()
                .height(FRAME_BAR_HEIGHT),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = ValoTheme.spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.canGoBack) {
                    IconButton(onClick = tick(onBack)) {
                        Icon(painterResource(DesignR.drawable.ic_valo_back), stringResource(R.string.onboarding_back))
                    }
                } else {
                    Spacer(Modifier.size(ValoTheme.spacing.minTouchTarget))
                }
                StepProgress(
                    position = state.position,
                    count = state.count,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = ValoTheme.spacing.sm),
                )
                when {
                    state.canSkipRest -> TextButton(onClick = tick(onSkipRest)) {
                        Text(stringResource(R.string.onboarding_skip_rest))
                    }

                    state.canSkip -> TextButton(onClick = tick(onSkip)) {
                        Text(stringResource(R.string.onboarding_skip))
                    }

                    else -> Spacer(Modifier.size(ValoTheme.spacing.minTouchTarget))
                }
            }
        }
    }
}

/** The bronze progress line, springing forward or back as the step changes (still under reduced motion). */
@Composable
private fun StepProgress(position: Int, count: Int, modifier: Modifier = Modifier) {
    val motion = ValoTheme.motion
    val target = position.toFloat() / count
    val fraction = remember { Animatable(target) }
    LaunchedEffect(target, motion.reduceMotion) {
        if (motion.reduceMotion) fraction.snapTo(target) else fraction.animateTo(target, motion.gentleSpring())
    }
    val description = stringResource(R.string.onboarding_progress, position, count)
    val colors = ValoTheme.colors
    LinearProgressIndicator(
        // A gentle spring overshoots a little; the bar itself stays within 0..1.
        progress = { fraction.value.coerceIn(0f, 1f) },
        modifier = modifier.semantics { contentDescription = description },
        color = colors.accent.fill,
        trackColor = colors.surface.quiet,
        strokeCap = StrokeCap.Round,
    )
}

/** The frame's top bar, which the steps' content starts below. */
private val FRAME_BAR_HEIGHT = 48.dp

/** Lets UI tests find the screen. */
const val ONBOARDING_TEST_TAG = "onboarding"

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun OnboardingFramePreview() {
    ValoPreviewTheme {
        OnboardingFrame(
            state = OnboardingUiState(
                step = OnboardingStep.AboutYou,
                path = OnboardingPath.Fresh,
                position = 11,
                count = 14,
                canGoBack = true,
                canSkip = true,
                canSkipRest = true,
            ),
            onBack = {},
            onSkip = {},
            onSkipRest = {},
        ) {
            WelcomeContent(onStart = {}, onMoving = {})
        }
    }
}
