package com.manikant.valo.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * Raw colour values (APP_SPEC §10.2, restyled for the flat look of #211). Never used directly by
 * features: they read the semantic roles in [ValoColors] instead. This is the only place in the
 * codebase allowed to hold hex values.
 */
internal object ValoPalette {
    // bronze: the accent
    val Bronze50 = Color(0xFFFBF1E6)
    val Bronze100 = Color(0xFFF4DCC0)
    val Bronze300 = Color(0xFFE2A86E)
    val Bronze500 = Color(0xFFB87333)
    val Bronze600 = Color(0xFFA8662C)
    val Bronze700 = Color(0xFF8A5222)
    val Bronze900 = Color(0xFF4D2C10)

    /** Text and icons on a [Bronze300] fill: the primary button's label. */
    val BronzeInk = Color(0xFF2B1A0A)

    /** The primary button pressed: a step darker than [Bronze300] that keeps [BronzeInk] at AA. */
    val BronzePressed = Color(0xFFD39457)

    // moss: positive
    val Moss50 = Color(0xFFEAF6EF)
    val Moss500 = Color(0xFF2E8B5F)
    val Moss700 = Color(0xFF2C7355)
    val MossDark = Color(0xFF86C5A6)

    /** A tick on a [MossDark] fill (dark theme). */
    val MossInk = Color(0xFF14301F)

    // amber: caution
    val Amber50 = Color(0xFFFFF4E0)
    val Amber300 = Color(0xFFF7B955)
    val Amber700 = Color(0xFF8F5B00)

    /**
     * Owed and caution fills in light charts (bills unpaid, "not logged"). Amber.500 is only
     * 2.99:1 on white; this step between 500 and 700 stays a fill colour, not a text colour.
     */
    val Amber600 = Color(0xFFB57200)

    // brick: critical (scams and destructive confirms only; spending is never red)
    val Brick50 = Color(0xFFFCEBEA)
    val Brick300 = Color(0xFFEB8A83)
    val Brick500 = Color(0xFFC8372D)
    val Brick700 = Color(0xFF93231B)

    // sky: info
    val Sky50 = Color(0xFFEAF3FC)
    val Sky300 = Color(0xFF86B6EA)
    val Sky500 = Color(0xFF2F74C0)
    val Sky700 = Color(0xFF1F5290)

    // teal: brand ink and money going out on charts
    val Teal700 = Color(0xFF2F6F78)
    val TealDark = Color(0xFF5FA8B0)

    // Categorical (payment channels): light / dark pairs
    val PlumLight = Color(0xFF7B4FA8)
    val PlumDark = Color(0xFFB79BD9)
    val SkyCatLight = Color(0xFF2F74C0)
    val SkyCatDark = Color(0xFF86B6EA)
    val InkCatLight = Color(0xFF3E6E74)
    val InkCatDark = Color(0xFF8FB0B3)
    val TealCatLight = Color(0xFF2A9D8F)
    val TealCatDark = Color(0xFF7FD1C6)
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
     * Light neutrals: a white canvas, quiet grey cards, a soft hairline. Values marked "WCAG"
     * differ from the #211 mockups because the mockup value missed AA on a ground the role is
     * used on (see ColorContrastTest).
     */
    val White = Color(0xFFFFFFFF)
    val Black = Color(0xFF000000)
    val Grey50 = Color(0xFFF3F4F5)
    val Grey100 = Color(0xFFECEEEF)
    val Grey200 = Color(0xFFE1E4E6)
    val Grey400 = Color(0xFF8E979B)

    /** WCAG: outlines #8E979B are 2.98:1 on white; this step reaches 3:1 on every light ground. */
    val Grey500 = Color(0xFF7D868A)

    /**
     * WCAG: the mockups' tertiary #6B7377 passes on white only (4.39:1 on cards); this step passes
     * on cards and controls too and stays lighter than [Grey700].
     */
    val Grey600 = Color(0xFF656D71)
    val Grey700 = Color(0xFF5C6468)
    val Grey900 = Color(0xFF1C1F21)

    /** Dark neutrals: surfaces get lighter as they rise. */
    val Night0 = Color(0xFF0F1112)
    val Night50 = Color(0xFF141617)
    val Night100 = Color(0xFF1F2224)
    val Night200 = Color(0xFF26292B)

    /**
     * WCAG: chips and tracks inside a card. The mockups' #33383B leaves tertiary text at 3.99:1;
     * this step keeps it at 4.61:1.
     */
    val Night300 = Color(0xFF2A2E30)
    val NightHairline = Color(0xFF2E3235)
    val Night500 = Color(0xFF697277)

    /** WCAG: outlines #697277 are 2.79:1 on controls; this step reaches 3:1 on every dark ground. */
    val Night550 = Color(0xFF788186)
    val Night700 = Color(0xFF8E979C)
    val Night800 = Color(0xFFA0A8AC)
    val Night950 = Color(0xFFECEEEF)

    /** The user's chat bubble and tonal highlights on the dark canvas: bronze at low strength. */
    val NightAccentContainer = Color(0xFF312A23)
    val NightPositiveContainer = Color(0xFF14291F)
    val NightCautionContainer = Color(0xFF332508)
    val NightCriticalContainer = Color(0xFF3A1714)
    val NightInfoContainer = Color(0xFF13233A)

    // Valo the coin: the same colours in both themes, flat (no gradients).
    val CoinFace = Bronze300
    val CoinRing = Bronze600
    val CoinRim = Bronze700
    val CoinFeatures = Bronze900
    val CoinHighlight = Bronze50
    val Blush = Color(0xFFEBA58F)
}
