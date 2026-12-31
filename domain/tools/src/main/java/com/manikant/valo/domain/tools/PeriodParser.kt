package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.PeriodUnit
import com.manikant.valo.domain.engines.RangeResolver
import com.manikant.valo.domain.engines.RangeSpec
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * A period a question asked for: its words, the range they stand for, and its days as a result
 * writes them ("27 Jun – 26 Dec"), or null when it starts after today.
 */
data class AskedPeriod(val phrase: String, val spec: RangeSpec, val dates: String? = null) {
    /** "last 6 months (27 Jun – 26 Dec)". */
    val text: String get() = dates?.let { "$phrase ($it)" } ?: phrase
}

/**
 * The periods a question asks about, found by [PeriodParser] before the model picks a tool
 * (#270), like the resolved terms: the prompt says them, and [apply] puts them in the call, so
 * the model can't answer "the last 6 months" with the last 30 days.
 */
data class QuestionPeriod(
    val periods: List<AskedPeriod>,
    /** The question compares ("vs", "compared to", "more in May or October"). */
    val compare: Boolean = false,
    /** The period came from an earlier question: a follow-up that named none ("only groceries"). */
    val carried: Boolean = false,
) {
    val isEmpty: Boolean get() = periods.isEmpty()

    /**
     * Whether the prompt should say the period: one the range names can't say, or one carried
     * from an earlier question. The model writes a named range itself, and the tools apply it
     * either way; an extra line on those questions only changed how answers were worded.
     */
    val needsLine: Boolean get() = carried || periods.any { it.spec !is RangeSpec.Named }

    /**
     * [call] with its range from the question. A tool that looks back over a range takes the
     * period; `compare_periods` takes two. A compare call for a question with one period and no
     * comparison words becomes a total over that period when it compares other periods (the
     * phone's "how much in the last 6 months" came back as this month vs the last 30 days) or a
     * period with itself; one that compares the asked period with another is kept, since the
     * question may compare in words this parser doesn't read. A total for a question comparing two
     * periods becomes a comparison. Tools without a range, and dues (which look ahead), are left
     * as they are.
     */
    fun apply(call: ToolCall): ToolCall = if (isEmpty) call else withRange(withoutPeriodWords(call))

    /**
     * [call] without filter values that are the question's period words: "christmas day" came back
     * as a merchant. A filter left empty is dropped.
     */
    private fun withoutPeriodWords(call: ToolCall): ToolCall {
        val filter = call.args["filter"] as? JsonObject ?: return call
        val words = periods.map { squash(it.phrase) }

        // "christmas" for "christmas day" too: any value inside the period's words.
        fun periodWord(value: String) = squash(value).let { v -> v.isNotEmpty() && words.any { v in it } }
        val kept = filter.mapValues { (_, values) ->
            (values as? JsonArray)?.let { list ->
                JsonArray(list.filterNot { periodWord((it as? JsonPrimitive)?.content.orEmpty()) })
            } ?: values
        }.filterValues { it !is JsonArray || it.isNotEmpty() }
        return when {
            kept == filter -> call
            kept.isEmpty() -> call.copy(args = JsonObject(call.args - "filter"))
            else -> call.copy(args = JsonObject(call.args + ("filter" to JsonObject(kept))))
        }
    }

    private fun withRange(call: ToolCall): ToolCall {
        val first = RangeWire.encode(periods[0].spec)
        val second = periods.getOrNull(1)?.let { RangeWire.encode(it.spec) }
        val args = call.args
        return when {
            call.name == ToolSchemas.COMPARE_PERIODS -> compared(call, first, second)

            call.name == ToolSchemas.GET_TOTAL_SPEND && second != null && compare -> ToolCall(
                ToolSchemas.COMPARE_PERIODS,
                JsonObject(
                    args.filterKeys { it in COMPARE_KEYS } + mapOf("range_a" to first, "range_b" to second),
                ),
            )

            call.name in LOOK_BACK -> call.with("range" to first)

            else -> call
        }
    }

    /** A comparison with the question's periods, or a total when it asks about one period only. */
    private fun compared(call: ToolCall, first: JsonElement, second: JsonElement?): ToolCall {
        val ranges = listOf(call.args["range_a"], call.args["range_b"])
        val itself = ranges[0] == ranges[1]
        return when {
            second != null -> call.with("range_a" to first, "range_b" to second)
            !compare && (itself || first !in ranges) -> ToolCall(ToolSchemas.GET_TOTAL_SPEND, total(call.args, first))
            first !in ranges -> call.with("range_a" to first)
            else -> call
        }
    }

    private fun ToolCall.with(vararg ranges: Pair<String, JsonElement>) = copy(args = JsonObject(args + ranges))

    private fun total(args: JsonObject, range: JsonElement) =
        JsonObject(args.filterKeys { it in COMPARE_KEYS } + ("range" to range))

    companion object {
        val NONE = QuestionPeriod(emptyList())

        /** Tools with one `range` that looks back; `get_upcoming_dues` looks ahead and keeps its own. */
        val LOOK_BACK = setOf(
            ToolSchemas.GET_TOTAL_SPEND,
            ToolSchemas.LIST_TRANSACTIONS,
            ToolSchemas.EXPLAIN_BALANCE_CHANGE,
            ToolSchemas.GET_AVOIDABLE_COSTS,
            ToolSchemas.GET_UNEXPLAINED_OUTFLOWS,
            ToolSchemas.QUERY_MONEY,
        )

        private fun squash(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

        /** What a total and a comparison share besides their ranges. */
        private val COMPARE_KEYS = setOf("view", "filter")
    }
}

/**
 * Finds the periods in a money question, deterministically and in English (#270): "last 6
 * months", "March", "March 2026", "December last year", "from 1 to 15 November", "since 10
 * October", "July to September", "this quarter", "Q2", "this financial year", "first half of
 * the year", "2nd week of December", "on 14 November", and the named ranges the tools already
 * had. A follow-up's "the month before" or "the week before" shifts the earlier question's
 * period, and a short follow-up that names none ("only groceries") keeps it.
 *
 * Words become [RangeSpec]s against [today] (the device's day in the user's zone) and the
 * region's [financialYearStart]; nothing here writes a date the model reads as an instruction.
 * A period that is one of the named ranges is given as that name, so the tools and the evals see
 * the name they always did. Months without a year are the latest one that has started ("March"
 * in December is this March, "December" in March is last December). Quarters are calendar
 * quarters. Periods in the future ("next month") aren't read: the look-back tools can't answer them.
 */
@Suppress("TooManyFunctions") // One reader per kind of phrase.
class PeriodParser(private val today: LocalDate, private val financialYearStart: Month = Month.JANUARY) {

    private val resolver =
        RangeResolver(FixedClock(today.atStartOfDayIn(TimeZone.UTC)), TimeZone.UTC, financialYearStart)

    /** The periods of [question]; [earlier] are the chat's earlier questions, oldest first. */
    fun parse(question: String, earlier: List<String> = emptyList()): QuestionPeriod {
        var base: AskedPeriod? = null
        earlier.forEach { previous -> parseOne(previous, base).periods.lastOrNull()?.let { base = it } }
        return parseOne(question, base)
    }

    private fun parseOne(question: String, base: AskedPeriod?): QuestionPeriod {
        val text = normalize(question)
        val found = mutableListOf<Found>()
        MATCHERS.forEach { matcher ->
            matcher.regex.findAll(text).filter { match -> found.none { it.range.overlaps(match.range) } }
                .forEach { match -> read(matcher, match, base, found) }
        }
        val read = found.sortedBy { it.range.first }.map { it.period }
        // "compare last 2 months" is last month against the one before, not 2 months against one of them.
        val periods = (read.singleOrNull()?.takeIf { SIDE_BY_SIDE.containsMatchIn(text) }?.let(::lastTwo) ?: read)
            .map(::finished)
        val compare = COMPARE.containsMatchIn(text)
        return when {
            periods.isNotEmpty() -> QuestionPeriod(periods, compare)
            base != null && followUp(text) -> QuestionPeriod(listOf(base), compare, carried = true)
            else -> QuestionPeriod.NONE
        }
    }

    /** [period] as the result gives it: its named range when it has one, and its days. */
    private fun finished(period: AskedPeriod): AskedPeriod {
        val spec = canonical(period.spec)
        val phrase = period.phrase.removePrefix("the ")
        return period.copy(phrase = phrase, spec = spec, dates = looked(spec)?.let(::period))
    }

    /**
     * "the last 2 months" in a question that compares, as the two whole months before this one,
     * the later first; weeks and years the same. Null for any other period.
     */
    private fun lastTwo(asked: AskedPeriod): List<AskedPeriod>? {
        val spec = asked.spec as? RangeSpec.Last
        if (spec?.count != 2) return null
        return when (spec.unit) {
            PeriodUnit.MONTH -> {
                val before = today.minus(2, DateTimeUnit.MONTH)
                listOf(
                    AskedPeriod("last month", RangeSpec.Named(NamedRange.LAST_MONTH)),
                    AskedPeriod("the month before", RangeSpec.CalendarMonth(before.year, before.month)),
                )
            }

            PeriodUnit.WEEK -> resolver.resolve(RangeSpec.Named(NamedRange.LAST_WEEK))?.let { lastWeek ->
                listOf(
                    AskedPeriod("last week", RangeSpec.Named(NamedRange.LAST_WEEK)),
                    AskedPeriod("the week before", before(lastWeek.start, DAYS_IN_WEEK)),
                )
            }

            PeriodUnit.YEAR -> listOf(
                AskedPeriod("last year", RangeSpec.Year(today.year - 1)),
                AskedPeriod("the year before", RangeSpec.Year(today.year - 2)),
            )

            PeriodUnit.DAY -> null
        }
    }

    /** Reads [match] with [matcher] into [found]; a reader may also change the period before it. */
    private fun read(matcher: Matcher, match: MatchResult, base: AskedPeriod?, found: MutableList<Found>) {
        val previous = found.filter { it.range.last < match.range.first }.maxByOrNull { it.range.first }
        val (period, replaced) = matcher.read(this, match, base, previous?.period) ?: return
        if (replaced != null && previous != null) {
            found.remove(previous)
            found += previous.copy(period = replaced)
        }
        found += Found(match.range, period)
    }

    /** The named range with the same days as [spec] (cut at today), else [spec] itself. */
    private fun canonical(spec: RangeSpec): RangeSpec = if (spec is RangeSpec.Named) {
        spec
    } else {
        // Rolling periods become rolling names, calendar ones calendar names: on 30 July "the last 30
        // days" and "this month" are the same days, and the name should be the one the user said.
        val names = if (spec is RangeSpec.Last || spec is RangeSpec.LastDays) ROLLING else CALENDAR
        looked(spec)?.let { days ->
            names.firstOrNull { resolver.resolve(RangeSpec.Named(it)) == days }?.let(RangeSpec::Named)
        } ?: spec
    }

    /** [spec] as days for a look back, or null when it starts after today. */
    internal fun looked(spec: RangeSpec): DateRange? {
        val whole = resolver.resolve(spec)
        return when {
            whole == null || spec is RangeSpec.Named -> whole
            whole.start > today -> null
            else -> DateRange(whole.start, minOf(whole.endInclusive, today))
        }
    }

    // --- Readers, one per kind of phrase. Each returns the period, or null when the words aren't one. ---

    /** "1 to 15 november", "5th dec and 20th dec", "nov 1 to 15": days in [g]'s groups of the match. */
    private fun days(m: MatchResult, g: DayGroups): AskedPeriod? {
        val v = m.groupValues
        val fromMonth = month(v[g.fromMonth])
        val toMonth = month(v[g.toMonth]) ?: fromMonth
        val year = v[g.year].toIntOrNull()
        val to = toMonth?.let { date(year, it, v[g.toDay].toInt()) }
        val from = to?.let { date(year ?: it.year, fromMonth ?: toMonth, v[g.fromDay].toInt()) }
        return if (from == null || to == null || !joined(v[0], v[g.sep])) {
            null
        } else {
            AskedPeriod(v[0].trim(), RangeSpec.Custom(if (from > to) from.minus(1, DateTimeUnit.YEAR) else from, to))
        }
    }

    /** "july to september", "between july and september". */
    private fun months(m: MatchResult): AskedPeriod? {
        val g = m.groupValues
        val fromMonth = month(g[1])
        val toMonth = month(g[TO_MONTH_MONTHS])
        if (fromMonth == null || toMonth == null || !joined(g[0], g[SEP_MONTHS])) return null
        val end = monthRange(g[YEAR_MONTHS].toIntOrNull() ?: g[2].toIntOrNull(), toMonth)
        val first = LocalDate(end.start.year, fromMonth, 1)
        val start = if (first > end.start) first.minus(1, DateTimeUnit.YEAR) else first
        return AskedPeriod(g[0].trim(), RangeSpec.Custom(start, end.endInclusive))
    }

    private fun since(m: MatchResult): AskedPeriod? {
        val g = m.groupValues
        val (dayText, monthText) = if (g[1].isNotEmpty()) g[1] to g[2] else g[SINCE_DAY_AFTER] to g[SINCE_MONTH_FIRST]
        val year = g[SINCE_YEAR].toIntOrNull()
        val from = month(monthText)?.let {
            if (dayText.isEmpty()) monthRange(year, it).start else date(year, it, dayText.toInt())
        }
        return from?.takeIf { it <= today }?.let { AskedPeriod(g[0].trim(), RangeSpec.Custom(it, today)) }
    }

    private fun weekOf(m: MatchResult): AskedPeriod? {
        val month = monthRange(null, month(m.groupValues[2]) ?: return null)
        val lastDay = month.endInclusive.day
        val n = ORDINALS[m.groupValues[1]]
        val start = if (n == null) lastDay - DAYS_IN_WEEK + 1 else (n - 1) * DAYS_IN_WEEK + 1
        val end = minOf(start + DAYS_IN_WEEK - 1, lastDay)
        val year = month.start.year
        return AskedPeriod(
            m.value.trim(),
            RangeSpec.Custom(LocalDate(year, month.start.month, start), LocalDate(year, month.start.month, end)),
        )
    }

    private fun half(m: MatchResult): AskedPeriod {
        val year = m.groupValues[2].toIntOrNull() ?: today.year
        val first = ORDINALS[m.groupValues[1]] == 1
        val start = LocalDate(year, if (first) Month.JANUARY else Month.JULY, 1)
        val end = LocalDate(year, if (first) Month.JUNE else Month.DECEMBER, if (first) JUNE_DAYS else DECEMBER_DAYS)
        return AskedPeriod(m.value.trim(), RangeSpec.Custom(start, end))
    }

    private fun quarter(m: MatchResult): AskedPeriod {
        val g = m.groupValues
        val current = (today.month.ordinal / MONTHS_IN_QUARTER) + 1
        val spec = when {
            g[1].isNotEmpty() -> if (g[1] in THIS) {
                RangeSpec.Quarter(today.year, current)
            } else if (current == 1) {
                RangeSpec.Quarter(today.year - 1, QUARTERS)
            } else {
                RangeSpec.Quarter(today.year, current - 1)
            }

            else -> {
                val q = g[2].toIntOrNull() ?: checkNotNull(ORDINALS[g[QUARTER_ORDINAL]])
                val year = (g[QUARTER_YEAR].ifEmpty { g[QUARTER_YEAR_2] }).toIntOrNull()
                    ?: if (q > current) today.year - 1 else today.year
                RangeSpec.Quarter(year, q)
            }
        }
        return AskedPeriod(m.value.trim(), spec)
    }

    private fun financialYear(m: MatchResult): AskedPeriod {
        val current = resolver.currentFinancialYear()
        val which = m.groupValues[1].ifEmpty { m.groupValues[2] }
        val startYear = if (which in THIS || which.isEmpty()) current else current - 1
        return AskedPeriod(m.value.trim(), RangeSpec.FinancialYear(startYear))
    }

    /**
     * "the month before", "the week before" (the one before [previous], named earlier in the same
     * question, else [base]'s), "the 3 before" ([previous]'s). "Last month with the month before"
     * is October against November, not November twice.
     */
    private fun before(m: MatchResult, base: AskedPeriod?, previous: AskedPeriod?): Pair<AskedPeriod, AskedPeriod?>? =
        if (m.groupValues[2].isNotEmpty()) {
            beforeCount(m, previous)
        } else {
            beforeUnit(m, previous ?: base)?.let { it to null }
        }

    /** "last 3 months with the 3 before": whole months both, the later ones first, replacing [previous]. */
    private fun beforeCount(m: MatchResult, previous: AskedPeriod?): Pair<AskedPeriod, AskedPeriod?>? {
        val prev = previous?.spec as? RangeSpec.Last
        val n = number(m.groupValues[2])?.takeIf { prev?.unit == PeriodUnit.MONTH && it == prev.count } ?: return null
        val firstOfMonth = LocalDate(today.year, today.month, 1)
        val later = RangeSpec.Custom(
            firstOfMonth.minus(n, DateTimeUnit.MONTH),
            firstOfMonth.minus(1, DateTimeUnit.DAY),
        )
        val earlier = RangeSpec.Custom(
            firstOfMonth.minus(2 * n, DateTimeUnit.MONTH),
            firstOfMonth.minus(n, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY),
        )
        return AskedPeriod(m.value.trim(), earlier) to checkNotNull(previous).copy(spec = later)
    }

    /** The month, week or year before [base], or before this one. */
    private fun beforeUnit(m: MatchResult, base: AskedPeriod?): AskedPeriod? =
        oneBefore(m.groupValues[1], base)?.let { AskedPeriod(m.value.trim(), it) }

    /** The [unit] ("month", "week", "year") before [base], or before this one. */
    private fun oneBefore(unit: String, base: AskedPeriod?): RangeSpec? {
        val from = base?.let { looked(it.spec) } ?: when (unit) {
            "week" -> resolver.resolve(RangeSpec.Named(NamedRange.THIS_WEEK))
            "year" -> resolver.resolve(RangeSpec.Named(NamedRange.THIS_YEAR))
            else -> resolver.resolve(RangeSpec.Named(NamedRange.THIS_MONTH))
        } ?: return null
        return when (unit) {
            "month" -> from.start.minus(1, DateTimeUnit.MONTH).let { RangeSpec.CalendarMonth(it.year, it.month) }
            "year" -> RangeSpec.Year(from.start.year - 1)
            "week" -> before(from.start, DAYS_IN_WEEK)
            else -> before(from.start, from.days)
        }
    }

    /**
     * A named period; "the previous month" right after the same month named in the question ("last
     * month compared to the previous month") is the one before it, not that month again.
     */
    private fun namedAfter(m: MatchResult, previous: AskedPeriod?): AskedPeriod? {
        val asked = named(m) ?: return null
        val unit = PREVIOUS_UNIT.find(asked.phrase)?.groupValues?.get(1)
        val again = previous != null && canonical(previous.spec) == canonical(asked.spec)
        return unit?.takeIf { again }?.let { oneBefore(it, previous) }?.let { asked.copy(spec = it) } ?: asked
    }

    private fun last(m: MatchResult): AskedPeriod? {
        val g = m.groupValues
        // A bare "6 months" ("what about 6 months?") needs 2 or more; "1 month" alone is too loose.
        val least = if (LAST_WORDS.containsMatchIn(g[0].trimStart())) 1 else 2
        val n = number(g[1])?.takeIf { it >= least }
        val unit = PeriodUnit.fromWire(g[2])
        return if (n == null || unit == null) null else AskedPeriod(g[0].trim(), RangeSpec.Last(n, unit))
    }

    private fun lastOne(m: MatchResult): AskedPeriod? =
        PeriodUnit.fromWire(m.groupValues[1])?.let { AskedPeriod(m.value.trim(), RangeSpec.Last(1, it)) }

    private fun day(m: MatchResult): AskedPeriod? {
        val g = m.groupValues
        val month = month(g[2].ifEmpty { g[DAY_MONTH_FIRST] })
        val dayNumber = (g[1].ifEmpty { g[DAY_AFTER_MONTH] }).toInt()
        val date = if (month == null) {
            // "on the 14th": this month's, or last month's when the 14th hasn't come yet.
            date(today.year, today.month, dayNumber)?.takeIf { it <= today }
                ?: today.minus(1, DateTimeUnit.MONTH).let { date(it.year, it.month, dayNumber) }
        } else {
            date(g[DAY_YEAR].toIntOrNull(), month, dayNumber)
        } ?: return null
        return AskedPeriod(g[0].trim(), RangeSpec.Custom(date, date))
    }

    private fun holiday(m: MatchResult): AskedPeriod? = HOLIDAYS[m.groupValues[1]]
        ?.let { (month, day) -> date(null, month, day) }
        ?.let { AskedPeriod(m.value.trim(), RangeSpec.Custom(it, it)) }

    private fun month(m: MatchResult): AskedPeriod? {
        val g = m.groupValues
        val word = g[MONTH_WORD]
        // "may" is a month only with a word that makes it one: "in may", "this may", "may 2026".
        val qualified = listOf(MONTH_PRE, MONTH_THIS, MONTH_YEAR).any { g[it].isNotEmpty() }
        val month = month(word)?.takeIf { word != "may" || qualified } ?: return null
        val year = when {
            g[MONTH_YEAR].isNotEmpty() -> g[MONTH_YEAR].toInt()
            g[MONTH_WHICH_YEAR] == "last year" -> today.year - 1
            g[MONTH_WHICH_YEAR] == "this year" || g[MONTH_THIS] == "this" -> today.year
            g[MONTH_THIS] == "last" -> if (month < today.month) today.year else today.year - 1
            else -> monthRange(null, month).start.year
        }
        val phrase = m.value.trim().removePrefix(g[MONTH_PRE]).trim()
        return AskedPeriod(phrase, RangeSpec.CalendarMonth(year, month))
    }

    private fun named(m: MatchResult): AskedPeriod? {
        val spec = when (val words = m.groupValues[1].ifEmpty { m.value.trim() }) {
            "last year", "previous year" -> RangeSpec.Year(today.year - 1)
            else -> NAMED.entries.firstOrNull { (pattern, _) -> pattern.matches(words) }?.value?.let(RangeSpec::Named)
        } ?: return null
        return AskedPeriod(m.value.trim(), spec)
    }

    private fun year(m: MatchResult): AskedPeriod? =
        m.groupValues[1].toInt().takeIf { it <= today.year }?.let { AskedPeriod(m.value.trim(), RangeSpec.Year(it)) }

    // --- Helpers. ---

    /** Days as results write them: "5 Nov", with the year when it isn't this year's. */
    private fun period(range: DateRange): String {
        fun day(date: LocalDate): String {
            val month = date.month.name.take(3).lowercase().replaceFirstChar { it.uppercaseChar() }
            return if (date.year == today.year) "${date.day} $month" else "${date.day} $month ${date.year}"
        }
        val start = day(range.start)
        return if (range.start == range.endInclusive) start else "$start – ${day(range.endInclusive)}"
    }

    /** The latest [month] that has started, or [month] of [year]. */
    private fun monthRange(year: Int?, month: Month): DateRange {
        val y = year ?: if (month <= today.month) today.year else today.year - 1
        return DateRange.month(y, month)
    }

    /** [day] of [month], in [year] or the latest one that has started by then; null for a day the month hasn't. */
    private fun date(year: Int?, month: Month, day: Int): LocalDate? {
        val y = year ?: run {
            val thisYear = runCatching { LocalDate(today.year, month, day) }.getOrNull()
            if (thisYear != null && thisYear <= today) today.year else today.year - 1
        }
        return runCatching { LocalDate(y, month, day) }.getOrNull()
    }

    private fun before(start: LocalDate, days: Int) =
        RangeSpec.Custom(start.minus(days, DateTimeUnit.DAY), start.minus(1, DateTimeUnit.DAY))

    /** Whether two days or months are joined by [separator]: "and" only after "between". */
    private fun joined(phrase: String, separator: String): Boolean = separator != "and" || phrase.startsWith("between")

    private fun followUp(text: String): Boolean = isFollowUp(text)

    /**
     * Whether [question] reads as a follow-up to the one before: it starts "and", "what about",
     * "only", "same"…, points back ("that", "those", "it"), or is five words or fewer.
     */
    fun isFollowUp(question: String): Boolean {
        val text = normalize(question)
        return FOLLOW_UP.containsMatchIn(text) || WORD.findAll(text).count() <= FOLLOW_UP_WORDS
    }

    private data class Found(val range: IntRange, val period: AskedPeriod)

    /** Where a days pattern keeps each part. */
    private class DayGroups(
        val fromDay: Int,
        val fromMonth: Int,
        val sep: Int,
        val toDay: Int,
        val toMonth: Int,
        val year: Int,
    )

    private class Matcher(
        val regex: Regex,
        val read: (PeriodParser, MatchResult, AskedPeriod?, AskedPeriod?) -> Pair<AskedPeriod, AskedPeriod?>?,
    )

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }

    private companion object {
        const val DAYS_IN_WEEK = 7
        const val MONTHS_IN_QUARTER = 3
        const val QUARTERS = 4
        const val JUNE_DAYS = 30
        const val DECEMBER_DAYS = 31
        const val FOLLOW_UP_WORDS = 5

        // Group numbers of the patterns below.
        const val FROM_DAY = 1
        const val FROM_MONTH = 2
        const val SEP = 3
        const val TO_DAY = 4
        const val TO_MONTH = 5
        const val YEAR_GROUP = 6
        const val FROM_DAY_MF = 2
        const val SEP_MF = 3
        const val TO_MONTH_MF = 4
        const val TO_DAY_MF = 5
        const val YEAR_MF = 6
        const val SEP_MONTHS = 3
        const val TO_MONTH_MONTHS = 4
        const val YEAR_MONTHS = 5
        const val SINCE_MONTH_FIRST = 3
        const val SINCE_DAY_AFTER = 4
        const val SINCE_YEAR = 5
        const val QUARTER_ORDINAL = 4
        const val QUARTER_YEAR = 3
        const val QUARTER_YEAR_2 = 5
        const val DAY_MONTH_FIRST = 3
        const val DAY_AFTER_MONTH = 4
        const val DAY_YEAR = 5
        const val MONTH_PRE = 1
        const val MONTH_THIS = 2
        const val MONTH_WORD = 3
        const val MONTH_YEAR = 4
        const val MONTH_WHICH_YEAR = 5

        val MONTH_WORDS = mapOf(
            "january" to Month.JANUARY, "jan" to Month.JANUARY, "february" to Month.FEBRUARY, "feb" to Month.FEBRUARY,
            "march" to Month.MARCH, "mar" to Month.MARCH, "april" to Month.APRIL, "apr" to Month.APRIL,
            "may" to Month.MAY, "june" to Month.JUNE, "jun" to Month.JUNE, "july" to Month.JULY, "jul" to Month.JULY,
            "august" to Month.AUGUST, "aug" to Month.AUGUST, "september" to Month.SEPTEMBER,
            "sept" to Month.SEPTEMBER, "sep" to Month.SEPTEMBER, "october" to Month.OCTOBER, "oct" to Month.OCTOBER,
            "november" to Month.NOVEMBER, "nov" to Month.NOVEMBER, "december" to Month.DECEMBER,
            "dec" to Month.DECEMBER,
        )

        val NUMBER_WORDS = mapOf(
            "one" to 1, "a" to 1, "two" to 2, "a couple of" to 2, "couple of" to 2, "three" to 3, "four" to 4,
            "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11,
            "twelve" to 12, "fifteen" to 15, "eighteen" to 18, "twenty" to 20, "thirty" to 30,
        )

        val ORDINALS = mapOf(
            "first" to 1, "1st" to 1, "second" to 2, "2nd" to 2, "third" to 3, "3rd" to 3, "fourth" to 4, "4th" to 4,
            "fifth" to 5, "5th" to 5,
        )

        val HOLIDAYS = mapOf(
            "christmas day" to (Month.DECEMBER to 25),
            "christmas" to (Month.DECEMBER to 25),
            "new year's day" to (Month.JANUARY to 1),
            "new years day" to (Month.JANUARY to 1),
        )

        val THIS = setOf("this", "current")
        val LAST_WORDS = Regex("^(?:the )?(?:last|past|previous|prev|recent)")
        val PREVIOUS_UNIT = Regex("^prev(?:ious)? (month|week|year)$")

        // Longest names first, so "sept" is read before "sep".
        val M = MONTH_WORDS.keys.sortedByDescending { it.length }.joinToString("|")
        val N = (NUMBER_WORDS.keys.sortedByDescending { it.length } + "\\d{1,4}").joinToString("|")
        const val D = """(\d{1,2})(?:st|nd|rd|th)?"""
        const val TO = """(to|till|until|through|and|-|–)"""
        const val ORD = "first|1st|second|2nd|third|3rd|fourth|4th|fifth|5th"
        val WORD = Regex("""[a-z0-9']+""")
        val ORDINAL_DAY = Regex("""\d(?:st|nd|rd|th)\b""")

        /** Words that set two periods side by side; "than" and "or" alone don't ("more than 5000"). */
        val SIDE_BY_SIDE = Regex("""\b(?:vs|versus|compare[ds]?|comparison|going (?:up|down)|gone (?:up|down))\b""")
        val COMPARE = Regex("""\b(?:vs|versus|compare[ds]?|comparison|compared|than|or|against)\b""")
        val FOLLOW_UP = Regex(
            """^(?:and|what about|how about|only|just|same|without|except|excluding|now|also|then|but|ok|okay|so)""" +
                """\b|""" +
                """\b(?:that|those|it|them)\b""",
        )

        val ROLLING = listOf(NamedRange.TODAY, NamedRange.LAST_30_DAYS, NamedRange.LAST_90_DAYS)
        val CALENDAR = listOf(
            NamedRange.TODAY,
            NamedRange.YESTERDAY,
            NamedRange.THIS_WEEK,
            NamedRange.LAST_WEEK,
            NamedRange.THIS_MONTH,
            NamedRange.LAST_MONTH,
            NamedRange.THIS_YEAR,
        )

        val NAMED: Map<Regex, NamedRange> = mapOf(
            Regex("today|so far today") to NamedRange.TODAY,
            Regex("yesterday") to NamedRange.YESTERDAY,
            Regex("this week|current week|week so far") to NamedRange.THIS_WEEK,
            Regex("last week|previous week") to NamedRange.LAST_WEEK,
            Regex("this month|current month|month so far|this month so far") to NamedRange.THIS_MONTH,
            Regex("last month|previous month|prev month") to NamedRange.LAST_MONTH,
            Regex("this year|current year|year so far|year to date|ytd") to NamedRange.THIS_YEAR,
            Regex("since (?:my )?(?:last )?(?:payday|pay day|salary|i got paid)") to NamedRange.SINCE_PAYDAY,
            Regex("(?:this|current) (?:card |billing |statement )?cycle") to NamedRange.THIS_CARD_CYCLE,
        )

        private fun single(reader: PeriodParser.(MatchResult) -> AskedPeriod?) =
            { parser: PeriodParser, m: MatchResult, _: AskedPeriod?, _: AskedPeriod? ->
                parser.reader(m)?.let { it to null }
            }

        /**
         * In order: a phrase inside a longer one already read is skipped ("1 to 15 november" isn't
         * also "november").
         */
        val MATCHERS: List<Matcher> = listOf(
            Matcher(
                Regex(
                    """(?:from |between )?(?:the )?\b$D(?: of)?(?: ($M))?,? $TO """ +
                        """(?:the )?$D(?: of)? ($M)\b(?:,? (\d{4}))?""",
                ),
                single { days(it, DayGroups(FROM_DAY, FROM_MONTH, SEP, TO_DAY, TO_MONTH, YEAR_GROUP)) },
            ),
            Matcher(
                Regex("""(?:from |between )?\b($M) $D $TO (?:($M) )?$D\b(?:,? (\d{4}))?"""),
                single { days(it, DayGroups(FROM_DAY_MF, 1, SEP_MF, TO_DAY_MF, TO_MONTH_MF, YEAR_MF)) },
            ),
            Matcher(
                Regex("""(?:from |between )?\b($M)(?: (\d{4}))? $TO ($M)\b(?: (\d{4}))?"""),
                single { months(it) },
            ),
            Matcher(
                Regex("""\bsince (?:the )?(?:$D(?: of)? ($M)\b|($M)(?: $D)?\b)(?:,? (\d{4}))?"""),
                single { since(it) },
            ),
            Matcher(Regex("""\b($ORD|last) week of ($M)\b"""), single { weekOf(it) }),
            Matcher(
                Regex("""\b(first|1st|second|2nd) half(?: of (?:the |this )?(?:year|(\d{4})))?"""),
                single { half(it) },
            ),
            Matcher(
                Regex(
                    """\b(?:(this|current|last|previous) quarter|q([1-4])(?: (\d{4}))?|""" +
                        """($ORD) quarter(?: of (\d{4}))?)\b""",
                ),
                single { quarter(it) },
            ),
            Matcher(
                Regex(
                    """\b(?:(this|current|last|previous) (?:financial|fiscal) year|""" +
                        """(this|current|last|previous) fy|(?:the )?(?:financial|fiscal) year)\b""",
                ),
                single { financialYear(it) },
            ),
            Matcher(
                Regex(
                    """(?:\b(?:the )?(?:last|past|previous|prev|recent) |\b)($N) """ +
                        """(day|week|month|year)s?\b(?! ago| before)""",
                ),
                single { last(it) },
            ),
            Matcher(
                Regex("""\b(?:the (?:last|past)|past) (day|week|month|year)\b|\blast 12 months\b"""),
                single {
                    if (it.value.contains("12")) {
                        AskedPeriod(it.value.trim(), RangeSpec.Last(1, PeriodUnit.YEAR))
                    } else {
                        lastOne(it)
                    }
                },
            ),
            Matcher(
                Regex("""\bon (?:the )?(?:$D(?: of)?(?: ($M))?|($M) $D)\b(?:,? (\d{4}))?"""),
                single { m ->
                    // "on the 14th" needs its ordinal: "on 500" is an amount.
                    val named = m.groupValues[2].isNotEmpty() || m.groupValues[DAY_MONTH_FIRST].isNotEmpty()
                    if (named || ORDINAL_DAY.containsMatchIn(m.value)) day(m) else null
                },
            ),
            Matcher(Regex("""\b(christmas day|christmas|new year's day|new years day)\b"""), single { holiday(it) }),
            Matcher(
                Regex(
                    """\b(?:(in|for|during|of|vs|versus|or|and|than|until|till) )?(?:(this|last) )?($M)\b""" +
                        """(?: (\d{4}))?(?: (last year|this year))?""",
                ),
                single { month(it) },
            ),
            Matcher(
                Regex(
                    """\b(today|so far today|yesterday|this week|current week|week so far|last week|previous week|""" +
                        """this month so far|this month|current month|month so far|""" +
                        """last month|previous month|prev month|""" +
                        """this year|current year|year so far|year to date|ytd|last year|previous year|""" +
                        """since (?:my )?(?:last )?(?:payday|pay day|salary|i got paid)|""" +
                        """(?:this|current) (?:card |billing |statement )?cycle)\b""",
                ),
            ) { p, m, _, prev ->
                p.namedAfter(m, prev)?.let { it to null }
            },
            Matcher(Regex("""\b(?:in|for|during|of) (\d{4})\b"""), single { year(it) }),
            // Last, so the period it counts back from ("last month with the month before") is already read.
            Matcher(
                Regex("""\b(?:the )?(month|week|year|quarter) before(?: that| last)?\b|\bthe ($N) before\b"""),
            ) { p, m, base, prev ->
                p.before(m, base, prev)
            },
        )

        fun normalize(text: String): String = text.lowercase()
            .replace('’', '\'')
            .replace(Regex("""[^a-z0-9'\-–]+"""), " ")
            .replace(Regex("""\s*([\-–])\s*"""), " $1 ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        fun month(word: String): Month? = MONTH_WORDS[word]

        fun number(word: String): Int? = word.toIntOrNull() ?: NUMBER_WORDS[word]

        fun IntRange.overlaps(other: IntRange): Boolean = first <= other.last && other.first <= last
    }
}
