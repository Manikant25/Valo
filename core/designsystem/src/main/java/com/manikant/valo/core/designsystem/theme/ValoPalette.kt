package com.manikant.valo.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * Raw colour scales (APP_SPEC §10.2). Never used directly by features: they read the semantic
 * roles in [ValoColors] instead. This is the only place in the codebase allowed to hold hex values.
 */
internal object ValoPalette {
    // ink: teal-slate, brand
    val Ink50 = Color(0xFFEEF4F4)
    val Ink100 = Color(0xFFD5E3E4)
    val Ink300 = Color(0xFF8FB0B3)
    val Ink500 = Color(0xFF3E6E74)
    val Ink700 = Color(0xFF1E4A50)
    val Ink900 = Color(0xFF0C2226)

    // bronze: the accent
    val Bronze50 = Color(0xFFFBF1E6)
    val Bronze100 = Color(0xFFF4DCC0)
    val Bronze300 = Color(0xFFE2A86E)
    val Bronze500 = Color(0xFFB87333)
    val Bronze700 = Color(0xFF8A5222)
    val Bronze900 = Color(0xFF4D2C10)

    // sand: warm neutrals
    val Sand50 = Color(0xFFFAF8F4)
    val Sand100 = Color(0xFFF2EEE6)
    val Sand300 = Color(0xFFD9D2C4)
    val Sand500 = Color(0xFFA39A88)
    val Sand700 = Color(0xFF5F584C)
    val Sand900 = Color(0xFF23201B)

    // moss: positive
    val Moss50 = Color(0xFFEAF6EF)
    val Moss100 = Color(0xFFCBEAD8)
    val Moss300 = Color(0xFF7CC6A0)
    val Moss500 = Color(0xFF2E8B5F)
    val Moss700 = Color(0xFF1D6243)
    val Moss900 = Color(0xFF0C3121)

    // amber: caution
    val Amber50 = Color(0xFFFFF4E0)
    val Amber100 = Color(0xFFFFE2B0)
    val Amber300 = Color(0xFFF7B955)
    val Amber500 = Color(0xFFC98100)
    val Amber700 = Color(0xFF8F5B00)
    val Amber900 = Color(0xFF4A2F00)

    // brick: critical
    val Brick50 = Color(0xFFFCEBEA)
    val Brick100 = Color(0xFFF8CFCC)
    val Brick300 = Color(0xFFEB8A83)
    val Brick500 = Color(0xFFC8372D)
    val Brick700 = Color(0xFF93231B)
    val Brick900 = Color(0xFF4E100B)

    // sky: info
    val Sky50 = Color(0xFFEAF3FC)
    val Sky100 = Color(0xFFCFE3F8)
    val Sky300 = Color(0xFF86B6EA)
    val Sky500 = Color(0xFF2F74C0)
    val Sky700 = Color(0xFF1F5290)
    val Sky900 = Color(0xFF0D2848)

    // Categorical (payment channels): light / dark pairs
    val PlumLight = Color(0xFF7B4FA8)
    val PlumDark = Color(0xFFB79BD9)
    val SkyCatLight = Color(0xFF2F74C0)
    val SkyCatDark = Color(0xFF86B6EA)
    val InkCatLight = Color(0xFF3E6E74)
    val InkCatDark = Color(0xFF8FB0B3)
    val TealLight = Color(0xFF2A9D8F)
    val TealDark = Color(0xFF7FD1C6)
    val RoseLight = Color(0xFFC2577A)
    val RoseDark = Color(0xFFE89AB3)
    val OliveLight = Color(0xFF7A8B3A)
    val OliveDark = Color(0xFFBACB7E)

    // Chart series, dark steps. The light series reuses the categorical light values above (in the
    // series order sky, bronze, teal, plum, olive, rose). The `*Dark` pastels above are too light and
    // too grey to tell apart as chart fills on the dark card, so charts get their own steps: each
    // reaches 3:1 on the dark card and canvas, and neighbours stay apart for colour-blind readers.
    val ChartSkyDark = Color(0xFF5B9BE0)
    val ChartBronzeDark = Color(0xFFD08A4A)
    val ChartTealDark = Color(0xFF3FB3A3)
    val ChartPlumDark = Color(0xFFA07CD0)
    val ChartOliveDark = Color(0xFF8FA247)
    val ChartRoseDark = Color(0xFFD9708F)

    /**
     * Owed and caution fills in light charts (bills unpaid, "not logged"). Amber.500 is only
     * 2.99:1 on the canvas; this step between 500 and 700 reaches 3.38:1 and stays a fill colour,
     * not a text colour.
     */
    val Amber600 = Color(0xFFBD7800)

    // Theme-specific values from the semantic role table (§10.3) that are not on a scale.
    // Values marked "WCAG" differ from the spec table: the spec value missed WCAG AA on at least one
    // background or surface (see ColorContrastTest). Ratios are against the weakest ground.
    val White = Color(0xFFFFFFFF)
    val Black = Color(0xFF000000)
    val NearBlack = Color(0xFF1B1A17)

    /** WCAG: was #8A8273 (3.29:1 on sunken); now 4.77:1, still lighter than sand.700 (secondary). */
    val SandTertiary = Color(0xFF6F685A)
    val SandDisabled = Color(0xFFBDB5A6)
    val SandBorderSubtle = Color(0xFFECE6DB)
    val SandBorderCard = Color(0xFFE2DBCD)

    /** WCAG: was sand.500 #A39A88 (2.41:1 on sunken); now 3.29:1 for input borders. */
    val SandBorderStrong = Color(0xFF8A8273)
    val Blush = Color(0xFFEBA58F)

    val NightCanvas = Color(0xFF0B1416)
    val NightSunken = Color(0xFF070E10)
    val NightCard = Color(0xFF132124)
    val NightRaised = Color(0xFF1A2B2F)
    val NightSheet = Color(0xFF1F3236)
    val NightQuiet = Color(0xFF223438)
    val NightContentSecondary = Color(0xFFA8BDBF)

    /** WCAG: was #7D9497 (4.06:1 on quiet); now 4.75:1, still darker than content.secondary. */
    val NightContentTertiary = Color(0xFF88A1A4)
    val NightContentDisabled = Color(0xFF4A5F62)
    val NightOnAccent = Color(0xFF1B0F04)
    val NightBorderSubtle = Color(0xFF1F3034)
    val NightBorderCard = Color(0xFF26393D)

    /** WCAG: was #4E6A6E (2.23:1 on quiet); now 3.24:1 for input borders. */
    val NightBorderStrong = Color(0xFF678488)
    val NightAccentContainer = Color(0xFF3A2412)
    val NightPositiveContainer = Color(0xFF12301F)
    val NightCautionContainer = Color(0xFF3A2700)
    val NightCriticalContainer = Color(0xFF3D1210)
    val NightInfoContainer = Color(0xFF0F2540)
    val NightBlush = Color(0xFFC98272)

    // gold: Valo the coin. Its rim, then its face; dark mode is less saturated so it doesn't glow.
    val CoinLight = Color(0xFFF6C468)
    val Coin = Color(0xFFE0A13F)
    val CoinShade = Color(0xFFA9672A)
    val CoinFaceLight = Color(0xFFFBDC9C)
    val CoinFace = Color(0xFFEFBE68)
    val CoinFaceShade = Color(0xFFD99A45)
    val NightCoinLight = Color(0xFFE8B866)
    val NightCoin = Color(0xFFC99040)
    val NightCoinShade = Color(0xFF8F5D2B)
    val NightCoinEdge = Color(0xFF6B4220)
    val NightCoinFaceLight = Color(0xFFF0D295)
    val NightCoinFace = Color(0xFFDDB066)
    val NightCoinFaceShade = Color(0xFFC28E47)
}
