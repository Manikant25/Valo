package com.manikant.valo.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic colour roles (APP_SPEC §10.3). Every role has a light and a dark value.
 * Read them through `ValoTheme.colors`, e.g. `ValoTheme.colors.content.primary`.
 *
 * Every text role meets WCAG AA (4.5:1) and every input border, focus ring and accent fill meets
 * 3:1 on every background and surface, in both themes; `ColorContrastTest` enforces this.
 * [LightValoColors] departs from the spec table where the spec value fell short; see its KDoc.
 */
@Immutable
data class ValoColors(
    val background: Background,
    val surface: Surfaces,
    val content: Content,
    val border: Borders,
    val accent: Accent,
    val brand: Brand,
    val status: Status,
    val money: Money,
    val channel: Channels,
    val chart: Chart,
    val character: CharacterColors,
    val scrim: Color,
    val isDark: Boolean,
) {
    @Immutable
    data class Background(
        /** Screen background. */
        val canvas: Color,
        /** Behind sheets and grouped sections. */
        val sunken: Color,
    )

    /**
     * Flat surfaces (#211). Dark mode: card → raised get lighter as they rise; sheets reuse the
     * card's tone over a scrim. Light mode: white canvas, quiet grey cards, white menus and sheets.
     */
    @Immutable
    data class Surfaces(
        val card: Color,
        /** Menus, the floating Valo button. */
        val raised: Color,
        /** Bottom sheets and dialogs. */
        val sheet: Color,
        /** Chips and controls *inside* a card, never the card itself. */
        val quiet: Color,
    )

    @Immutable
    data class Content(
        val primary: Color,
        val secondary: Color,
        /** Timestamps, "not counted" rows. */
        val tertiary: Color,
        val disabled: Color,
        /** Text and icons on [Accent.primary]. */
        val onAccent: Color,
        /** Snackbars, tooltips. */
        val inverse: Color,
    )

    @Immutable
    data class Borders(
        /** The hairline: dividers and rules between grouped rows. */
        val subtle: Color,
        /** Rules inside cards. Cards themselves are flat, without an outline. */
        val card: Color,
        /** Inputs. */
        val strong: Color,
        /** Focus rings. */
        val focus: Color,
    )

    @Immutable
    data class Accent(
        /**
         * The accent on the canvas and surfaces: selected states, text buttons, links, switches,
         * focus marks. Light theme darkens it so it reads as text on white; text on it is
         * `content.onAccent`.
         */
        val primary: Color,
        val pressed: Color,
        /** The primary button's fill: the flat bronze pill, the same in both themes. */
        val fill: Color,
        val fillPressed: Color,
        /** Label and icons on [fill] and [fillPressed]. */
        val onFill: Color,
        /** Tonal buttons, highlights. */
        val container: Color,
        val onContainer: Color,
        /**
         * Accent on inverse surfaces (`content.primary` as background), e.g. snackbar actions.
         * Not in the spec table; added so Material's `inversePrimary` stays readable.
         */
        val onInverse: Color,
    )

    @Immutable
    data class Brand(
        /** Brand headers, splash. */
        val ink: Color,
    )

    @Immutable
    data class Status(
        val positive: Color,
        val positiveContainer: Color,
        /** A tick or label on a [positive] fill: the chat's send button and Check when done. */
        val onPositive: Color,
        val caution: Color,
        val cautionContainer: Color,
        val critical: Color,
        val criticalContainer: Color,
        val info: Color,
        val infoContainer: Color,
    )

    /** Spending is never red: spending isn't an error. */
    @Immutable
    data class Money(
        val debit: Color,
        /** Income and refunds, always shown with "+". */
        val credit: Color,
        /** Internal transfers ("not counted"). */
        val transfer: Color,
        /** Card and BNPL dues. */
        val owed: Color,
    )

    /** Payment channels: money-map bars, channel chips, the ring on Valo's rim. */
    @Immutable
    data class Channels(
        val card: Color,
        val upi: Color,
        val debit: Color,
        val wallet: Color,
        val bnpl: Color,
        val cash: Color,
    )

    /**
     * Chart marks (APP_SPEC §10.7). Every mark colour reaches 3:1 on `surface.card` and
     * `background.canvas` in both themes (`ColorContrastTest`), and every chart labels its marks in
     * words too, so colour is never the only key.
     */
    @Immutable
    data class Chart(
        val grid: Color,
        val axis: Color,
        /**
         * Six categorical series, in the order to use them: sky, bronze, teal, plum, olive, rose.
         * Ranked charts colour the top five and draw the rest as [others].
         */
        val series: List<Color>,
        /** The "N others" bucket and items past the top five: a neutral, never a series colour. */
        val others: Color,
        /** Money that came in (cash flow, waterfall). */
        val moneyIn: Color,
        /** Money that went out (cash flow, waterfall). Not red: spending isn't an error. */
        val moneyOut: Color,
        /** Card and BNPL dues: bill unpaid, card dues on a timeline. */
        val owedFill: Color,
        /** Things worth a look: "not logged", refunds waiting two weeks or more. */
        val cautionFill: Color,
    ) {
        init {
            require(series.size == SERIES_COUNT) { "A chart palette has $SERIES_COUNT series colours" }
        }

        /** Series colour for the [index]th item, wrapping past the sixth. */
        fun seriesAt(index: Int): Color = series[Math.floorMod(index, series.size)]

        companion object {
            const val SERIES_COUNT = 6
        }
    }

    /**
     * Valo the coin, drawn flat: its rim ([coin]), the [coinEdge] it stands on and its feet, its
     * hands ([coinShade]), the face ([face]) inside a dashed ring ([faceShade]) with a soft
     * highlight ([faceLight]), the sparkles ([coinLight]), the red [shield] it turns to when it
     * guards (with its [shieldEdge]), the [badge] of its offline lock, and the [thought] dots.
     */
    @Immutable
    data class CharacterColors(
        val coinLight: Color,
        val coin: Color,
        val coinShade: Color,
        val coinEdge: Color,
        val faceLight: Color,
        val face: Color,
        val faceShade: Color,
        val eye: Color,
        val eyeHighlight: Color,
        val blush: Color,
        val shield: Color,
        val shieldEdge: Color,
        val badge: Color,
        val thought: Color,
    )
}

/**
 * Light theme (#211): white canvas, #F3F4F5 cards, #E1E4E6 hairlines. Departs from the mockups
 * where a value failed WCAG AA on a ground the role is used on (see [ValoPalette] and
 * `ColorContrastTest`):
 * - `content.tertiary` is #656D71, not #6B7377, so it also passes on cards and controls.
 * - `border.strong` is #7D868A, not #8E979B (2.98:1 on white); #8E979B stays `content.disabled`.
 * - `accent.primary` is bronze.700 #8A5222 with white text: #E2A86E is 2.1:1 on white, so it is
 *   only the primary button's fill ([ValoColors.Accent.fill]) with #2B1A0A on it.
 */
val LightValoColors: ValoColors = with(ValoPalette) {
    val contentPrimary = Grey900
    val contentTertiary = Grey600
    ValoColors(
        background = ValoColors.Background(canvas = White, sunken = Grey50),
        surface = ValoColors.Surfaces(card = Grey50, raised = White, sheet = White, quiet = Grey100),
        content = ValoColors.Content(
            primary = contentPrimary,
            secondary = Grey700,
            tertiary = contentTertiary,
            disabled = Grey400,
            onAccent = White,
            inverse = White,
        ),
        border = ValoColors.Borders(
            subtle = Grey200,
            card = Grey200,
            strong = Grey500,
            focus = Bronze700,
        ),
        accent = ValoColors.Accent(
            primary = Bronze700,
            pressed = Bronze900,
            fill = Bronze300,
            fillPressed = BronzePressed,
            onFill = BronzeInk,
            container = Bronze50,
            onContainer = Bronze900,
            onInverse = Bronze300,
        ),
        brand = ValoColors.Brand(ink = Teal700),
        status = ValoColors.Status(
            positive = Moss700,
            positiveContainer = Moss50,
            onPositive = White,
            caution = Amber700,
            cautionContainer = Amber50,
            critical = Brick700,
            criticalContainer = Brick50,
            info = Sky700,
            infoContainer = Sky50,
        ),
        money = ValoColors.Money(debit = contentPrimary, credit = Moss700, transfer = contentTertiary, owed = Amber700),
        channel = ValoColors.Channels(
            card = PlumLight,
            upi = SkyCatLight,
            debit = InkCatLight,
            wallet = TealCatLight,
            bnpl = RoseLight,
            cash = OliveLight,
        ),
        chart = ValoColors.Chart(
            grid = Grey200,
            axis = contentTertiary,
            series = listOf(Sky500, Bronze500, TealCatLight, PlumLight, OliveLight, RoseLight),
            others = Grey500,
            moneyIn = Moss500,
            moneyOut = Teal700,
            owedFill = Amber600,
            cautionFill = Amber600,
        ),
        character = coinColors(sparkle = Bronze500, badge = Teal700, thought = Teal700),
        scrim = Black.copy(alpha = 0.32f),
        isDark = false,
    )
}

/**
 * Dark theme (#211): #141617 canvas, #1F2224 cards, #2E3235 hairlines. Departs from the mockups
 * where a value failed WCAG AA (see [ValoPalette]): `surface.quiet` is #2A2E30, not #33383B, and
 * `border.strong` is #788186, not #697277 (#697277 stays `content.disabled`).
 */
val DarkValoColors: ValoColors = with(ValoPalette) {
    val contentPrimary = Night950
    val contentTertiary = Night700
    ValoColors(
        background = ValoColors.Background(canvas = Night50, sunken = Night0),
        surface = ValoColors.Surfaces(card = Night100, raised = Night200, sheet = Night100, quiet = Night300),
        content = ValoColors.Content(
            primary = contentPrimary,
            secondary = Night800,
            tertiary = contentTertiary,
            disabled = Night500,
            onAccent = BronzeInk,
            inverse = Night50,
        ),
        border = ValoColors.Borders(
            subtle = NightHairline,
            card = NightHairline,
            strong = Night550,
            focus = Bronze300,
        ),
        accent = ValoColors.Accent(
            primary = Bronze300,
            pressed = Bronze100,
            fill = Bronze300,
            fillPressed = BronzePressed,
            onFill = BronzeInk,
            container = NightAccentContainer,
            onContainer = Bronze100,
            onInverse = Bronze700,
        ),
        brand = ValoColors.Brand(ink = TealDark),
        status = ValoColors.Status(
            positive = MossDark,
            positiveContainer = NightPositiveContainer,
            onPositive = MossInk,
            caution = Amber300,
            cautionContainer = NightCautionContainer,
            critical = Brick300,
            criticalContainer = NightCriticalContainer,
            info = Sky300,
            infoContainer = NightInfoContainer,
        ),
        money = ValoColors.Money(
            debit = contentPrimary,
            credit = MossDark,
            transfer = contentTertiary,
            owed = Amber300,
        ),
        channel = ValoColors.Channels(
            card = PlumDark,
            upi = SkyCatDark,
            debit = InkCatDark,
            wallet = TealCatDark,
            bnpl = RoseDark,
            cash = OliveDark,
        ),
        chart = ValoColors.Chart(
            grid = NightHairline,
            axis = contentTertiary,
            series = listOf(ChartSkyDark, ChartBronzeDark, ChartTealDark, ChartPlumDark, ChartOliveDark, ChartRoseDark),
            others = Night550,
            moneyIn = MossDark,
            moneyOut = TealDark,
            owedFill = Amber300,
            cautionFill = Amber300,
        ),
        character = coinColors(sparkle = Bronze100, badge = Teal700, thought = TealDark),
        scrim = Black.copy(alpha = 0.6f),
        isDark = true,
    )
}

/** Valo's colours are the same in both themes; only the marks drawn on the canvas around it differ. */
private fun coinColors(sparkle: Color, badge: Color, thought: Color) = with(ValoPalette) {
    ValoColors.CharacterColors(
        coinLight = sparkle,
        coin = CoinFace,
        coinShade = CoinRing,
        coinEdge = CoinRim,
        faceLight = CoinHighlight,
        face = CoinFace,
        faceShade = CoinRing,
        eye = CoinFeatures,
        eyeHighlight = White,
        blush = Blush,
        shield = Brick500,
        shieldEdge = Brick700,
        badge = badge,
        thought = thought,
    )
}

val LocalValoColors = staticCompositionLocalOf<ValoColors> {
    error("No ValoColors provided. Wrap content in ValoTheme { }.")
}
