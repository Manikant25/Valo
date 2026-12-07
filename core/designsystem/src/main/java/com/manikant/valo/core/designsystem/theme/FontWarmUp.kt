package com.manikant.valo.core.designsystem.theme

import android.content.Context
import android.os.Trace
import androidx.core.content.res.ResourcesCompat

/**
 * Loads Valo's bundled fonts into the typeface cache ahead of the first text layout.
 *
 * Compose 1.13 loads resource fonts with `ResourcesCompat.getFont(context, id)`, whose
 * `TypefaceCompat` cache is separate from the platform `Resources.getFont` cache, so this must make
 * the same call. Measured on a Mi 11 Ultra (debug build): about 40 ms for the four weights cold,
 * under 1 ms once cached. Call it off the main thread, as early as possible.
 */
fun warmUpValoFonts(context: Context) {
    Trace.beginSection("Valo.warmUpFonts")
    try {
        val appContext = context.applicationContext
        MUKTA_FONTS.forEach { (resId, _) -> ResourcesCompat.getFont(appContext, resId) }
    } finally {
        Trace.endSection()
    }
}
