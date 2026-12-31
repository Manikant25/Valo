package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.RangeSpec
import kotlinx.serialization.json.JsonPrimitive

/** What [PeriodCheck] found about an answer and the results it was built from. */
sealed interface PeriodVerdict {
    /** The results cover what the question asked, and the answer names no other period. */
    data object Fine : PeriodVerdict

    /**
     * No result covers [asked] ("last 6 months (27 Jun – 26 Dec)"); [used] are the periods the
     * results do cover, as they wrote them. Showing the answer as it is would relabel a figure.
     */
    data class NotCovered(val asked: String, val used: List<String>) : PeriodVerdict

    /** The results cover [asked], but the answer only names other periods ("in the last 30 days"). */
    data class Mislabelled(val asked: String, val named: List<String>) : PeriodVerdict

    /**
     * A `query_money` result's figures the answer leaves out or words differently ([missing], as
     * the result names them), and [sentence], the figures said plainly for when asking again
     * didn't help: an average answered with the total, the top five with one.
     */
    data class MissingFigures(val missing: List<String>, val sentence: String) : PeriodVerdict
}

/**
 * The no-silent-substitution check (#270): before an answer is shown, the periods its results
 * ran for are compared with the periods the question asked ([QuestionPeriod]). The tool loop
 * asks the model once more on a mismatch, and otherwise says plainly what it could look at.
 *
 * A question answered only by tools that take no range (what's owed, subscriptions) isn't a
 * period question for them, and a result that is `unavailable` (records start later, no payday
 * yet) gives its own message: both pass. So does an answer with no tool for this or last month,
 * which the snapshot holds.
 */
class PeriodCheck(ledger: ToolLedger) {

    private val scope = ToolScope(ledger)
    private val parser = PeriodParser(ledger.today, ledger.financialYearStart)

    fun check(period: QuestionPeriod, runs: List<ToolOutcome>, answer: String): PeriodVerdict {
        val asked = period.periods.mapNotNull { scope.resolve(it.spec) }
        val done = runs.filterIsInstance<ToolOutcome.Done>()
        val ranged = done.filter { it.call.name in LOOKS_BACK }
        val askedText = period.periods.joinToString(" and ") { it.text }
        val snapshotHasIt = period.periods.all { (it.spec as? RangeSpec.Named)?.range in SNAPSHOT_RANGES }
        val periodVerdict = when {
            asked.isEmpty() || done.any { "unavailable" in it.json } -> PeriodVerdict.Fine
            ranged.isEmpty() && (done.isNotEmpty() || snapshotHasIt) -> PeriodVerdict.Fine
            ranged.isEmpty() -> PeriodVerdict.NotCovered(askedText, emptyList())
            else -> covered(ranged, asked, askedText, answer)
        }
        return if (periodVerdict == PeriodVerdict.Fine) QueryFigures.check(done, answer) else periodVerdict
    }

    private fun covered(
        ranged: List<ToolOutcome.Done>,
        asked: List<DateRange>,
        askedText: String,
        answer: String,
    ): PeriodVerdict {
        val used = ranged.flatMap { run -> RANGE_ARGS.mapNotNull { arg -> RangeWire.parse(run.call.args[arg]) } }
            .mapNotNull { scope.resolve(it) }
        return if (used.containsAll(asked)) {
            mislabelled(answer, asked + used, askedText)
        } else {
            val usedText = ranged.flatMap { run ->
                PERIOD_KEYS.mapNotNull { (run.json[it] as? JsonPrimitive)?.content }
            }
            PeriodVerdict.NotCovered(askedText, usedText.distinct())
        }
    }

    /**
     * Whether [answer] names periods, none of them one the results cover: "you spent ₹X in the
     * last 30 days" over a result for six months. Days and from-to ranges in the answer are dates
     * a result wrote, and aren't read here; nor is an answer that also names a covered period
     * beside another ("₹X this month, ₹Y more than last month").
     */
    private fun mislabelled(answer: String, covered: List<DateRange>, askedText: String): PeriodVerdict {
        val named = parser.parse(answer).periods.filter { it.spec !is RangeSpec.Custom }
        val days = named.mapNotNull { parser.looked(it.spec) }
        // Months that together span a covered range are a breakdown of it ("Oct 2026 | Nov 2026 |
        // Dec 2026" in a table of the last three months), not another period.
        return if (days.isNotEmpty() && days.none { it in covered } && !breakdown(days, covered)) {
            PeriodVerdict.Mislabelled(askedText, named.map { it.phrase })
        } else {
            PeriodVerdict.Fine
        }
    }

    /**
     * What a result said about the ledger's first record (`records_from`), when an answer over
     * a range that starts earlier must say it covers only part of it.
     */
    fun recordsFrom(runs: List<ToolOutcome>): String? = runs.filterIsInstance<ToolOutcome.Done>()
        .firstNotNullOfOrNull { (it.json["records_from"] as? JsonPrimitive)?.content }

    /**
     * What an answer must say about where the records start, when its results' range starts or
     * ends before them: a range wholly before the records has the result's own message ("Your
     * records start on 2 Jan, so there is nothing to look at for 1 Mar 2025 – 31 Mar 2025"); one
     * that starts before them covers only part of the period.
     */
    fun recordsNote(runs: List<ToolOutcome>): String? {
        val done = runs.filterIsInstance<ToolOutcome.Done>()
        val before = done.firstOrNull { (it.json["unavailable"] as? JsonPrimitive)?.content == BEFORE_RECORDS }
        return (before?.json?.get("message") as? JsonPrimitive)?.content
            ?: recordsFrom(runs)?.let { "Your records start on $it, so this covers only part of that period." }
    }

    /**
     * Whether [parts] are a breakdown of a covered range: two or more, each overlapping it, one
     * after another with no gap between them (months with nothing in them aren't rows, so they
     * needn't reach its ends). One smaller period alone ("the last 30 days" for two months) is a
     * relabel, not a breakdown.
     */
    private fun breakdown(parts: List<DateRange>, covered: List<DateRange>): Boolean = parts.size > 1 &&
        covered.any { range -> parts.all { it.start <= range.endInclusive && it.endInclusive >= range.start } } &&
        parts.sortedBy { it.start }.zipWithNext().all { (before, after) -> after.start <= before.dayAfter }

    private companion object {
        /** The snapshot's spend lines (MoneySnapshot). */
        val SNAPSHOT_RANGES = setOf(NamedRange.THIS_MONTH, NamedRange.LAST_MONTH)
        const val BEFORE_RECORDS = "before_records"
        val PERIOD_KEYS = listOf("period", "period_a", "period_b")
    }
}
