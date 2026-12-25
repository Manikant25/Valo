package com.manikant.valo.feature.settings.impl

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * Shakes the element sideways once each time [trigger] goes up (a passphrase that didn't open the
 * file), as a field does on a wrong unlock. The offset is read in the graphics layer, so the shake
 * redraws without recomposing. Under reduced motion it stays still; the error text says it all.
 */
@Composable
internal fun Modifier.shakeOn(trigger: Int): Modifier {
    val motion = ValoTheme.motion
    val offset = remember { Animatable(0f) }
    val distance = with(LocalDensity.current) { SHAKE_DISTANCE.toPx() }
    LaunchedEffect(trigger) {
        if (trigger == 0 || motion.reduceMotion) return@LaunchedEffect
        offset.snapTo(0f)
        offset.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = SHAKE_MILLIS
                SHAKE_STEPS.forEachIndexed { index, step -> step * distance at SHAKE_MILLIS * (index + 1) / STEP_COUNT }
            },
        )
    }
    return graphicsLayer { translationX = offset.value }
}

/** The value [value] had at the previous composition (false/null at the first one). */
@Composable
internal fun <T> rememberPrevious(value: T, initial: T): T {
    val holder = remember { arrayOf<Any?>(initial) }

    @Suppress("UNCHECKED_CAST")
    val previous = holder[0] as T
    SideEffect { holder[0] = value }
    return previous
}

/** [onChange] for a switch or chip that also plays the selection tick. */
@Composable
internal fun <T> withTick(onChange: (T) -> Unit): (T) -> Unit {
    val haptics = LocalValoHaptics.current
    return { value ->
        haptics.perform(ValoHapticEvent.Tick)
        onChange(value)
    }
}

/** [onClick] for a button that only steps on (another file, another month), with the tick. */
@Composable
internal fun tickThen(onClick: () -> Unit): () -> Unit {
    val haptics = LocalValoHaptics.current
    return {
        haptics.perform(ValoHapticEvent.Tick)
        onClick()
    }
}

/** Left, right, smaller each time, as the artboard's shake: 12, 8, 4 dp each way. */
private val SHAKE_STEPS = floatArrayOf(-1f, 1f, -2f / 3, 2f / 3, -1f / 3, 1f / 3)
private const val STEP_COUNT = 7
private const val SHAKE_MILLIS = 420
private val SHAKE_DISTANCE = 12.dp
