package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.fixture.FixtureTruth
import com.manikant.valo.core.data.fixture.TruthInstrument
import com.manikant.valo.core.data.fixture.TruthMonth
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.CashFlowView
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.CoverageReport
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.OwedEngine
import com.manikant.valo.domain.engines.OwedView
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.engines.SpentView
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.toLocalDateTime

/** The engines' views of one month, and for a generator persona how they compare with its truth. */
data class MonthReport(
    val month: YearMonth,
    val spent: SpentView,
    val cashFlow: CashFlowView,
    val owed: OwedView,
    val coverage: CoverageReport,
    /** Each total next to the persona's `totals.json`; empty for real capture. */
    val checks: List<TotalCheck>,
    /**
     * `true` when the coverage meter used the persona's cash, UPI Lite and wallet balances at the
     * month's start and end, standing in for the cash count and balance messages the user would give.
     */
    val usesFixtureBalances: Boolean,
    /**
     * `true` for a persona's month that isn't over yet where it was cut (the device's today), or
     * whose statements aren't all out: its totals aren't checked ([TruthMonth.complete]).
     */
    val truthPending: Boolean = false,
)

enum class TotalKind { SPENT, SPENT_BY_CATEGORY, CASH_IN, CASH_OUT, CASH_NET, OWED, OWED_BY_INSTRUMENT, UNEXPLAINED }

/**
 * One number and its expected value.
 *
 * @property key the category id for [TotalKind.SPENT_BY_CATEGORY]; the ledger's instrument id for
 *   [TotalKind.OWED_BY_INSTRUMENT], or `truth:<generator id>` when the ledger never found that instrument.
 */
data class TotalCheck(val kind: TotalKind, val key: String?, val actual: Money, val expected: Money) {
    val matches: Boolean get() = actual == expected
}

/** Months with data: the persona's months, else every month the ledger has a transaction in. */
fun PipelineState.months(zone: TimeZone = ledger.zone): List<YearMonth> = fixture?.months?.map { it.month }
    ?: ledger.transactions.map { txn ->
        txn.occurredAt.toLocalDateTime(zone).date.let { YearMonth(it.year, it.month) }
    }.distinct().sorted()

/** The engines' views of [month] over the current ledger. */
fun PipelineState.monthReport(month: YearMonth): MonthReport {
    val range = DateRange(month.firstDay, month.lastDay)
    val snapshot = ledger.snapshot
    val truth = fixture
    val truthMonth = truth?.months?.firstOrNull { it.month == month }
    val ids = truth?.let { InstrumentMap(it.instruments, snapshot) }
    val gapAnchors = if (truthMonth != null && ids != null) {
        gapAnchors(truthMonth, range, ids).filter { truth.today == null || it.date <= truth.today }
    } else {
        emptyList()
    }
    val spent = SpendEngine(snapshot).spent(range)
    val cashFlow = SpendEngine(snapshot).cashFlow(range)
    val owed = OwedEngine(snapshot).owed(range, owedAnchors)
    val coverage = CoverageEngine(snapshot).coverage(range, gapAnchors)
    val checks = if (truthMonth != null && truthMonth.complete && ids != null) {
        checks(truthMonth, spent, cashFlow, owed, coverage, ids)
    } else {
        emptyList()
    }
    return MonthReport(
        month,
        spent,
        cashFlow,
        owed,
        coverage,
        checks,
        usesFixtureBalances = gapAnchors.isNotEmpty(),
        truthPending = truthMonth?.complete == false,
    )
}

private val GAP_TYPES = LedgerSnapshot.GAP_TYPES

/**
 * A persona's cash, UPI Lite and wallet balances at the start and end of every month, standing in
 * for the cash counts and balance messages the user would give; empty for real capture.
 */
internal fun PipelineState.fixtureGapAnchors(): List<BalanceAnchor> =
    fixture?.let { fixtureGapAnchors(it, ledger.snapshot) }.orEmpty()

/** [PipelineState.fixtureGapAnchors] for persona [truth] on the ledger [snapshot]. */
internal fun fixtureGapAnchors(truth: FixtureTruth, snapshot: LedgerSnapshot): List<BalanceAnchor> {
    val ids = InstrumentMap(truth.instruments, snapshot)
    return truth.months.flatMap { month ->
        gapAnchors(month, DateRange(month.month.firstDay, month.month.lastDay), ids)
    }
        .filter { truth.today == null || it.date <= truth.today }
        .distinct()
}

/** Cash, UPI Lite and wallet balances at the start of [range] and of the day after it. */
private fun gapAnchors(month: TruthMonth, range: DateRange, ids: InstrumentMap): List<BalanceAnchor> =
    ids.truth.filter { it.type in GAP_TYPES }.flatMap { instrument ->
        val (opening, closing) = month.balances[instrument.id] ?: return@flatMap emptyList()
        val ours = ids.ours(instrument.id) ?: return@flatMap emptyList()
        listOf(BalanceAnchor(ours, range.start, opening), BalanceAnchor(ours, range.dayAfter, closing))
    }

private fun checks(
    month: TruthMonth,
    spent: SpentView,
    cashFlow: CashFlowView,
    owed: OwedView,
    coverage: CoverageReport,
    ids: InstrumentMap,
): List<TotalCheck> {
    val zero = Money.zero(spent.total.currency)
    val categories = (spent.byCategory.keys + month.spentByCategory.keys).sorted()
    val owedOurs = owed.lines.associate { it.instrumentId to it.outstanding }
    val owedExpected = month.owedByInstrument.mapKeys { (truthId, _) -> ids.ours(truthId) ?: "truth:$truthId" }
    val owedKeys = (owedOurs.keys + owedExpected.keys).sorted()
    return buildList {
        add(TotalCheck(TotalKind.SPENT, null, spent.total, month.spent))
        categories.forEach { category ->
            val actual = spent.byCategory[category] ?: zero
            add(TotalCheck(TotalKind.SPENT_BY_CATEGORY, category, actual, month.spentByCategory[category] ?: zero))
        }
        add(TotalCheck(TotalKind.CASH_IN, null, cashFlow.moneyIn, month.cashIn))
        add(TotalCheck(TotalKind.CASH_OUT, null, cashFlow.moneyOut, month.cashOut))
        add(TotalCheck(TotalKind.CASH_NET, null, cashFlow.net, month.cashNet))
        add(TotalCheck(TotalKind.OWED, null, owed.total, month.owed))
        owedKeys.forEach { key ->
            add(TotalCheck(TotalKind.OWED_BY_INSTRUMENT, key, owedOurs[key] ?: zero, owedExpected[key] ?: zero))
        }
        add(TotalCheck(TotalKind.UNEXPLAINED, null, coverage.unexplained, month.unexplained))
    }
}

/**
 * The generator's instruments and the ledger's: the same last 4 digits, else the only instrument
 * of the type without a number (UPI Lite, a wallet, BNPL). Cash the ledger never named is the
 * coverage engine's [CoverageEngine.CASH].
 */
internal class InstrumentMap(val truth: List<TruthInstrument>, private val snapshot: LedgerSnapshot) {

    fun ours(truthId: String): String? {
        val instrument = truth.firstOrNull { it.id == truthId } ?: return null
        val byNumber = instrument.last4?.let { last4 -> snapshot.instruments.firstOrNull { it.last4 == last4 } }
        val byType = snapshot.instruments.singleOrNull { it.type == instrument.type && it.last4 == null }
        val cash = CoverageEngine.CASH.takeIf { instrument.type == InstrumentType.CASH }
        return byNumber?.id ?: byType?.id ?: cash
    }
}
