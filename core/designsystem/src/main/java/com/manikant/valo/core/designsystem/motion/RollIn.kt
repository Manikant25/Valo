package com.manikant.valo.core.designsystem.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * A figure that rolls up to its value the first time it shows (#211), like a total arriving: for
 * one frame the text has every digit 1–9 as 0 ("₹00,000"), then [text]. Show the result with
 * [RollingText] or `AmountText(rolling = true)` and the digits roll from 0 to the value; the
 * currency, separators and length stay put, so every locale's formatting works.
 *
 * When not [enabled] (a reopened chat), and under reduced motion, it is [text] from the start.
 */
@Composable
fun rollInText(text: String, enabled: Boolean): String {
    val still = !enabled || ValoTheme.motion.reduceMotion
    var arrived by remember { mutableStateOf(still) }
    LaunchedEffect(Unit) { arrived = true }
    return if (arrived) text else zeroDigits(text)
}

/** [text] with every ASCII digit 1–9 turned to 0; other characters, other scripts' digits too, kept. */
internal fun zeroDigits(text: String): String = buildString(text.length) {
    text.forEach { append(if (it in '1'..'9') '0' else it) }
}
