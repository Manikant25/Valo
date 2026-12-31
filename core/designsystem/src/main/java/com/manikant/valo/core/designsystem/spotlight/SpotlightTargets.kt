package com.manikant.valo.core.designsystem.spotlight

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.toSize
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import kotlinx.coroutines.launch

/**
 * What a guided tour can point at. Screens mark their elements with [spotlightTarget] under a key
 * the tour knows; the tour reads [boundsOf] that key and cuts its [ValoSpotlight] hole there. The
 * latest element marked with a key wins, and an element that leaves the screen (or scrolls fully
 * out of view) clears its mark. [reveal] asks the marked element to scroll itself into view.
 *
 * Bounds are in window pixels, as seen on screen: an element half scrolled away reports its
 * visible half.
 */
@Stable
class SpotlightTargets {
    private val bounds = mutableStateMapOf<Any, Rect>()

    /** Observable, so a tour waiting for an element sees it arrive or leave. */
    private val owners = mutableStateMapOf<Any, Any>()
    private val revealers = mutableMapOf<Any, () -> Unit>()

    /** Where [key]'s element is in the window, or `null` when nothing on screen is marked with it. */
    fun boundsOf(key: Any): Rect? = bounds[key]

    /**
     * Whether an element on screen is marked with [key], even one scrolled out of view (then
     * [boundsOf] is `null` but [reveal] can bring it back). False when no such element exists,
     * such as Home's cards while Home is empty.
     */
    fun isMarked(key: Any): Boolean = key in owners

    /** Scrolls [key]'s element into view, when one is marked and sits in something that scrolls. */
    fun reveal(key: Any) {
        revealers[key]?.invoke()
    }

    internal fun mark(key: Any, by: Any, rect: Rect, reveal: () -> Unit) {
        owners[key] = by
        revealers[key] = reveal
        if (rect.isEmpty) {
            bounds.remove(key)
        } else if (bounds[key] != rect) {
            bounds[key] = rect
        }
    }

    internal fun clear(key: Any, by: Any) {
        if (owners[key] === by) {
            owners.remove(key)
            revealers.remove(key)
            bounds.remove(key)
        }
    }
}

/**
 * The key for what a tour's hints must never cover: the shell marks its bottom bar with it, and a
 * hint stays above it (#243 QA-49).
 */
object SpotlightKeepClear

/** The targets the app provides for its tour; `null` where no tour listens (previews, tests). */
val LocalSpotlightTargets = staticCompositionLocalOf<SpotlightTargets?> { null }

/**
 * Marks this element as the tour's target [key] in `LocalSpotlightTargets`. Does nothing where no
 * targets are provided. Reads its position after layout only, so it never recomposes anything.
 */
fun Modifier.spotlightTarget(key: Any): Modifier = this then SpotlightTargetElement(key)

private data class SpotlightTargetElement(val key: Any) : ModifierNodeElement<SpotlightTargetNode>() {
    override fun create() = SpotlightTargetNode(key)

    override fun update(node: SpotlightTargetNode) {
        if (node.key != key) {
            node.clearMark()
            node.key = key
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "spotlightTarget"
        properties["key"] = key
    }
}

private class SpotlightTargetNode(var key: Any) :
    Modifier.Node(),
    GlobalPositionAwareModifierNode,
    CompositionLocalConsumerModifierNode {

    private var targets: SpotlightTargets? = null
    private var size = Size.Zero

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val current = currentValueOf(LocalSpotlightTargets) ?: return
        targets = current
        size = coordinates.size.toSize()
        current.mark(key, this, coordinates.boundsInWindow(), ::reveal)
    }

    /**
     * Scrolls the element into view clear of the shell's glass bars (#211): the scroll reaches
     * under them, so the element asks for room the size of the bars above and below it.
     */
    private fun reveal() {
        if (!isAttached) return
        val bars = currentValueOf(LocalBarsPadding)
        val above = with(requireDensity()) { bars.calculateTopPadding().toPx() }
        val below = with(requireDensity()) { bars.calculateBottomPadding().toPx() }
        coroutineScope.launch {
            bringIntoView { Rect(0f, -above, size.width, size.height + below) }
        }
    }

    fun clearMark() {
        targets?.clear(key, this)
    }

    override fun onDetach() {
        clearMark()
        targets = null
    }
}
