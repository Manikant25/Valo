package com.manikant.valo.core.designsystem.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.LocalValoMotion
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Shrinks the element to [pressedScale] (0.97) while [interactionSource] reports a press, and
 * springs back on release, with the snappy spring. Pass the same interaction source as the
 * clickable it decorates. The scale is read in the element's graphics layer: no recomposition per
 * frame. Under reduced motion the element stays still (the ripple still shows the press).
 */
fun Modifier.pressScale(interactionSource: InteractionSource, pressedScale: Float = PRESSED_SCALE): Modifier =
    this then PressScaleElement(interactionSource, pressedScale)

/** How far a pressed button or card shrinks. */
const val PRESSED_SCALE = 0.97f

private data class PressScaleElement(val interactionSource: InteractionSource, val pressedScale: Float) :
    ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(interactionSource, pressedScale)

    override fun update(node: PressScaleNode) {
        node.update(interactionSource, pressedScale)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["pressedScale"] = pressedScale
    }
}

private class PressScaleNode(private var interactionSource: InteractionSource, private var pressedScale: Float) :
    Modifier.Node(),
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode {

    private val scale = Animatable(1f)
    private var collecting: Job? = null

    override val shouldAutoInvalidate: Boolean = false

    override fun onAttach() {
        collect()
    }

    fun update(source: InteractionSource, scaleWhenPressed: Float) {
        pressedScale = scaleWhenPressed
        if (source != interactionSource) {
            interactionSource = source
            if (isAttached) collect()
        }
    }

    private fun collect() {
        collecting?.cancel()
        collecting = coroutineScope.launch {
            val presses = mutableListOf<PressInteraction.Press>()
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses += interaction
                    is PressInteraction.Release -> presses -= interaction.press
                    is PressInteraction.Cancel -> presses -= interaction.press
                }
                val motion = currentValueOf(LocalValoMotion)
                val target = if (presses.isNotEmpty() && !motion.reduceMotion) pressedScale else 1f
                launch { scale.animateTo(target, motion.snappySpring()) }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scale.value
                scaleX = s
                scaleY = s
            }
        }
    }
}

@ValoPreviews
@Composable
private fun PressScalePreview() {
    ValoPreviewTheme {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .padding(ValoTheme.spacing.lg)
                .pressScale(interactionSource)
                .clip(ValoTheme.shapes.card)
                .background(ValoTheme.colors.surface.card)
                .clickable(interactionSource = interactionSource, indication = ripple()) {}
                .padding(ValoTheme.spacing.lg),
        ) {
            Text("Press and hold: the card shrinks to 97%", style = ValoTheme.typography.bodyMd)
        }
    }
}
