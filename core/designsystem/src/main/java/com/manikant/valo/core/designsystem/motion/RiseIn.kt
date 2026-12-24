package com.manikant.valo.core.designsystem.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.Constraints
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.LocalValoMotion
import com.manikant.valo.core.designsystem.theme.ValoMotion
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Content rising into place when it first appears: it fades in while moving up
 * `motion.riseInDistance` (16 dp), [index] × `motion.staggerMillis` (60 ms) after its first
 * neighbour. Give each card or row of a column its position so they arrive one after another.
 *
 * Plays once, when the element enters the composition. The animated values are read in the
 * element's graphics layer, so a frame of the animation redraws the layer only: no recomposition
 * and no new layout. Under reduced motion the content is simply there.
 */
fun Modifier.riseIn(index: Int = 0): Modifier = this then RiseInElement(index)

private data class RiseInElement(val index: Int) : ModifierNodeElement<RiseInNode>() {
    override fun create() = RiseInNode(index)

    override fun update(node: RiseInNode) {
        node.index = index
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "riseIn"
        properties["index"] = index
    }
}

private class RiseInNode(var index: Int) :
    Modifier.Node(),
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode {

    /** 0 = not yet risen, 1 = in place. Null draws the content in place. */
    private var progress: Animatable<Float, AnimationVector1D>? = null
    private var started = false

    override val shouldAutoInvalidate: Boolean = false

    override fun onReset() {
        started = false
        progress = null
    }

    /** Decides once, at the first measure (before the first frame is drawn), whether to rise. */
    private fun startOnce(motion: ValoMotion) {
        if (started) return
        started = true
        if (motion.reduceMotion) return
        val animatable = Animatable(0f)
        progress = animatable
        coroutineScope.launch {
            delay(index.coerceAtLeast(0).toLong() * motion.staggerMillis)
            animatable.animateTo(1f, tween(RISE_MILLIS, easing = motion.emphasizedDecelerateEasing))
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val motion = currentValueOf(LocalValoMotion)
        startOnce(motion)
        val placeable = measurable.measure(constraints)
        val distance = motion.riseInDistance.toPx()
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val p = progress?.value ?: 1f
                alpha = p
                translationY = (1f - p) * distance
            }
        }
    }
}

/** Long enough to read as a rise, short enough not to hold up the screen. */
private const val RISE_MILLIS = 420

@ValoPreviews
@Composable
private fun RiseInPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            listOf("Really yours", "Safe to spend today", "Spent this month").forEachIndexed { index, title ->
                ValoCard(Modifier.fillMaxWidth().riseIn(index)) {
                    Text(title, style = ValoTheme.typography.titleMd)
                }
            }
        }
    }
}
