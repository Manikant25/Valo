package com.manikant.valo.core.ui.money

import com.manikant.valo.core.common.money.NumberingStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class DefaultNumberingStyleTest {

    @Test
    fun indianRegionOrHindiUsesIndianNumbering() {
        listOf("en-IN", "hi-IN", "hi", "ta-IN", "en-Latn-IN").forEach { tag ->
            assertEquals(tag, NumberingStyle.Indian, defaultNumberingStyle(Locale.forLanguageTag(tag)))
        }
    }

    @Test
    fun everywhereElseUsesInternationalNumbering() {
        listOf("en-US", "en-GB", "en", "de-DE", "ar-AE").forEach { tag ->
            assertEquals(tag, NumberingStyle.International, defaultNumberingStyle(Locale.forLanguageTag(tag)))
        }
    }
}
