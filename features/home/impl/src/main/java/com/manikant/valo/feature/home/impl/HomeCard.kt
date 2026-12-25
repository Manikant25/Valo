package com.manikant.valo.feature.home.impl

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.pressScale

/**
 * A Home card (#211): flat [ValoCard] that shrinks a little under a finger and plays the tick
 * haptic on a tap, then runs [onTap]. The card itself is no button: it adds no click semantics,
 * so screen readers still read its contents, and controls inside it (the coverage meter, the
 * share button) take their own taps first. A long press (an amount's press-and-hold reveal) or a
 * scroll is not a tap. Not [pressable] (a shared picture of the card), it is a plain card.
 */
@Composable
internal fun HomeCard(
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    pressable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!pressable) {
        ValoCard(modifier, content = content)
        return
    }
    val haptics = LocalValoHaptics.current
    val interactions = remember { MutableInteractionSource() }
    val currentOnTap by rememberUpdatedState(onTap)
    ValoCard(
        modifier = modifier
            .pressScale(interactions, CARD_PRESSED_SCALE)
            .pointerInput(interactions, haptics) {
                detectTapGestures(
                    onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interactions.emit(press)
                        val released = tryAwaitRelease()
                        interactions.emit(
                            if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                        )
                    },
                    // Holding is for revealing a hidden amount, not a tap.
                    onLongPress = {},
                    onTap = {
                        haptics.perform(ValoHapticEvent.Tick)
                        currentOnTap()
                    },
                )
            },
        content = content,
    )
}

/** Cards give a little less than buttons under a finger: they are big. */
private const val CARD_PRESSED_SCALE = 0.98f
