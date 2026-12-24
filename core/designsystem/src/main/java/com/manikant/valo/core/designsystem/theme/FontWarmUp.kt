package com.manikant.valo.core.designsystem.theme

import android.content.Context
import android.os.Trace

/**
 * Builds Valo's typefaces (Figtree with its Mukta fallback, [ValoFontFamily]) ahead of the first
 * text layout. Compose loads them through [FallbackFontLoader], which keeps each typeface once
 * built, so the first frame finds them ready. Call it off the main thread, as early as possible.
 */
fun warmUpValoFonts(context: Context) {
    Trace.beginSection("Valo.warmUpFonts")
    try {
        val appContext = context.applicationContext
        VALO_FONTS.forEach { font -> FallbackFontLoader.loadBlocking(appContext, font) }
    } finally {
        Trace.endSection()
    }
}
