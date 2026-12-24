package com.manikant.valo.core.designsystem.theme

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Figtree has no ₹ and no Devanagari, so [ValoFontFamily] puts Mukta behind it. Measures each
 * glyph in the combined typeface against each font alone to see which one drew it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ValoFontsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun latinAndDigitsComeFromFigtreeRupeeAndDevanagariFromMukta() {
        for ((index, font) in VALO_FONTS.withIndex()) {
            val combined = FallbackFontLoader.loadBlocking(context, font)
            val figtree = checkNotNull(ResourcesCompat.getFont(context, font.primary))
            val mukta = checkNotNull(ResourcesCompat.getFont(context, font.fallback))
            val latin = "Valo 0123456789"
            assertEquals("weight $index: $latin", width(figtree, latin), width(combined, latin), 0f)
            for (text in listOf("₹", "नमस्ते")) {
                assertEquals("weight $index: $text", width(mukta, text), width(combined, text), 0f)
            }
        }
    }

    @Test
    fun eachWeightKeepsItsWeight() {
        assertEquals(listOf(400, 500), VALO_FONTS.map { FallbackFontLoader.loadBlocking(context, it).weight })
        assertEquals(R.font.figtree_medium, VALO_FONTS[1].primary)
    }

    private fun width(typeface: Typeface, text: String): Float =
        Paint().apply {
            this.typeface = typeface
            textSize = TEXT_SIZE
        }.measureText(text)

    private companion object {
        const val TEXT_SIZE = 100f
    }
}
