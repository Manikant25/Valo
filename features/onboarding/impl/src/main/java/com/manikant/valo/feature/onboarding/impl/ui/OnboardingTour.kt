package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.spotlight.LocalSpotlightTargets
import com.manikant.valo.core.designsystem.spotlight.SpotlightKeepClear
import com.manikant.valo.core.designsystem.spotlight.ValoSpotlight
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.flow.TourStep
import com.manikant.valo.feature.onboarding.impl.flow.TourViewModel
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

/**
 * The 3-step tour after O-14 (Safe-to-spend → Owed → Ask Valo), pinned to the real elements:
 * each hint finds its target through `LocalSpotlightTargets` (Home's Really yours and Owed cards,
 * the Valo button), scrolls it into view, dims everything else with a spotlight on it and sits
 * just below it (or above, where there is no room below). A step whose target isn't on screen
 * (Home's cards while Home is empty) is skipped after a short wait, so the tour never points at
 * nothing (#243 QA-49). The hint never covers the shell's bottom bar ([SpotlightKeepClear]).
 * `:app` places this over the whole shell; it draws nothing once the tour is done or closed.
 */
@Composable
fun OnboardingTour(modifier: Modifier = Modifier) {
    val viewModel: TourViewModel = koinViewModel()
    val step by viewModel.step.collectAsStateWithLifecycle()
    val current = step ?: return
    TourHost(step = current, onNext = viewModel::next, onClose = viewModel::close, modifier = modifier)
}

/**
 * [step]'s hint over whatever `LocalSpotlightTargets` holds. Until its target is marked on screen
 * the hint waits hidden; if it still isn't there after [TARGET_WAIT_MILLIS] (Home is empty), the
 * step moves on by itself. The last step (the Valo button) always shows.
 */
@Composable
internal fun TourHost(step: TourStep, onNext: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val targets = LocalSpotlightTargets.current
    val last = step.ordinal == TourStep.entries.lastIndex
    val present = targets == null || last || targets.isMarked(step.target)
    LaunchedEffect(step, present) {
        if (!present) {
            delay(TARGET_WAIT_MILLIS)
            onNext()
        }
    }
    if (!present) return
    LaunchedEffect(step, targets) { targets?.reveal(step.target) }
    TourOverlay(
        step = step,
        target = targets?.boundsOf(step.target),
        keepClear = targets?.boundsOf(SpotlightKeepClear),
        onNext = onNext,
        onClose = onClose,
        modifier = modifier,
    )
}

/** How long a step waits for its target to appear (Home's first frames) before it is skipped. */
internal const val TARGET_WAIT_MILLIS = 1_500L

/**
 * The spotlight on [target] (window pixels; `null` when it isn't on screen) and the hint card,
 * which stays above [keepClear] (the bottom bar, window pixels) when there is one.
 */
@Composable
internal fun TourOverlay(
    step: TourStep,
    target: Rect?,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    keepClear: Rect? = null,
) {
    var overlayOrigin by remember { mutableStateOf<Offset?>(null) }
    var cardAreaOrigin by remember { mutableStateOf<Offset?>(null) }
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayOrigin = it.positionInWindow() },
    ) {
        val hole = target.relativeTo(overlayOrigin)
        if (hole != null) {
            // Touches on the dimmed part go nowhere: the hint's buttons move the tour on.
            ValoSpotlight(hole = hole, modifier = Modifier.consumeTouches().testTag(TOUR_SPOTLIGHT_TAG))
        }
        val holeInCardArea = target.relativeTo(cardAreaOrigin)
        val keepClearTop = keepClear.relativeTo(cardAreaOrigin)?.top?.toInt()
        Layout(
            content = {
                key(step) {
                    TourCard(step = step, onNext = onNext, onClose = onClose, modifier = Modifier.riseIn())
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .onGloballyPositioned { cardAreaOrigin = it.positionInWindow() },
        ) { measurables, constraints ->
            val card = measurables.first().measure(Constraints(maxWidth = constraints.maxWidth))
            layout(constraints.maxWidth, constraints.maxHeight) {
                card.place(0, tourCardTop(holeInCardArea, card.height, constraints.maxHeight, keepClearTop))
            }
        }
    }
}

private fun Rect?.relativeTo(origin: Offset?): Rect? =
    if (this == null || origin == null) null else translate(-origin.x, -origin.y)

/**
 * Where the hint card's top goes in an area [areaHeight] tall: right under [hole] when it fits,
 * else right above it, else on whichever side has more room (kept inside the area). With no hole,
 * at the bottom. Everything below [keepClearTop] (the bottom bar's top edge) is off limits: the
 * card ends above it (#243 QA-49). The card carries its own outer padding, the gap to the hole.
 */
internal fun tourCardTop(hole: Rect?, cardHeight: Int, areaHeight: Int, keepClearTop: Int? = null): Int {
    val limit = keepClearTop?.coerceIn(0, areaHeight) ?: areaHeight
    val bottom = (limit - cardHeight).coerceAtLeast(0)
    if (hole == null) return bottom
    val below = hole.bottom.toInt()
    val above = hole.top.toInt() - cardHeight
    return when {
        below + cardHeight <= limit -> below
        above >= 0 -> above.coerceAtMost(bottom)
        limit - hole.bottom >= hole.top -> below.coerceIn(0, bottom)
        else -> above.coerceIn(0, bottom)
    }
}

private fun Modifier.consumeTouches(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        do {
            val event = awaitPointerEvent()
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
internal fun TourCard(step: TourStep, onNext: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val last = step.ordinal == TourStep.entries.lastIndex
    Box(
        modifier
            .fillMaxWidth()
            .padding(ValoTheme.spacing.gutter),
    ) {
        // Spotlit (#211): a thin bronze rim sets the hint apart from the dimmed screen around it.
        ValoCard(
            Modifier
                .fillMaxWidth()
                .border(
                    ValoTheme.spacing.hairline,
                    ValoTheme.colors.accent.fill.copy(alpha = RIM_ALPHA),
                    ValoTheme.shapes.card,
                )
                .testTag(TOUR_CARD_TAG)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Valo seated on a flat disc, as in the mockups.
                SeatedValo(
                    mood = ValoMood.Speaking,
                    size = ValoCharacterSize.Avatar,
                    disc = { discModifier ->
                        Box(discModifier.background(ValoTheme.colors.surface.quiet, CircleShape))
                    },
                )
                SectionHeading(stringResource(step.title))
            }
            Spacer(Modifier.height(ValoTheme.spacing.xs))
            Text(stringResource(step.body), style = ValoTheme.typography.bodyLg)
            Spacer(Modifier.height(ValoTheme.spacing.xs))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Note(stringResource(R.string.onboarding_tour_position, step.ordinal + 1, TourStep.entries.size))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!last) {
                        TickTextButton(onClick = onClose) { Text(stringResource(R.string.onboarding_skip)) }
                    }
                    // Next only steps on (a tick); Got it finishes the tour (confirm). A compact
                    // pill: the card's own action, not a screen's.
                    ValoButton(
                        onClick = onNext,
                        modifier = Modifier.height(TOUR_BUTTON_HEIGHT),
                        haptic = if (last) ValoHapticEvent.Confirm else ValoHapticEvent.Tick,
                    ) {
                        Text(
                            stringResource(if (last) R.string.onboarding_tour_done else R.string.onboarding_tour_next),
                            style = ValoTheme.typography.labelLg,
                        )
                    }
                }
            }
        }
    }
}

/** The rim's strength: bronze at half, as in the mockup. */
private const val RIM_ALPHA = 0.5f
private val TOUR_BUTTON_HEIGHT = 44.dp

private val TourStep.title: Int
    get() = when (this) {
        TourStep.SafeToSpend -> R.string.onboarding_tour_safe_title
        TourStep.Owed -> R.string.onboarding_tour_owed_title
        TourStep.AskValo -> R.string.onboarding_tour_ask_title
    }

private val TourStep.body: Int
    get() = when (this) {
        TourStep.SafeToSpend -> R.string.onboarding_tour_safe_body
        TourStep.Owed -> R.string.onboarding_tour_owed_body
        TourStep.AskValo -> R.string.onboarding_tour_ask_body
    }

/** Lets UI tests find the hint card and the spotlight. */
internal const val TOUR_CARD_TAG = "onboarding_tour_card"
internal const val TOUR_SPOTLIGHT_TAG = "onboarding_tour_spotlight"

@ValoPreviews
@Composable
private fun TourCardPreview() {
    ValoPreviewTheme { TourCard(step = TourStep.SafeToSpend, onNext = {}, onClose = {}) }
}

/** Home-like cards under the tour, the second one spotlit, as on a phone. */
@ValoPreviews
@Composable
private fun TourOverHomePreview() {
    ValoPreviewTheme {
        var target by remember { mutableStateOf<Rect?>(null) }
        Box(Modifier.height(PREVIEW_HEIGHT)) {
            Column(
                modifier = Modifier.padding(ValoTheme.spacing.gutter),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
            ) {
                PreviewCard("Really yours", Modifier.onGloballyPositioned { target = it.boundsInWindow() })
                PreviewCard("Spent this month")
                PreviewCard("Owed on cards and pay later")
            }
            TourOverlay(step = TourStep.SafeToSpend, target = target, onNext = {}, onClose = {})
        }
    }
}

@Composable
private fun PreviewCard(title: String, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth()) {
        Text(title, style = ValoTheme.typography.titleMd)
        Spacer(Modifier.height(ValoTheme.spacing.huge))
    }
}

private val PREVIEW_HEIGHT = 640.dp
