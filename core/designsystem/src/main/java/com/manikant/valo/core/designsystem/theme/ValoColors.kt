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

    /** Surfaces get lighter as they rise in dark mode: card → raised → sheet. */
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
        /** Dividers. */
        val subtle: Color,
        /** Card outlines. */
        val card: Color,
        /** Inputs. */
        val strong: Color,
        /** Focus rings. */
        val focus: Color,
    )

    @Immutable
    data class Accent(
        /** Primary buttons, selected states. */
        val primary: Color,
        val pressed: Color,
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
     * Valo the coin: its rim lit from the top left ([coinLight] → [coin] → [coinShade]), the
     * [coinEdge] it stands on and its hands and feet, the raised face ([faceLight] → [face] →
     * [faceShade]), the face itself, the red [shield] it turns to when it guards (with its
     * [shieldEdge]), the [badge] of its offline lock, and the [thought] dots.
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
 * Light theme. Differs from the APP_SPEC §10.3 table where a spec value failed WCAG AA:
 * - `status.*` and `money.credit` / `money.owed` use the 700 step of their scale instead of the
 *   500 step. They colour text (amounts, "Over budget"), and the 500 steps only reach 2.7–4.5:1 on
 *   `background.sunken`. The 500 steps stay in [ValoPalette] for large fills such as chart bars.
 * - `accent.primary` is bronze.700 with white text (6.34:1) instead of bronze.500 (3.79:1), and
 *   `accent.pressed` moves down a step to bronze.900. Dark text on bronze.500 would pass too
 *   (4.96:1), but it leaves no room for a darker pressed state, and Material draws `primary` as
 *   text in text buttons and tabs, where bronze.500 is only 3.3:1. Bronze.500 stays the brand
 *   colour of the splash and the focus ring.
 * - `content.tertiary` and `border.strong` are darker (see [ValoPalette.SandTertiary] and
 *   [ValoPalette.SandBorderStrong]).
 */
val LightValoColors: ValoColors = with(ValoPalette) {
    val contentPrimary = NearBlack
    val contentTertiary = SandTertiary
    ValoColors(
        background = ValoColors.Background(canvas = Sand50, sunken = Sand100),
        surface = ValoColors.Surfaces(card = White, raised = White, sheet = White, quiet = Sand100),
        content = ValoColors.Content(
            primary = contentPrimary,
            secondary = Sand700,
            tertiary = contentTertiary,
            disabled = SandDisabled,
            onAccent = White,
            inverse = Sand50,
        ),
        border = ValoColors.Borders(
            subtle = SandBorderSubtle,
            card = SandBorderCard,
            strong = SandBorderStrong,
            focus = Bronze500,
        ),
        accent = ValoColors.Accent(
            primary = Bronze700,
            pressed = Bronze900,
            container = Bronze50,
            onContainer = Bronze900,
            onInverse = Bronze300,
        ),
        brand = ValoColors.Brand(ink = Ink700),
        status = ValoColors.Status(
            positive = Moss700,
            positiveContainer = Moss50,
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
            wallet = TealLight,
            bnpl = RoseLight,
            cash = OliveLight,
        ),
        chart = ValoColors.Chart(
            grid = SandBorderSubtle,
            axis = contentTertiary,
            series = listOf(Sky500, Bronze500, TealLight, PlumLight, OliveLight, RoseLight),
            // Sand.500 is only 2.63:1 on the canvas; border.strong's step reaches 3.59:1.
            others = SandBorderStrong,
            moneyIn = Moss500,
            moneyOut = Ink500,
            owedFill = Amber600,
            cautionFill = Amber600,
        ),
        character = ValoColors.CharacterColors(
            coinLight = CoinLight,
            coin = Coin,
            coinShade = CoinShade,
            coinEdge = Bronze700,
            faceLight = CoinFaceLight,
            face = CoinFace,
            faceShade = CoinFaceShade,
            eye = NearBlack,
            eyeHighlight = White,
            blush = Blush,
            shield = Brick500,
            shieldEdge = Brick700,
            badge = Ink700,
            thought = Ink500,
        ),
        scrim = Black.copy(alpha = 0.4f),
        isDark = false,
    )
}

/**
 * Dark theme. Matches the APP_SPEC §10.3 table except `content.tertiary` and `border.strong`,
 * which are a little lighter so they pass on `surface.sheet` and `surface.quiet` (see
 * [ValoPalette.NightContentTertiary] and [ValoPalette.NightBorderStrong]).
 */
val DarkValoColors: ValoColors = with(ValoPalette) {
    val contentPrimary = Ink50
    val contentTertiary = NightContentTertiary
    ValoColors(
        background = ValoColors.Background(canvas = NightCanvas, sunken = NightSunken),
        surface = ValoColors.Surfaces(card = NightCard, raised = NightRaised, sheet = NightSheet, quiet = NightQuiet),
        content = ValoColors.Content(
            primary = contentPrimary,
            secondary = NightContentSecondary,
            tertiary = contentTertiary,
            disabled = NightContentDisabled,
            onAccent = NightOnAccent,
            inverse = NightCanvas,
        ),
        border = ValoColors.Borders(
            subtle = NightBorderSubtle,
            card = NightBorderCard,
            strong = NightBorderStrong,
            focus = Bronze300,
        ),
        accent = ValoColors.Accent(
            primary = Bronze300,
            pressed = Bronze100,
            container = NightAccentContainer,
            onContainer = Bronze100,
            onInverse = Bronze700,
        ),
        brand = ValoColors.Brand(ink = Ink300),
        status = ValoColors.Status(
            positive = Moss300,
            positiveContainer = NightPositiveContainer,
            caution = Amber300,
            cautionContainer = NightCautionContainer,
            critical = Brick300,
            criticalContainer = NightCriticalContainer,
            info = Sky300,
            infoContainer = NightInfoContainer,
        ),
        money = ValoColors.Money(debit = contentPrimary, credit = Moss300, transfer = contentTertiary, owed = Amber300),
        channel = ValoColors.Channels(
            card = PlumDark,
            upi = SkyCatDark,
            debit = InkCatDark,
            wallet = TealDark,
            bnpl = RoseDark,
            cash = OliveDark,
        ),
        chart = ValoColors.Chart(
            grid = NightBorderSubtle,
            axis = contentTertiary,
            series = listOf(ChartSkyDark, ChartBronzeDark, ChartTealDark, ChartPlumDark, ChartOliveDark, ChartRoseDark),
            others = NightBorderStrong,
            moneyIn = Moss300,
            moneyOut = Ink300,
            owedFill = Amber300,
            cautionFill = Amber300,
        ),
        character = ValoColors.CharacterColors(
            coinLight = NightCoinLight,
            coin = NightCoin,
            coinShade = NightCoinShade,
            coinEdge = NightCoinEdge,
            faceLight = NightCoinFaceLight,
            face = NightCoinFace,
            faceShade = NightCoinFaceShade,
            eye = NightCanvas,
            eyeHighlight = White,
            blush = NightBlush,
            shield = Brick500,
            shieldEdge = Brick700,
            badge = Ink700,
            thought = Ink300,
        ),
        scrim = Black.copy(alpha = 0.6f),
        isDark = true,
    )
}

val LocalValoColors = staticCompositionLocalOf<ValoColors> {
    error("No ValoColors provided. Wrap content in ValoTheme { }.")
}
