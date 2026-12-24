package com.manikant.valo.feature.assistant.impl

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.motion.pressScale
import com.manikant.valo.core.designsystem.theme.ValoColors
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.R as DesignR

// The chat's small motions (#211): the send button's states, the busy ring, the tick that pops
// when something finishes, and the shimmering bubble while Valo checks.

/** What the send button shows. */
private enum class SendMode {
    /** Nothing to send yet: a quiet arrow. */
    Off,

    /** A question is typed: the bronze arrow. */
    Ready,

    /** An answer is running: a stop square with a spinning ring round it. */
    Busy,

    /** An answer just finished: a tick on the positive fill, for a moment. */
    Done,
}

/**
 * The composer's round button: send when [canSend], stop while [busy], a tick for a moment when
 * an answer is [done]. Its fill eases between the states; the stop and send buttons keep their
 * tags and labels for UI tests and the first-token Macrobenchmark.
 */
@Composable
internal fun SendButton(
    busy: Boolean,
    done: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mode = sendMode(busy, done, canSend)
    val colors = ValoTheme.colors
    val fill by animateColorAsState(mode.fill(colors), tween(ValoTheme.motion.mediumMillis), label = "send-fill")
    val label = stringResource(if (busy) R.string.assistant_stop else R.string.assistant_send)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(TOUCH)
            .testTag(if (busy) CHAT_STOP_TEST_TAG else CHAT_SEND_TEST_TAG),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) BusyRing(colors.accent.fill, Modifier.size(RING))
        Box(
            Modifier
                .pressScale(interaction)
                .size(BUTTON)
                .clip(CircleShape)
                .drawBehind { drawRect(fill) }
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    enabled = busy || mode == SendMode.Ready,
                    role = Role.Button,
                    onClick = if (busy) onStop else onSend,
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { SendIcon(mode) }
    }
}

private fun sendMode(busy: Boolean, done: Boolean, canSend: Boolean): SendMode = when {
    busy -> SendMode.Busy
    done -> SendMode.Done
    canSend -> SendMode.Ready
    else -> SendMode.Off
}

private fun SendMode.fill(colors: ValoColors): Color = when (this) {
    SendMode.Off -> colors.surface.quiet
    SendMode.Ready, SendMode.Busy -> colors.accent.fill
    SendMode.Done -> colors.status.positive
}

@Composable
private fun SendIcon(mode: SendMode) {
    val colors = ValoTheme.colors
    when (mode) {
        SendMode.Busy -> Icon(
            painterResource(R.drawable.ic_valo_stop),
            contentDescription = null,
            tint = colors.accent.onFill,
            modifier = Modifier.size(STOP_ICON),
        )

        SendMode.Done -> TickPop(colors.status.onPositive)

        SendMode.Off, SendMode.Ready -> Icon(
            painterResource(R.drawable.ic_valo_send),
            contentDescription = null,
            tint = if (mode == SendMode.Ready) colors.accent.onFill else colors.content.disabled,
            modifier = Modifier.size(ICON),
        )
    }
}

/**
 * A tick that pops in (from 40%, with a little overshoot) the moment it appears: something just
 * finished. Under reduced motion it is simply there.
 */
@Composable
internal fun TickPop(tint: Color, modifier: Modifier = Modifier, size: Dp = ICON) {
    val motion = ValoTheme.motion
    val scale = remember { Animatable(if (motion.reduceMotion) 1f else POP_FROM) }
    LaunchedEffect(scale) { scale.animateTo(1f, motion.bouncySpring()) }
    Icon(
        painterResource(DesignR.drawable.ic_valo_tick),
        contentDescription = null,
        tint = tint,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
    )
}

/**
 * A thin ring with a quarter arc running round it: something is being worked out. Drawn in the
 * draw phase. Under reduced motion the arc holds still.
 */
@Composable
internal fun BusyRing(color: Color, modifier: Modifier = Modifier, stroke: Dp = RING_STROKE) {
    val spin = if (ValoTheme.motion.reduceMotion) {
        null
    } else {
        rememberInfiniteTransition(label = "busy").animateFloat(
            initialValue = 0f,
            targetValue = FULL_TURN,
            animationSpec = infiniteRepeatable(tween(SPIN_MILLIS, easing = LinearEasing)),
            label = "busy-spin",
        )
    }
    Canvas(modifier) {
        val width = stroke.toPx()
        val inset = width / 2
        drawCircle(color.copy(alpha = TRACK_ALPHA), radius = size.minDimension / 2 - inset, style = Stroke(width))
        rotate(spin?.value ?: 0f) {
            drawArc(
                color = color,
                startAngle = -QUARTER_TURN,
                sweepAngle = QUARTER_TURN,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - width, size.height - width),
                style = Stroke(width, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Valo's bubble while it checks, before the first words: three dots breathing one after another
 * over a slow shimmer. Screen readers hear the ellipsis; the header already says what Valo is
 * doing. Under reduced motion the bubble and dots hold still.
 */
@Composable
internal fun TypingBubble(description: String, modifier: Modifier = Modifier) {
    val colors = ValoTheme.colors
    val base = colors.surface.card
    val highlight = colors.surface.quiet
    val still = ValoTheme.motion.reduceMotion
    val transition = if (still) null else rememberInfiniteTransition(label = "typing")
    val sweep = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SHIMMER_MILLIS, easing = LinearEasing)),
        label = "typing-shimmer",
    )
    Box(
        modifier
            .size(TYPING_WIDTH, TYPING_HEIGHT)
            .clip(ValoTheme.shapes.lg)
            .background(base)
            .drawBehind {
                val p = sweep?.value ?: return@drawBehind
                val band = size.width * SHIMMER_BAND
                val start = -band + (size.width + 2 * band) * p
                drawRect(
                    Brush.horizontalGradient(listOf(base, highlight, base), startX = start, endX = start + band),
                )
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(DOT_GAP), verticalAlignment = Alignment.CenterVertically) {
            repeat(DOTS) { index -> TypingDot(transition, index, colors.content.tertiary) }
        }
    }
}

@Composable
private fun TypingDot(transition: InfiniteTransition?, index: Int, color: Color) {
    val pulse: State<Float>? = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(DOT_MILLIS / 2),
            RepeatMode.Reverse,
            initialStartOffset = StartOffset(index * DOT_STAGGER_MILLIS),
        ),
        label = "typing-dot",
    )
    Box(
        Modifier
            .size(DOT)
            .graphicsLayer {
                // Still (reduced motion): fully visible, at rest.
                val p = pulse?.value
                alpha = if (p == null) 1f else DOT_DIM + (1f - DOT_DIM) * p
                translationY = if (p == null) 0f else -DOT_LIFT.toPx() * p
            }
            .background(color, CircleShape),
    )
}

private val TOUCH = 48.dp
private val BUTTON = 40.dp
private val RING = 50.dp
private val RING_STROKE = 2.dp
private val ICON = 22.dp
private val STOP_ICON = 18.dp
private const val POP_FROM = 0.4f
private const val TRACK_ALPHA = 0.22f
private const val FULL_TURN = 360f
private const val QUARTER_TURN = 90f
private const val SPIN_MILLIS = 800

private val TYPING_WIDTH = 40.dp
private val TYPING_HEIGHT = 50.dp
private const val SHIMMER_MILLIS = 1_200
private const val SHIMMER_BAND = 1.5f
private const val DOTS = 3
private val DOT = 4.dp
private val DOT_GAP = 3.dp
private val DOT_LIFT = 2.dp
private const val DOT_DIM = 0.25f
private const val DOT_MILLIS = 1_000
private const val DOT_STAGGER_MILLIS = 150
