package com.manikant.valo.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * "Contrast is tested, not assumed" (APP_SPEC §10.3). Checks the WCAG 2.x contrast ratio of every
 * foreground role on every background and surface role, in both themes:
 * - text roles, and `accent.primary` (links and text buttons), need 4.5:1
 * - icons, input borders and focus rings need 3:1
 *
 * Decorative roles (`border.subtle`, `border.card`) and `content.disabled` are exempt, as in WCAG.
 * It also checks the "on" colours the Material 3 bridge ([toMaterialColorScheme]) pairs with
 * Valo roles, so stock Material components stay readable. There is no allowlist: every pair passes.
 */
class ColorContrastTest {

    @Test
    fun allRolePairsMeetWcagAa() {
        val results = pairs(LightValoColors, "light") + pairs(DarkValoColors, "dark")
        val failures = results.filter { !it.passes }

        assertTrue(
            "Contrast below WCAG AA:\n" + failures.joinToString("\n") { it.describe() },
            failures.isEmpty(),
        )
    }

    /**
     * Chart marks are graphical objects (WCAG 1.4.11): 3:1 against the card they sit on and the
     * canvas around it, in both themes. Gridlines are decorative and exempt.
     */
    @Test
    fun chartMarksReachThreeToOneOnCardAndCanvas() {
        val results = chartPairs(LightValoColors, "light") + chartPairs(DarkValoColors, "dark")
        val failures = results.filter { !it.passes }

        assertTrue(
            "Chart marks below 3:1:\n" + failures.joinToString("\n") { it.describe() },
            failures.isEmpty(),
        )
    }

    @Test
    fun chartPaletteHasSixDistinctSeriesInBothThemes() {
        for (c in listOf(LightValoColors, DarkValoColors)) {
            assertEquals(ValoColors.Chart.SERIES_COUNT, c.chart.series.size)
            assertEquals(c.chart.series.size, c.chart.series.toSet().size)
            assertTrue("others is a neutral, not a series colour", c.chart.others !in c.chart.series)
            assertEquals(c.chart.series[0], c.chart.seriesAt(ValoColors.Chart.SERIES_COUNT))
        }
    }

    private fun chartPairs(c: ValoColors, theme: String): List<Check> {
        val grounds = mapOf(
            "surface.card" to c.surface.card,
            "background.canvas" to c.background.canvas,
        )
        val marks = c.chart.series.mapIndexed { i, color -> "chart.series[$i]" to color } + listOf(
            "chart.others" to c.chart.others,
            "chart.axis" to c.chart.axis,
            "chart.moneyIn" to c.chart.moneyIn,
            "chart.moneyOut" to c.chart.moneyOut,
            "chart.owedFill" to c.chart.owedFill,
            "chart.cautionFill" to c.chart.cautionFill,
        )
        return buildList {
            for ((g, gc) in grounds) {
                for ((f, fc) in marks) add(Check("$theme $f on $g", contrast(fc, gc), NON_TEXT))
            }
        }
    }

    private data class Check(val id: String, val ratio: Double, val minimum: Double) {
        val passes get() = ratio >= minimum
        fun describe() = "  $id: ${"%.2f".format(ratio)}:1 (needs $minimum:1)"
    }

    private fun pairs(c: ValoColors, theme: String): List<Check> {
        val grounds = mapOf(
            "background.canvas" to c.background.canvas,
            "background.sunken" to c.background.sunken,
            "surface.card" to c.surface.card,
            "surface.raised" to c.surface.raised,
            "surface.sheet" to c.surface.sheet,
            "surface.quiet" to c.surface.quiet,
        )
        val text = mapOf(
            "content.primary" to c.content.primary,
            "content.secondary" to c.content.secondary,
            "content.tertiary" to c.content.tertiary,
            "brand.ink" to c.brand.ink,
            "money.credit" to c.money.credit,
            "money.owed" to c.money.owed,
            "status.positive" to c.status.positive,
            "status.caution" to c.status.caution,
            "status.critical" to c.status.critical,
            "status.info" to c.status.info,
            // Links, text buttons and "today" labels are drawn in the accent.
            "accent.primary" to c.accent.primary,
        )
        val ui = mapOf(
            "border.strong" to c.border.strong,
            "border.focus" to c.border.focus,
        )
        val onFills = onFillPairs(c)
        // StatusPill and Banner: the tone's icon on the tone's container (text there is content.primary).
        val iconsOnFills = listOf(
            Triple("status.positive", c.status.positive, "status.positiveContainer" to c.status.positiveContainer),
            Triple("status.caution", c.status.caution, "status.cautionContainer" to c.status.cautionContainer),
            Triple("status.critical", c.status.critical, "status.criticalContainer" to c.status.criticalContainer),
            Triple("status.info", c.status.info, "status.infoContainer" to c.status.infoContainer),
        )

        return buildList {
            for ((g, gc) in grounds) {
                for ((f, fc) in text) add(Check("$theme $f on $g", contrast(fc, gc), TEXT))
                for ((f, fc) in ui) add(Check("$theme $f on $g", contrast(fc, gc), NON_TEXT))
            }
            for ((f, fc, ground) in onFills) {
                add(Check("$theme $f on ${ground.first}", contrast(fc, ground.second), TEXT))
            }
            for ((f, fc, ground) in iconsOnFills) {
                add(Check("$theme $f on ${ground.first}", contrast(fc, ground.second), NON_TEXT))
            }
        }
    }

    /** Text on a filled role: the "on" colour of each fill, as the Material bridge pairs them. */
    private fun onFillPairs(c: ValoColors) = listOf(
        Triple("content.onAccent", c.content.onAccent, "accent.primary" to c.accent.primary),
        Triple("content.onAccent", c.content.onAccent, "accent.pressed" to c.accent.pressed),
        // The primary button: the bronze pill and its label.
        Triple("accent.onFill", c.accent.onFill, "accent.fill" to c.accent.fill),
        Triple("accent.onFill", c.accent.onFill, "accent.fillPressed" to c.accent.fillPressed),
        Triple("accent.onContainer", c.accent.onContainer, "accent.container" to c.accent.container),
        // The chat's send button and Check, done: a tick on the positive fill.
        Triple("status.onPositive", c.status.onPositive, "status.positive" to c.status.positive),
        Triple("content.inverse", c.content.inverse, "content.primary" to c.content.primary),
        // Material's inversePrimary on inverseSurface: snackbar action labels.
        Triple("accent.onInverse", c.accent.onInverse, "content.primary" to c.content.primary),
        Triple("content.primary", c.content.primary, "status.positiveContainer" to c.status.positiveContainer),
        Triple("content.primary", c.content.primary, "status.cautionContainer" to c.status.cautionContainer),
        Triple("content.primary", c.content.primary, "status.criticalContainer" to c.status.criticalContainer),
        Triple("content.primary", c.content.primary, "status.infoContainer" to c.status.infoContainer),
        // Material bridge: onSecondary, onTertiary and onError are content.inverse.
        Triple("content.inverse", c.content.inverse, "brand.ink" to c.brand.ink),
        Triple("content.inverse", c.content.inverse, "status.info" to c.status.info),
        Triple("content.inverse", c.content.inverse, "status.critical" to c.status.critical),
    )

    private companion object {
        const val TEXT = 4.5
        const val NON_TEXT = 3.0

        fun contrast(a: Color, b: Color): Double {
            val la = luminance(a)
            val lb = luminance(b)
            return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
        }

        /** WCAG relative luminance of an opaque sRGB colour. */
        fun luminance(c: Color): Double {
            fun channel(v: Float): Double {
                val d = v.toDouble()
                return if (d <= 0.04045) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
        }
    }
}
