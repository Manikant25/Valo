package com.manikant.valo.core.data.home

import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.fixtureGapAnchors
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.CoverageReport
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.OwedEngine
import com.manikant.valo.domain.engines.OwedLine
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.engines.SpentView
import com.manikant.valo.domain.engines.TrendEngine
import com.manikant.valo.domain.engines.perCurrency
import kotlinx.datetime.LocalDate

/**
 * The snapshot Home shows on [today]: this month so far, or, when nothing happened this month
 * yet, the whole latest month that has transactions. `null` when the ledger is empty.
 */
fun PipelineState.homeSnapshot(today: LocalDate): HomeSnapshot? {
    val snapshot = ledger.snapshot
    if (snapshot.transactions.isEmpty()) return null
    val monthStart = LocalDate(today.year, today.month, 1)
    val latest = snapshot.transactions.maxOf { snapshot.dateOf(it) }
    return if (latest >= monthStart) {
        homeSnapshot(DateRange(monthStart, today), isCurrentMonth = true)
    } else {
        homeSnapshot(DateRange.month(latest.year, latest.month), isCurrentMonth = false)
    }
}

/**
 * The money map for [period], from the engines over the current ledger. Owed uses the imported
 * statements' balances; for a generator persona, cash, UPI Lite and wallet balances come from its
 * truth, standing in for the counts and balance messages the user would give (as in the monthly
 * report).
 */
fun PipelineState.homeSnapshot(period: DateRange, isCurrentMonth: Boolean = false): HomeSnapshot {
    val snapshot = ledger.snapshot
    val gapAnchors = fixtureGapAnchors()
    val coverage = CoverageEngine(snapshot).coverage(period, gapAnchors)
    val refs = InstrumentRefs(snapshot)
    return HomeSnapshot(
        period = period,
        isCurrentMonth = isCurrentMonth,
        spent = SpendEngine(snapshot).spent(period).toSummary(),
        owed = owedSummary(snapshot, period, refs),
        reallyYours = HoldingsCalculator(this, gapAnchors, refs).reallyYours(period.endInclusive, coverage),
        coverage = coverage.toSummary(refs),
        notSpent = SpendEngine(snapshot).notSpent(period).let { view ->
            NotSpentSummary(view.invested.takeUnless { it.isZero }, view.movedOut.takeUnless { it.isZero })
        },
        ownNameQuestion = ledger.ownNameQuestions.firstOrNull()?.let { OwnNameAsk(it.name, it.sent, it.payments) },
        trends = if (isCurrentMonth) TrendEngine(snapshot).trends(period.endInclusive) else null,
    )
}

private fun SpentView.toSummary() = SpentSummary(
    total = total,
    byChannel = byChannel.filterValues { !it.isZero }
        .map { (channel, amount) -> ChannelSpend(channel, amount) }
        .sortedWith(compareByDescending<ChannelSpend> { it.amount }.thenBy { it.channel.ordinal }),
    byCategory = byCategory.filterValues { !it.isZero }
        .map { (category, amount) -> CategorySpend(category, amount) }
        .sortedWith(compareByDescending<CategorySpend> { it.amount }.thenBy { it.categoryId }),
    transactionCount = transactionCount,
    notCounted = notConverted,
    notCountedCount = unconverted.size,
    earlierRefunds = earlierRefunds,
)

private fun PipelineState.owedSummary(snapshot: LedgerSnapshot, period: DateRange, refs: InstrumentRefs): OwedSummary {
    val owed = OwedEngine(snapshot).owed(period, owedAnchors)
    return OwedSummary(
        total = owed.knownTotal,
        accounts = owed.lines.map { line ->
            OwedAccount(
                instrument = refs.of(line.instrumentId, InstrumentType.CREDIT_CARD),
                outstanding = line.owed,
                bill = line.bill(asOf = period.endInclusive),
                anchored = line.anchored,
                notCounted = line.notConverted,
            )
        },
        notCounted = perCurrency(owed.lines.flatMap { it.notConverted }),
    )
}

private fun OwedLine.bill(asOf: LocalDate): Bill? {
    val cycle: CardCycle = latestCycle ?: return null
    // Without the bill's total, any matched payment counts as paying it.
    val settled = billedUnpaid?.isZero ?: !cycle.paid.isZero
    val status = when {
        settled -> BillStatus.PAID
        cycle.dueDate < asOf -> BillStatus.OVERDUE
        else -> BillStatus.DUE
    }
    return Bill(dueDate = cycle.dueDate, totalDue = cycle.totalDue, unpaid = billedUnpaid, status = status)
}

private fun CoverageReport.toSummary(refs: InstrumentRefs) = CoverageSummary(
    percent = percent,
    spent = spent,
    unexplained = unexplained,
    exact = exact,
    unexplainedItems = outflows.filter { !it.unexplained.isZero }
        .sortedByDescending { it.unexplained }
        .map {
            UnexplainedItem(
                instrument = refs.of(it.instrumentId, it.type),
                loaded = it.loaded,
                logged = it.logged,
                unexplained = it.unexplained,
                exact = it.exact,
            )
        },
    notConverted = notConverted,
)

/** Names instruments for Home; cash the ledger never named is [CoverageEngine.CASH]. */
internal class InstrumentRefs(private val snapshot: LedgerSnapshot) {
    fun of(instrumentId: String, fallbackType: InstrumentType): InstrumentRef {
        val instrument = snapshot.instrument(instrumentId)
        return InstrumentRef(
            instrumentId = instrumentId,
            type = instrument?.type ?: fallbackType,
            issuer = instrument?.issuer,
            last4 = instrument?.last4,
            label = instrument?.label,
        )
    }
}
