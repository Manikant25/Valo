package com.manikant.valo.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.manikant.valo.core.designsystem.R

/**
 * Mukta (SIL Open Font License, see `core/designsystem/licenses/Mukta-OFL.txt`) covers Latin and
 * Devanagari, has the ₹ glyph and supports tabular figures. Only the weights in use are bundled.
 */
val MuktaFontFamily = FontFamily(MUKTA_FONTS.map { (resId, weight) -> Font(resId, weight) })

/** The bundled Mukta weights. Also read by [warmUpValoFonts]. */
internal val MUKTA_FONTS: List<Pair<Int, FontWeight>>
    get() = listOf(
        R.font.mukta_regular to FontWeight.Normal,
        R.font.mukta_medium to FontWeight.Medium,
        R.font.mukta_semibold to FontWeight.SemiBold,
        R.font.mukta_bold to FontWeight.Bold,
    )

/** Tabular figures: digits line up in lists without a separate monospace font. */
internal const val TABULAR_FIGURES = "tnum"

/** Devanagari's tall marks need about 10% more line height (APP_SPEC §10.4). */
internal const val DEVANAGARI_LINE_HEIGHT_FACTOR = 1.1f

/** Type scale (APP_SPEC §10.4). Read through `ValoTheme.typography`. */
@Immutable
data class ValoTypography(
    /** Safe-to-spend hero. */
    val displayAmount: TextStyle,
    /** Screen hero titles. */
    val headlineLg: TextStyle,
    /** Section headings. */
    val headlineSm: TextStyle,
    /** Card titles. */
    val titleMd: TextStyle,
    /** List primary text. */
    val titleSm: TextStyle,
    /** Valo's chat answers. */
    val bodyLg: TextStyle,
    /** Default body. */
    val bodyMd: TextStyle,
    /** Buttons. */
    val labelLg: TextStyle,
    /** Chips, badges. */
    val labelSm: TextStyle,
    /** Timestamps, helper text. */
    val caption: TextStyle,
    /** Card totals. */
    val amountLg: TextStyle,
    /** List rows. */
    val amountMd: TextStyle,
    /** Chips. */
    val amountSm: TextStyle,
)

/**
 * Builds the type scale. [lineHeightFactor] is 1.0 for Latin scripts and
 * [DEVANAGARI_LINE_HEIGHT_FACTOR] when the UI language is Hindi.
 */
fun valoTypography(
    fontFamily: FontFamily = MuktaFontFamily,
    lineHeightFactor: Float = 1f,
): ValoTypography {
    fun style(size: Int, lineHeight: Int, weight: FontWeight, tabular: Boolean = false) = TextStyle(
        fontFamily = fontFamily,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = (lineHeight * lineHeightFactor).sp,
        fontFeatureSettings = if (tabular) TABULAR_FIGURES else null,
    )
    return ValoTypography(
        displayAmount = style(40, 48, FontWeight.SemiBold, tabular = true),
        headlineLg = style(28, 36, FontWeight.SemiBold),
        headlineSm = style(22, 28, FontWeight.SemiBold),
        titleMd = style(18, 24, FontWeight.Medium),
        titleSm = style(16, 22, FontWeight.Medium),
        bodyLg = style(16, 24, FontWeight.Normal),
        bodyMd = style(14, 20, FontWeight.Normal),
        labelLg = style(14, 20, FontWeight.Medium),
        labelSm = style(12, 16, FontWeight.Medium),
        caption = style(12, 16, FontWeight.Normal),
        amountLg = style(22, 28, FontWeight.SemiBold, tabular = true),
        amountMd = style(16, 22, FontWeight.Medium, tabular = true),
        amountSm = style(13, 18, FontWeight.Medium, tabular = true),
    )
}

/** Picks the Devanagari line-height variant when the UI language is Hindi. */
@Composable
internal fun rememberValoTypography(): ValoTypography {
    val language = LocalConfiguration.current.locales[0].language
    return remember(language) {
        valoTypography(lineHeightFactor = if (language == "hi") DEVANAGARI_LINE_HEIGHT_FACTOR else 1f)
    }
}

val LocalValoTypography = staticCompositionLocalOf<ValoTypography> {
    error("No ValoTypography provided. Wrap content in ValoTheme { }.")
}
