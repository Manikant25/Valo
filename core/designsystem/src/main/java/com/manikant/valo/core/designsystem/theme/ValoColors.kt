package com.manikant.valo.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic colour roles (APP_SPEC §10.3). Every role has a light and a dark value.
 * Read them through `ValoTheme.colors`, e.g. `ValoTheme.colors.content.primary`.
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

    /** Payment channels: money-map bars, channel chips, Valo's scale rows. */
    @Immutable
    data class Channels(
        val card: Color,
        val upi: Color,
        val debit: Color,
        val wallet: Color,
        val bnpl: Color,
        val cash: Color,
    )

    @Immutable
    data class Chart(
        val grid: Color,
        val axis: Color,
    )

    @Immutable
    data class CharacterColors(
        val scale: Color,
        val scaleShade: Color,
        val face: Color,
        val eye: Color,
        val eyeHighlight: Color,
        val blush: Color,
    )
}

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
        border = ValoColors.Borders(subtle = SandBorderSubtle, card = SandBorderCard, strong = Sand500, focus = Bronze500),
        accent = ValoColors.Accent(
            primary = Bronze500,
            pressed = Bronze700,
            container = Bronze50,
            onContainer = Bronze900,
            onInverse = Bronze300,
        ),
        brand = ValoColors.Brand(ink = Ink700),
        status = ValoColors.Status(
            positive = Moss500,
            positiveContainer = Moss50,
            caution = Amber500,
            cautionContainer = Amber50,
            critical = Brick500,
            criticalContainer = Brick50,
            info = Sky500,
            infoContainer = Sky50,
        ),
        money = ValoColors.Money(debit = contentPrimary, credit = Moss500, transfer = contentTertiary, owed = Amber500),
        channel = ValoColors.Channels(
            card = PlumLight,
            upi = SkyCatLight,
            debit = InkCatLight,
            wallet = TealLight,
            bnpl = RoseLight,
            cash = OliveLight,
        ),
        chart = ValoColors.Chart(grid = SandBorderSubtle, axis = contentTertiary),
        character = ValoColors.CharacterColors(
            scale = Bronze500,
            scaleShade = Bronze700,
            face = Bronze100,
            eye = NearBlack,
            eyeHighlight = White,
            blush = Blush,
        ),
        scrim = Black.copy(alpha = 0.4f),
        isDark = false,
    )
}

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
        chart = ValoColors.Chart(grid = NightBorderSubtle, axis = contentTertiary),
        character = ValoColors.CharacterColors(
            scale = NightScale,
            scaleShade = NightScaleShade,
            face = NightFace,
            eye = NightCanvas,
            eyeHighlight = White,
            blush = NightBlush,
        ),
        scrim = Black.copy(alpha = 0.6f),
        isDark = true,
    )
}

val LocalValoColors = staticCompositionLocalOf<ValoColors> {
    error("No ValoColors provided. Wrap content in ValoTheme { }.")
}
