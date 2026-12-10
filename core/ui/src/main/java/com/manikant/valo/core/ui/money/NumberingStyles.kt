package com.manikant.valo.core.ui.money

import androidx.compose.runtime.compositionLocalOf
import com.manikant.valo.core.common.money.NumberingStyle
import java.util.Locale

/**
 * The numbering every [AmountText] below uses. `:app` provides the stored choice, or
 * [defaultNumberingStyle] for the device when there is none. v1 is India-first, so anything
 * without a provider (previews, tests) gets Indian numbering.
 */
val LocalNumberingStyle = compositionLocalOf { NumberingStyle.Indian }

/**
 * The style to use until the user picks one: Indian numbering for an Indian region or a Hindi UI,
 * international everywhere else. Lives here, not in `:core:common`, because it reads a platform
 * locale.
 */
fun defaultNumberingStyle(locale: Locale): NumberingStyle =
    if (locale.country == INDIA || locale.language == HINDI) NumberingStyle.Indian else NumberingStyle.International

private const val INDIA = "IN"
private const val HINDI = "hi"
