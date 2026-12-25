package com.manikant.valo.core.designsystem.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures

/**
 * One line of already formatted text that rolls when it changes, like a counter: the characters
 * it shares with the previous text from the start stay put, and the rest rolls up, the old
 * characters leaving upwards as the new ones arrive from below. It knows nothing about numbers,
 * so every locale's formatting works; at rest it shows exactly [text].
 *
 * Sized to [text]. The roll is drawn in the draw phase from two measured layouts, so a frame
 * redraws without recomposing or measuring again. Under reduced motion it jumps to the new text.
 * Screen readers read [text].
 *
 * With [rollIn], the first value rolls in too when the text enters the screen: its digits start
 * at zero and roll up to [text] (a counter arriving at its value), so a fresh amount reads as
 * counted rather than pasted.
 */
@Composable
fun RollingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = ValoTheme.typography.amountMd,
    color: Color = Color.Unspecified,
    rollIn: Boolean = false,
) {
    val motion = ValoTheme.motion
    val measurer = rememberTextMeasurer()
    val resolvedStyle = style.copy(
        color = color.takeOrElse {
            style.color.takeOrElse { ValoTheme.colors.content.primary }
        },
    )
    var previous by remember { mutableStateOf(if (rollIn && !motion.reduceMotion) zeroed(text) else text) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(text) {
        if (text == previous || motion.reduceMotion) {
            previous = text
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(1f, tween(ROLL_MILLIS, easing = motion.standardEasing))
        previous = text
    }
    Spacer(
        modifier = modifier
            .semantics { this.text = AnnotatedString(text) }
            .layout { measurable, constraints ->
                val size = measurer.measure(text, resolvedStyle, TextOverflow.Clip, softWrap = false, maxLines = 1).size
                val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
                layout(size.width, size.height) { placeable.place(0, 0) }
            }
            .drawWithCache {
                val next = measurer.measure(text, resolvedStyle, TextOverflow.Clip, softWrap = false, maxLines = 1)
                val old = measurer.measure(previous, resolvedStyle, TextOverflow.Clip, softWrap = false, maxLines = 1)
                val split = splitX(previous, text, old, next, layoutDirection)
                onDrawBehind {
                    val p = progress.value
                    if (p >= 1f || previous == text) {
                        drawText(next)
                        return@onDrawBehind
                    }
                    val h = size.height
                    clipRect(right = split) { drawText(next) }
                    clipRect(left = split) {
                        translate(top = -p * h) { drawText(old, alpha = 1f - p) }
                        translate(top = (1f - p) * h) { drawText(next, alpha = p) }
                    }
                }
            },
    )
}

/**
 * Where the rolling part starts: after the characters both texts share from the start, when the
 * two are the same length (a counter changing its last digits); otherwise the whole text rolls.
 */
private fun splitX(
    old: String,
    new: String,
    oldLayout: TextLayoutResult,
    newLayout: TextLayoutResult,
    direction: LayoutDirection,
): Float {
    val shared = old.commonPrefixWith(new).length
    val canSplit = old.length == new.length && direction == LayoutDirection.Ltr && shared in 1 until new.length
    if (!canSplit) return 0f
    val x = newLayout.getBoundingBox(shared).left
    // Tabular figures keep the shared prefix the same width in both layouts; if not, roll it all.
    return if (oldLayout.getBoundingBox(shared).left == x) x else 0f
}

/** [text] with every digit at zero, the same length: where a rolling-in counter starts. */
internal fun zeroed(text: String): String = text.map { if (it.isDigit()) '0' else it }.joinToString("")

/** A counter's roll: quick enough not to delay reading the new value. */
private const val ROLL_MILLIS = 650

@ValoPreviews
@Composable
private fun RollingTextPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            RollingText("₹1,21,840", style = ValoTheme.typography.displayAmount.withTabularFigures())
            RollingText("₹23,480", style = ValoTheme.typography.amountLg)
            RollingText("+₹2,000", color = ValoTheme.colors.money.credit)
        }
    }
}
