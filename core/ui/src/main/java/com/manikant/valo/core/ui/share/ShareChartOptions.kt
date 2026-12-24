package com.manikant.valo.core.ui.share

import androidx.compose.runtime.Immutable

/**
 * What a shared chart shows (D-05). Amounts and names stay hidden until the user turns them on;
 * the small *Made with Valo* footer is on until they turn it off.
 */
@Immutable
data class ShareChartOptions(
    val showAmounts: Boolean = false,
    val showNames: Boolean = false,
    val footer: Boolean = true,
)
