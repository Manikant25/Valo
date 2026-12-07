package com.manikant.valo.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * "Contrast is tested, not assumed" (APP_SPEC §10.3). Checks the WCAG 2.x contrast ratio of every
 * foreground role on every background and surface role, in both themes:
 * - text roles need 4.5:1
 * - icons, input borders, focus rings and accent fills need 3:1
 *
 * Decorative roles (`border.subtle`, `border.card`) and `content.disabled` are exempt, as in WCAG.
 *
 * [KNOWN_FAILURES] lists pairs from the current spec palette that fall short. Each one must still
 * fail: once a token is fixed, the test asks for its entry to be removed, so the list only shrinks.
 */
class ColorContrastTest {

    @Test
    fun allRolePairsMeetWcagAa() {
        val results = pairs(LightValoColors, "light") + pairs(DarkValoColors, "dark")
        val unexpectedFailures = results.filter { !it.passes && it.id !in KNOWN_FAILURES }
        val fixedButListed = results.filter { it.passes && it.id in KNOWN_FAILURES }

        assertTrue(
            "Contrast below WCAG AA:\n" + unexpectedFailures.joinToString("\n") { it.describe() },
            unexpectedFailures.isEmpty(),
        )
        assertTrue(
            "These pairs pass now; remove them from KNOWN_FAILURES:\n" +
                fixedButListed.joinToString("\n") { it.describe() },
            fixedButListed.isEmpty(),
        )
    }

    @Test
    fun knownFailuresAllExist() {
        val ids = (pairs(LightValoColors, "light") + pairs(DarkValoColors, "dark")).map { it.id }.toSet()
        val stale = KNOWN_FAILURES - ids
        assertTrue("KNOWN_FAILURES has entries that match no pair: $stale", stale.isEmpty())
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
        )
        val ui = mapOf(
            "border.strong" to c.border.strong,
            "border.focus" to c.border.focus,
            "accent.primary" to c.accent.primary,
        )
        val onFills = listOf(
            Triple("content.onAccent", c.content.onAccent, "accent.primary" to c.accent.primary),
            Triple("content.onAccent", c.content.onAccent, "accent.pressed" to c.accent.pressed),
            Triple("accent.onContainer", c.accent.onContainer, "accent.container" to c.accent.container),
            Triple("content.inverse", c.content.inverse, "content.primary" to c.content.primary),
            // Material's inversePrimary on inverseSurface: snackbar action labels.
            Triple("accent.onInverse", c.accent.onInverse, "content.primary" to c.content.primary),
            Triple("content.primary", c.content.primary, "status.positiveContainer" to c.status.positiveContainer),
            Triple("content.primary", c.content.primary, "status.cautionContainer" to c.status.cautionContainer),
            Triple("content.primary", c.content.primary, "status.criticalContainer" to c.status.criticalContainer),
            Triple("content.primary", c.content.primary, "status.infoContainer" to c.status.infoContainer),
        )

        return buildList {
            for ((g, gc) in grounds) {
                for ((f, fc) in text) add(Check("$theme $f on $g", contrast(fc, gc), TEXT))
                for ((f, fc) in ui) add(Check("$theme $f on $g", contrast(fc, gc), NON_TEXT))
            }
            for ((f, fc, ground) in onFills) {
                add(Check("$theme $f on ${ground.first}", contrast(fc, ground.second), TEXT))
            }
        }
    }

    private companion object {
        const val TEXT = 4.5
        const val NON_TEXT = 3.0

        /**
         * Pairs in the current spec palette (APP_SPEC §10.3) that fail WCAG AA.
         * Tracked in GitHub issue "Design tokens: fix colour pairs that fail WCAG AA contrast".
         */
        val KNOWN_FAILURES = buildSet {
            val lightGrounds = listOf(
                "background.canvas", "background.sunken", "surface.card",
                "surface.raised", "surface.sheet", "surface.quiet",
            )
            for (g in lightGrounds) {
                add("light content.tertiary on $g")
                add("light money.credit on $g")
                add("light money.owed on $g")
                add("light status.positive on $g")
                add("light status.caution on $g")
                add("light border.strong on $g")
            }
            for (g in listOf("background.sunken", "surface.quiet")) {
                add("light status.critical on $g")
                add("light status.info on $g")
            }
            add("light content.onAccent on accent.primary")
            for (g in listOf("surface.sheet", "surface.quiet")) {
                add("dark content.tertiary on $g")
            }
            for (g in listOf("surface.card", "surface.raised", "surface.sheet", "surface.quiet")) {
                add("dark border.strong on $g")
            }
        }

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
