package com.manikant.valo.feature.home.impl.trends

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.domain.engines.CategoryMove
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.DaySlot
import com.manikant.valo.domain.engines.PaceSeries
import com.manikant.valo.domain.engines.PayeeMove
import com.manikant.valo.domain.engines.PeriodTotal
import com.manikant.valo.domain.engines.RhythmCell
import com.manikant.valo.domain.engines.RhythmGrid
import com.manikant.valo.domain.engines.Trend
import com.manikant.valo.domain.engines.TrendSeries
import com.manikant.valo.domain.engines.TrendsView
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus

/** Synthetic trends for previews and screenshots: made-up amounts, categories and payees only. */
internal object TrendsPreviewData {

    private fun rupees(major: Long) = Money.ofMajor(major, Currency.INR)

    private val asOf = LocalDate(2027, 1, 12)
    private val month = DateRange.month(2027, Month.JANUARY)
    private val daily = listOf(1850L, 620, 2400, 980, 3100, 1450, 4760, 2200, 2100, 890, 1300, 750)
    private val spent = daily.runningReduce(Long::plus).map(::rupees)
    private val usual = (1..31).map { rupees(1582L * it) }

    val pace = PaceSeries(
        month = month,
        spent = spent,
        usual = usual,
        low = usual.map { Money(it.minor * 88 / 100, it.currency) },
        high = usual.map { Money(it.minor * 112 / 100, it.currency) },
        projected = rupees(57_870),
        months = 3,
    )

    private val eatingOut = CategoryMove("dining_out", rupees(8_420), rupees(5_930), 42)

    private val flat = { major: Long, count: Int -> List(count) { rupees(major) } }

    val trends: List<Trend> = listOf(
        Trend.Pace(12, rupees(22_400), rupees(18_984), 18, TrendSeries(spent, usual), 1.8),
        Trend.Category(
            eatingOut,
            TrendSeries(listOf(5_400L, 6_200, 5_600, 5_700, 6_100, 5_990, 8_420).map(::rupees), flat(5_930, 7)),
            0.84,
        ),
        Trend.Streak(
            days = 3,
            spent = rupees(2_940),
            dailyAverage = rupees(1_582),
            series = TrendSeries(listOf(1_450L, 4_760, 2_200, 2_100, 890, 1_300, 750).map(::rupees), flat(1_582, 7)),
            score = 1.5,
        ),
        Trend.Weekend(
            weekendDaily = rupees(2_860),
            weekdayDaily = rupees(1_360),
            ratioTenths = 21,
            days = 91,
            series = TrendSeries(
                listOf(1_280L, 1_190, 1_420, 1_350, 1_560, 2_740, 2_980).map(::rupees),
                flat(1_360, 7),
            ),
            score = 1.1,
        ),
        Trend.Recurring(
            payeeName = "StreamBox",
            amount = rupees(499),
            on = LocalDate(2027, 1, 3),
            from = null,
            series = TrendSeries(flat(499, 3), flat(499, 3)),
            score = 1.2,
        ),
    )

    private val heat = listOf(
        listOf(120L, 420, 180, 520, 60),
        listOf(90L, 380, 150, 610, 40),
        listOf(140L, 450, 210, 480, 90),
        listOf(110L, 400, 190, 700, 120),
        listOf(130L, 470, 260, 1_080, 540),
        listOf(320L, 690, 880, 1_240, 620),
        listOf(410L, 820, 740, 960, 180),
    )

    private val slotCategory = mapOf(
        DaySlot.MORNING to "groceries",
        DaySlot.MIDDAY to "dining_out",
        DaySlot.AFTERNOON to "shopping",
        DaySlot.EVENING to "dining_out",
        DaySlot.LATE to "transport",
    )

    private val weeks = listOf(10_200L, 11_800, 9_700, 12_400, 10_900, 11_300, 13_600, 12_100, 10_400, 14_800, 13_200)
        .plus(listOf(11_900L, 9_640))

    private val months = listOf(43_100L, 41_800, 45_600, 47_200, 44_900, 46_300)
        .plus(listOf(46_200L, 48_900, 44_700, 51_300, 47_800, 52_100))

    val view = TrendsView(
        asOf = asOf,
        trends = trends,
        pace = pace,
        weekly = weeks
            .mapIndexed { i, total ->
                val start = LocalDate(2026, 10, 5).plus(i * 7, DateTimeUnit.DAY)
                PeriodTotal(DateRange(start, start.plus(6, DateTimeUnit.DAY)), rupees(total))
            },
        monthly = months
            .mapIndexed { i, total -> PeriodTotal(DateRange.month(2026, Month.entries[i]), rupees(total)) },
        categories = listOf(
            eatingOut,
            CategoryMove("shopping", rupees(6_140), rupees(4_800), 28),
            CategoryMove("groceries", rupees(3_310), rupees(3_600), -8),
            CategoryMove("entertainment", rupees(620), rupees(960), -35),
            CategoryMove("travel", rupees(2_680), rupees(2_390), 12),
            CategoryMove("fuel", rupees(1_230), rupees(1_380), -11),
        ),
        payees = listOf(
            PayeeMove("k-corner-cafe", "Corner Café", "dining_out", rupees(3_860), rupees(1_720), 14),
            PayeeMove("k-cityride", "CityRide", "transport", rupees(2_210), rupees(1_030), 11),
            PayeeMove("k-urbanmart", "UrbanMart", "shopping", rupees(4_120), rupees(3_160), 2),
            PayeeMove("k-metro-fresh", "Metro Fresh", "groceries", rupees(1_940), rupees(2_350), 4),
        ),
        rhythm = RhythmGrid(
            range = DateRange(LocalDate(2026, 10, 13), LocalDate(2027, 1, 11)),
            cells = heat.map { row ->
                row.mapIndexed { i, v -> RhythmCell(rupees(v), slotCategory[DaySlot.entries[i]]) }
            },
        ),
    )

    /** One quiet trend only: a streak, with no page dots. */
    val streakOnly = view.copy(trends = trends.filterIsInstance<Trend.Streak>())
}

internal class TrendsPreviewStates : PreviewParameterProvider<TrendsView> {
    override val values = sequenceOf(TrendsPreviewData.view, TrendsPreviewData.streakOnly)
}
