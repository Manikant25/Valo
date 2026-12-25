package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CornerRounding
import androidx.compose.foundation.shape.MorphPolygonShape
import androidx.compose.foundation.shape.PolygonShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFound
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundUiState
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/** O-14 You're set: the summary, then Home and the tour. */
@Composable
internal fun DoneStep(movingPhones: Boolean, onFinish: () -> Unit) {
    val viewModel: MoneyFoundViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    DoneContent(state = state, showBrain = !movingPhones, onFinish = onFinish)
}

@Composable
internal fun DoneContent(
    state: MoneyFoundUiState,
    showBrain: Boolean,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StepLayout(
        title = stringResource(R.string.onboarding_done_title),
        primaryLabel = stringResource(R.string.onboarding_done_go),
        onPrimary = onFinish,
        modifier = modifier,
        hero = { StarredValo() },
    ) {
        ValoCard {
            CounterRow(R.string.onboarding_import_accounts, state.found.accounts)
            CounterRow(R.string.onboarding_import_cards, state.found.cards)
            CounterRow(R.string.onboarding_done_transactions, state.found.transactions)
            if (showBrain) {
                // A gap between label and status, which takes the rest of the row and wraps there.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
                    Text(stringResource(R.string.onboarding_done_brain), style = ValoTheme.typography.bodyLg)
                    Text(
                        stringResource(brainStatus(state.brain)),
                        modifier = Modifier.weight(1f),
                        style = ValoTheme.typography.bodyMd,
                        color = ValoTheme.colors.content.secondary,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

/**
 * Valo on its disc, which morphs into a star (sparkles round it) and plays the success haptic: the
 * end of setup. Under reduced motion the star is simply there, and the haptic still plays.
 */
@Composable
private fun StarredValo() {
    val motion = ValoTheme.motion
    val haptics = LocalValoHaptics.current
    val star = remember { Animatable(if (motion.reduceMotion) 1f else 0f) }
    val sparkle = remember { Animatable(if (motion.reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!motion.reduceMotion) {
            delay(STAR_DELAY_MILLIS)
            launch { sparkle.animateTo(1f, tween(SPARKLE_MILLIS, easing = motion.emphasizedDecelerateEasing)) }
            star.animateTo(1f, motion.bouncySpring())
        }
        haptics.perform(ValoHapticEvent.Success)
    }
    val shape = remember {
        MorphPolygonShape(
            // Both turned a quarter, so the star stands on two points with one at the top.
            start = PolygonShape.circle(numVertices = STAR_POINTS * 2).apply { transform { rotate(-90f) } },
            end = PolygonShape.star(
                numPoints = STAR_POINTS,
                innerRadiusRatio = STAR_INNER_RATIO,
                outerRounding = CornerRounding.fraction(STAR_ROUNDING),
                innerRounding = CornerRounding.fraction(STAR_ROUNDING),
            ).apply { transform { rotate(-90f) } },
            progress = { star.value.coerceIn(0f, 1f) },
        )
    }
    val card = ValoTheme.colors.surface.card
    val quiet = ValoTheme.colors.surface.quiet
    val sparkleColor = ValoTheme.colors.accent.fill
    SeatedValo(
        mood = ValoMood.Happy,
        disc = { discModifier ->
            Box(
                discModifier
                    .graphicsLayer {
                        val s = 1f + (STAR_SCALE - 1f) * star.value
                        scaleX = s
                        scaleY = s
                    }
                    .drawBehind {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline, lerp(card, quiet, star.value.coerceIn(0f, 1f)))
                    },
            )
        },
        overlay = {
            Canvas(Modifier.matchParentSize()) {
                val p = sparkle.value
                if (p <= 0f) return@Canvas
                SPARKS.forEachIndexed { index, (x, y) ->
                    val local = ((p - index * SPARK_STAGGER) / (1f - SPARK_STAGGER * SPARKS.lastIndex)).coerceIn(0f, 1f)
                    val radius = SPARK_RADIUS.toPx() * local
                    if (radius > 0f) drawSpark(Offset(x * size.width, y * size.height), radius, sparkleColor)
                }
            }
        },
    )
}

/** A four-point sparkle centred on [at]. */
private fun DrawScope.drawSpark(at: Offset, radius: Float, color: Color) {
    val waist = radius * SPARK_WAIST
    val path = Path().apply {
        moveTo(at.x, at.y - radius)
        lineTo(at.x + waist, at.y - waist)
        lineTo(at.x + radius, at.y)
        lineTo(at.x + waist, at.y + waist)
        lineTo(at.x, at.y + radius)
        lineTo(at.x - waist, at.y + waist)
        lineTo(at.x - radius, at.y)
        lineTo(at.x - waist, at.y - waist)
        close()
    }
    drawPath(path, color)
}

private const val STAR_POINTS = 5
private const val STAR_INNER_RATIO = 0.5f
private const val STAR_ROUNDING = 0.06f
private const val STAR_SCALE = 1.22f
private const val STAR_DELAY_MILLIS = 300L
private const val SPARKLE_MILLIS = 900
private const val SPARK_STAGGER = 0.08f
private const val SPARK_WAIST = 0.24f
private val SPARK_RADIUS = 6.dp

/** Where the sparkles sit, as fractions of the drawing (from the mockup). */
private val SPARKS = listOf(0.1f to 0.14f, 0.88f to 0.1f, 0.96f to 0.66f, 0.06f to 0.7f, 0.52f to 0f)

/** One line on where Valo's brain is. */
private fun brainStatus(model: ModelState?): Int = when (model) {
    is ModelState.Waiting, is ModelState.Downloading, ModelState.Verifying -> R.string.onboarding_done_brain_downloading
    ModelState.Ready -> R.string.onboarding_done_brain_ready
    is ModelState.Lite -> R.string.onboarding_done_brain_lite
    is ModelState.NotDownloaded, is ModelState.Failed, null -> R.string.onboarding_done_brain_later
}

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun DonePreview() {
    ValoPreviewTheme {
        DoneContent(
            state = MoneyFoundUiState(found = MoneyFound(transactions = 48, accounts = 2, cards = 1)),
            showBrain = true,
            onFinish = {},
        )
    }
}
