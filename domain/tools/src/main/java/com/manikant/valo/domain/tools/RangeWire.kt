package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.PeriodUnit
import com.manikant.valo.domain.engines.RangeSpec
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * How a `range` argument is written (#270). A name from the [NamedRange] list, as the model writes
 * it, or one of these objects, which Kotlin writes from the question's words ([PeriodParser]):
 *
 * - `{"last": 6, "unit": "month"}`: the last 6 days, weeks, months or years, rolling to today;
 * - `{"month": 3, "year": 2026}`: a calendar month;
 * - `{"quarter": 2, "year": 2026}`: a calendar quarter;
 * - `{"year": 2026}`: a calendar year;
 * - `{"fy": 2026}`: the financial year that starts in 2026, in the region's month;
 * - `{"from": "2026-11-01", "to": "2026-11-15"}`: days the user named.
 *
 * The grammar the model decodes with lists only the names, so a model never writes dates or does
 * date arithmetic; the objects exist so a call says exactly which period it ran for.
 */
object RangeWire {

    /** Years a range may name, so a typo can't ask for the year 20026. */
    private val YEARS = 1900..2200
    private const val MAX_LAST = 3660

    fun parse(value: JsonElement?): RangeSpec? = when (value) {
        is JsonPrimitive -> value.takeIf { it.isString }?.content?.let(NamedRange::fromWire)?.let(RangeSpec::Named)
        is JsonObject -> runCatching { obj(value) }.getOrNull()
        else -> null
    }

    fun encode(spec: RangeSpec): JsonElement = when (spec) {
        is RangeSpec.Named -> JsonPrimitive(spec.range.wire)

        is RangeSpec.Last -> buildJsonObject {
            put(LAST, spec.count)
            put(UNIT, spec.unit.wire)
        }

        is RangeSpec.LastDays -> buildJsonObject {
            put(LAST, spec.days)
            put(UNIT, PeriodUnit.DAY.wire)
        }

        is RangeSpec.CalendarMonth -> buildJsonObject {
            put(MONTH, spec.month.ordinal + 1)
            put(YEAR, spec.year)
        }

        is RangeSpec.Quarter -> buildJsonObject {
            put(QUARTER, spec.quarter)
            put(YEAR, spec.year)
        }

        is RangeSpec.Year -> buildJsonObject { put(YEAR, spec.year) }

        is RangeSpec.FinancialYear -> buildJsonObject { put(FY, spec.startYear) }

        is RangeSpec.Custom -> buildJsonObject {
            put(FROM, spec.start.toString())
            put(TO, spec.endInclusive.toString())
        }
    }

    private fun obj(value: JsonObject): RangeSpec? = READERS[value.keys]?.invoke(Fields(value))

    /** An object's values, read without a model's slips throwing: a string where a number goes is null. */
    private class Fields(private val value: JsonObject) {
        fun int(key: String): Int? = (value[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

        fun string(key: String): String? = (value[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        fun date(key: String): LocalDate? = string(key)?.let(LocalDate::parse)?.takeIf { it.year in YEARS }

        val year: Int? get() = int(YEAR)?.takeIf { it in YEARS }
    }

    /** One reader per shape, by the object's keys. A custom range that ends before it starts throws, and is null. */
    private val READERS: Map<Set<String>, (Fields) -> RangeSpec?> = mapOf(
        setOf(LAST, UNIT) to { f ->
            val unit = f.string(UNIT)?.let(PeriodUnit::fromWire)
            f.int(LAST)?.takeIf { it in 1..MAX_LAST }?.let { n -> unit?.let { RangeSpec.Last(n, it) } }
        },
        setOf(MONTH, YEAR) to { f ->
            val month = f.int(MONTH)?.takeIf { it in 1..MONTHS }?.let { Month.entries[it - 1] }
            month?.let { m -> f.year?.let { RangeSpec.CalendarMonth(it, m) } }
        },
        setOf(QUARTER, YEAR) to { f ->
            f.int(QUARTER)?.takeIf { it in 1..QUARTERS }?.let { q -> f.year?.let { RangeSpec.Quarter(it, q) } }
        },
        setOf(YEAR) to { f -> f.year?.let(RangeSpec::Year) },
        setOf(FY) to { f -> f.int(FY)?.takeIf { it in YEARS }?.let(RangeSpec::FinancialYear) },
        setOf(FROM, TO) to { f -> f.date(FROM)?.let { from -> f.date(TO)?.let { RangeSpec.Custom(from, it) } } },
    )

    /** The shapes the objects take, for an error the model or a developer reads. */
    val SHAPES: List<String> = listOf(
        """{"last": n, "unit": "day|week|month|year"}""",
        """{"month": 1-12, "year": yyyy}""",
        """{"quarter": 1-4, "year": yyyy}""",
        """{"year": yyyy}""",
        """{"fy": yyyy}""",
        """{"from": "yyyy-mm-dd", "to": "yyyy-mm-dd"}""",
    )

    private const val LAST = "last"
    private const val UNIT = "unit"
    private const val MONTH = "month"
    private const val YEAR = "year"
    private const val QUARTER = "quarter"
    private const val FY = "fy"
    private const val FROM = "from"
    private const val TO = "to"
    private const val MONTHS = 12
    private const val QUARTERS = 4
}
