package com.manikant.valo.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Tabular figures: digits line up in lists without a separate monospace font. */
internal const val TABULAR_FIGURES = "tnum"

/**
 * [this] with tabular figures, keeping any other font features. Amounts always use them, even
 * when a caller passes a non-amount style.
 */
fun TextStyle.withTabularFigures(): TextStyle {
    val features = fontFeatureSettings
    return when {
        features.isNullOrBlank() -> copy(fontFeatureSettings = TABULAR_FIGURES)
        TABULAR_FIGURES in features -> this
        else -> copy(fontFeatureSettings = "$features, $TABULAR_FIGURES")
    }
}

/** Devanagari's tall marks need about 10% more line height (APP_SPEC §10.4). */
internal const val DEVANAGARI_LINE_HEIGHT_FACTOR = 1.1f

/**
 * Type scale (APP_SPEC §10.4, restyled for #211): Figtree, light large headings with tight
 * letter-spacing, weight 500 for titles and labels, tabular figures for every amount.
 * Read through `ValoTheme.typography`.
 */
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
    /** Text buttons, row labels, section labels. */
    val labelLg: TextStyle,
    /** The pill buttons' labels. */
    val button: TextStyle,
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
 * [DEVANAGARI_LINE_HEIGHT_FACTOR] when the UI language is Hindi. Sizes are fractional where Figtree,
 * wider than the previous Mukta, would otherwise change line breaks on the current screens.
 */
@Suppress("MagicNumber") // The scale is a table of sizes.
fun valoTypography(fontFamily: FontFamily = ValoFontFamily, lineHeightFactor: Float = 1f): ValoTypography {
    fun style(
        size: Float,
        lineHeight: Float,
        weight: FontWeight,
        tracking: TextUnit = TextUnit.Unspecified,
        tabular: Boolean = false,
    ) = TextStyle(
        fontFamily = fontFamily,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = (lineHeight * lineHeightFactor).sp,
        letterSpacing = tracking,
        fontFeatureSettings = if (tabular) TABULAR_FIGURES else null,
    )
    return ValoTypography(
        displayAmount = style(40f, 48f, FontWeight.Normal, HEADING_TRACKING, tabular = true),
        headlineLg = style(28f, 34f, FontWeight.Normal, HEADING_TRACKING),
        headlineSm = style(23f, 30f, FontWeight.Normal, (-0.02f).em),
        titleMd = style(17f, 24f, FontWeight.Medium),
        titleSm = style(15.5f, 22f, FontWeight.Medium),
        bodyLg = style(15f, 24f, FontWeight.Normal),
        bodyMd = style(13.5f, 20f, FontWeight.Normal),
        labelLg = style(15f, 20f, FontWeight.Medium),
        button = style(16f, 22f, FontWeight.Medium),
        labelSm = style(12f, 16f, FontWeight.Medium),
        caption = style(12f, 16f, FontWeight.Normal),
        amountLg = style(24f, 30f, FontWeight.Normal, (-0.0125f).em, tabular = true),
        amountMd = style(15.5f, 22f, FontWeight.Medium, tabular = true),
        amountSm = style(13f, 18f, FontWeight.Medium, tabular = true),
    )
}

/** Large headings and the hero amount sit tight: about -0.025em, as in the chosen look. */
private val HEADING_TRACKING = (-0.025f).em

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
