package com.manikant.valo.core.designsystem.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.LocalValoMotion
import com.manikant.valo.core.designsystem.theme.LocalValoVisualTier
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.ValoVisualTier
import kotlinx.coroutines.launch

/**
 * A slow, quiet pulse for a warning icon on a scam surface (#211): the icon swells to 112% and
 * dims a little, then settles, every 2.4 s, [PULSES] times, then rests (#243 QA-17: a screen
 * with nothing changing draws nothing). Calm rather than alarming, so it draws the eye without
 * shouting. Read in the graphics layer: a frame redraws the layer only. Under reduced motion, and
 * on the Basic visual tier, the icon stays still.
 */
fun Modifier.gentlePulse(): Modifier = this then GentlePulseElement

private data object GentlePulseElement : ModifierNodeElement<GentlePulseNode>() {
    override fun create() = GentlePulseNode()

    override fun update(node: GentlePulseNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "gentlePulse"
    }
}

private class GentlePulseNode :
    Modifier.Node(),
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode {

    /** 0 = at rest, 1 = fully swollen. Null keeps the icon still. */
    private var progress: Animatable<Float, AnimationVector1D>? = null
    private var started = false

    override val shouldAutoInvalidate: Boolean = false

    override fun onReset() {
        started = false
        progress = null
    }

    /** Decides once, at the first measure, whether to pulse at all. */
    private fun startOnce() {
        if (started) return
        started = true
        val still = currentValueOf(LocalValoMotion).reduceMotion ||
            currentValueOf(LocalValoVisualTier) == ValoVisualTier.Basic
        if (still) return
        val animatable = Animatable(0f)
        progress = animatable
        coroutineScope.launch {
            animatable.animateTo(
                1f,
                // Out and back for each pulse: an even count ends at rest.
                repeatable(PULSES * 2, tween(PULSE_HALF_MILLIS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            )
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        startOnce()
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val p = progress?.value ?: 0f
                val scale = 1f + (PULSE_SCALE - 1f) * p
                scaleX = scale
                scaleY = scale
                alpha = 1f - (1f - PULSE_ALPHA) * p
            }
        }
    }
}

/** Pulses before the icon rests. */
private const val PULSES = 3

/** Half a pulse: out in 1.2 s, back in 1.2 s. */
private const val PULSE_HALF_MILLIS = 1_200
private const val PULSE_SCALE = 1.12f
private const val PULSE_ALPHA = 0.8f

@ValoPreviews
@Composable
private fun GentlePulsePreview() {
    ValoPreviewTheme {
        Icon(
            painterResource(R.drawable.ic_valo_status_critical),
            contentDescription = null,
            tint = ValoTheme.colors.status.critical,
            modifier = Modifier
                .padding(ValoTheme.spacing.lg)
                .gentlePulse()
                .size(24.dp),
        )
    }
}
