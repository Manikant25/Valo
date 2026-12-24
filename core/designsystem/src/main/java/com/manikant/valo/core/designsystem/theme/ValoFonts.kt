package com.manikant.valo.core.designsystem.theme

import android.content.Context
import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.manikant.valo.core.designsystem.R
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle as PlatformFontStyle

/**
 * Valo's typeface: Figtree (SIL Open Font License 1.1, see `core/designsystem/licenses/Figtree-OFL.txt`)
 * for Latin text, with Mukta (same licence, `licenses/Mukta-OFL.txt`) behind it for the glyphs
 * Figtree lacks: the ₹ sign and Devanagari. Both have tabular figures. Only weights 400 and 500
 * are bundled; the app is offline, so there are no downloadable fonts.
 */
val ValoFontFamily: FontFamily = FontFamily(VALO_FONTS)

/** The bundled weights, each Figtree with its Mukta fallback. Also read by [warmUpValoFonts]. */
internal val VALO_FONTS: List<FallbackFont>
    get() = listOf(
        FallbackFont(R.font.figtree_regular, R.font.mukta_regular, FontWeight.Normal),
        FallbackFont(R.font.figtree_medium, R.font.mukta_medium, FontWeight.Medium),
    )

/**
 * One weight of [ValoFontFamily]: the [primary] font with [fallback] for missing glyphs.
 * Compose picks fonts by weight only, so the per-glyph fallback lives in the platform typeface
 * ([Typeface.CustomFallbackBuilder], API 29, Valo's minimum).
 */
internal class FallbackFont(
    @param:FontRes val primary: Int,
    @param:FontRes val fallback: Int,
    override val weight: FontWeight,
) : AndroidFont(FontLoadingStrategy.Blocking, FallbackFontLoader, FontVariation.Settings()) {
    override val style: FontStyle = FontStyle.Normal

    override fun equals(other: Any?): Boolean =
        other is FallbackFont && primary == other.primary && fallback == other.fallback && weight == other.weight

    override fun hashCode(): Int = (primary * 31 + fallback) * 31 + weight.hashCode()

    override fun toString(): String = "FallbackFont(weight=${weight.weight})"
}

/** Builds each [FallbackFont]'s typeface once per process. */
internal object FallbackFontLoader : AndroidFont.TypefaceLoader {
    private val cache = ConcurrentHashMap<FallbackFont, Typeface>()

    override fun loadBlocking(context: Context, font: AndroidFont): Typeface {
        val fallbackFont = font as FallbackFont
        return cache.getOrPut(fallbackFont) { build(context.applicationContext ?: context, fallbackFont) }
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface = loadBlocking(context, font)

    private fun build(context: Context, font: FallbackFont): Typeface = try {
        val resources = context.resources
        val primary = PlatformFontFamily.Builder(PlatformFont.Builder(resources, font.primary).build()).build()
        val fallback = PlatformFontFamily.Builder(PlatformFont.Builder(resources, font.fallback).build()).build()
        Typeface.CustomFallbackBuilder(primary)
            .addCustomFallback(fallback)
            .setStyle(PlatformFontStyle(font.weight.weight, PlatformFontStyle.FONT_SLANT_UPRIGHT))
            .build()
    } catch (_: IOException) {
        // Unreadable font resource: the primary font alone (the system then supplies ₹).
        ResourcesCompat.getFont(context, font.primary) ?: Typeface.DEFAULT
    } catch (_: IllegalArgumentException) {
        ResourcesCompat.getFont(context, font.primary) ?: Typeface.DEFAULT
    }
}
