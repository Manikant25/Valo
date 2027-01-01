package com.manikant.valo.feature.home.impl.trends

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.domain.engines.Trend
import com.manikant.valo.domain.engines.TrendDirection
import com.manikant.valo.feature.home.impl.R
import com.manikant.valo.feature.home.impl.categoryName
import com.manikant.valo.feature.home.impl.dayAndMonth
import kotlinx.datetime.LocalDate
import kotlin.math.abs

/** What a trend says, in words: a small label, the headline, one line of detail and its pill. */
internal data class TrendLabel(
    val eyebrow: String,
    val headline: String,
    val detail: String,
    val pill: String,
    val direction: TrendDirection,
)

/**
 * [trend] in words as of [asOf]. The day's [hot] trend is labelled "Today's trend"; the others by
 * their kind. Amounts in the sentences follow privacy mode.
 */
@Composable
internal fun trendLabel(trend: Trend, asOf: LocalDate, hot: Boolean): TrendLabel {
    val label = when (trend) {
        is Trend.Pace -> paceLabel(trend, asOf)
        is Trend.Category -> categoryLabel(trend)
        is Trend.Weekend -> weekendLabel(trend)
        is Trend.Streak -> streakLabel(trend)
        is Trend.Recurring -> recurringLabel(trend)
    }
    return if (hot) label.copy(eyebrow = stringResource(R.string.trends_hot)) else label
}

@Composable
private fun paceLabel(trend: Trend.Pace, asOf: LocalDate) = TrendLabel(
    eyebrow = stringResource(R.string.trends_kind_pace),
    headline = stringResource(
        if (trend.percent >= 0) R.string.trends_pace_more else R.string.trends_pace_less,
        abs(trend.percent),
    ),
    detail = stringResource(
        R.string.trends_pace_detail,
        trendMoney(trend.spent),
        dayAndMonth(asOf),
        trendMoney(trend.usual),
    ),
    pill = percentPill(trend.percent),
    direction = trend.direction,
)

@Composable
private fun categoryLabel(trend: Trend.Category): TrendLabel {
    val move = trend.move
    return TrendLabel(
        eyebrow = stringResource(R.string.trends_kind_category),
        headline = stringResource(
            if (move.percent >= 0) R.string.trends_category_more else R.string.trends_category_less,
            categoryName(move.categoryId),
            abs(move.percent),
        ),
        detail = stringResource(R.string.trends_category_detail, trendMoney(move.now), trendMoney(move.usual)),
        pill = percentPill(move.percent),
        direction = trend.direction,
    )
}

@Composable
private fun weekendLabel(trend: Trend.Weekend): TrendLabel {
    val ratio = ratioText(trend.ratioTenths)
    return TrendLabel(
        eyebrow = stringResource(R.string.trends_kind_weekend),
        headline = stringResource(R.string.trends_weekend, ratio),
        detail = stringResource(
            R.string.trends_weekend_detail,
            trendMoney(trend.weekendDaily),
            trendMoney(trend.weekdayDaily),
            trend.days,
        ),
        pill = "$ratio×",
        direction = trend.direction,
    )
}

@Composable
private fun streakLabel(trend: Trend.Streak) = TrendLabel(
    eyebrow = stringResource(R.string.trends_kind_streak),
    headline = pluralStringResource(R.plurals.trends_streak, trend.days, trend.days),
    detail = stringResource(R.string.trends_streak_detail, trendMoney(trend.spent), trendMoney(trend.dailyAverage)),
    pill = pluralStringResource(R.plurals.trends_streak_pill, trend.days, trend.days),
    direction = trend.direction,
)

@Composable
private fun recurringLabel(trend: Trend.Recurring): TrendLabel {
    val from = trend.from
    val on = dayAndMonth(trend.on)
    return if (from == null) {
        TrendLabel(
            eyebrow = stringResource(R.string.trends_kind_recurring),
            headline = stringResource(R.string.trends_recurring_new, trend.payeeName),
            detail = stringResource(R.string.trends_recurring_new_detail, trendMoney(trend.amount), on),
            pill = stringResource(R.string.trends_recurring_new_pill),
            direction = trend.direction,
        )
    } else {
        val percent = if (from.minor > 0) ((trend.amount.minor - from.minor) * PERCENT / from.minor).toInt() else 0
        TrendLabel(
            eyebrow = stringResource(R.string.trends_kind_recurring),
            headline = stringResource(R.string.trends_recurring_rise, trend.payeeName, trendMoney(trend.amount)),
            detail = stringResource(R.string.trends_recurring_rise_detail, trendMoney(from), on),
            pill = percentPill(percent),
            direction = trend.direction,
        )
    }
}

@Composable
private fun percentPill(percent: Int): String =
    stringResource(if (percent >= 0) R.string.trends_up else R.string.trends_down, abs(percent))

/** 21 tenths → "2.1". */
internal fun ratioText(tenths: Int): String = "${tenths / TENTHS}.${tenths % TENTHS}"

/**
 * [amount] as the rest of Home writes it, rounded to whole units (trends compare averages, where
 * paise are noise), or masked in privacy mode.
 */
@Composable
internal fun trendMoney(amount: Money): String = if (LocalPrivacyMode.current) {
    maskedAmount(amount.currency.symbol)
} else {
    MoneyFormat.format(amount.wholeUnits(), LocalNumberingStyle.current)
}

/** [this] rounded half up to a whole major unit: ₹11,687.69 → ₹11,688. */
internal fun Money.wholeUnits(): Money {
    var unit = 1L
    repeat(currency.minorDigits) { unit *= DECIMAL }
    val rounded = Math.floorDiv(minor + unit / 2, unit) * unit
    return Money(rounded, currency)
}

/** The colours a trend is drawn in: bronze for more spending, moss for less, sky for neither. */
internal data class TrendColors(val line: Color, val container: Color, val onContainer: Color)

@Composable
@ReadOnlyComposable
internal fun TrendDirection.colors(): TrendColors {
    val colors = ValoTheme.colors
    return when (this) {
        TrendDirection.MORE -> TrendColors(colors.accent.primary, colors.accent.container, colors.accent.onContainer)

        TrendDirection.LESS -> TrendColors(
            colors.status.positive,
            colors.status.positiveContainer,
            colors.status.positive,
        )

        TrendDirection.NEUTRAL -> TrendColors(colors.status.info, colors.status.infoContainer, colors.status.info)
    }
}

private const val PERCENT = 100L
private const val TENTHS = 10
private const val DECIMAL = 10L
