package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.InstrumentType
import kotlinx.datetime.LocalDate

/** What a due is. */
enum class DueKind {
    CARD_BILL,
    BNPL_BILL,
    EMI,
    SUBSCRIPTION,

    /** Any other regular payment: utilities, rent, a mobile plan, school fees. */
    BILL,
}

/** Where a due stands. */
enum class DueStatus {
    /** A bill with nothing paid yet. */
    UNPAID,

    /** A bill with something paid, but less than the total. */
    PARTLY_PAID,

    /** A bill paid in full: listed for the calendar, owing nothing. */
    PAID,

    /** A recurring payment expected on its usual date. */
    EXPECTED,
}

/** One upcoming (or overdue) payment. */
data class Due(
    val kind: DueKind,
    val date: LocalDate,
    /** The card or BNPL account billed, or the instrument the recurring payment comes from. */
    val instrumentId: String,
    /** The card's label, or the payee's name. */
    val label: String,
    /** The recurring payment's payee; `null` for card and BNPL bills. */
    val payeeId: String?,
    /** Still to pay, in the bill's own currency: the total minus what was paid, or the expected amount. */
    val amount: Money,
    /** The bill's total and minimum due and what was paid so far; `null` for recurring payments. */
    val totalDue: Money?,
    val minDue: Money?,
    val paid: Money?,
    val status: DueStatus,
    /** The amount is a guess: a recurring payment whose amount varies (median of the last three). */
    val estimated: Boolean,
    /** The due date is before the as-of day and something is still unpaid. */
    val overdue: Boolean,
    /**
     * Paid from money the user holds (a bank account, UPI Lite, wallet or cash). A subscription
     * charged to a card isn't: it joins the card's next bill.
     */
    val fromMoneyHeld: Boolean,
    /** [amount] in the ledger's home currency at the as-of day's rate; `null` when no rate is known. */
    val homeAmount: Money? = amount,
)

/** Dues in [range] as seen on [asOf], in date order. */
data class DuesView(
    val range: DateRange,
    val asOf: LocalDate,
    val dues: List<Due>,
    /** Everything still to pay, in the home currency: paid bills add nothing. */
    val total: Money,
) {
    /** Dues with something still to pay. */
    val open: List<Due> get() = dues.filter { it.status != DueStatus.PAID }

    /** Dues in another currency with no known rate: left out of [total]. */
    val unconverted: List<Due> get() = dues.filter { it.homeAmount == null }
}

/**
 * *Upcoming dues* (PROJECT §7 `get_upcoming_dues`, APP_SPEC P-05):
 *
 * - **Card and BNPL bills** come from their [CardCycle]s: every cycle due in the range, paid or
 *   not, with its total and minimum due and what was paid so far. Still to pay = total − paid
 *   (the minimum due when the total isn't known; never below zero). The latest cycle of a card
 *   that fell due before the as-of day and is still unpaid is listed too, as overdue. A cycle
 *   without a total or minimum due has no amount to show and is left out. Spending not yet billed
 *   is not a due: it shows in *Owed* until a statement bills it.
 * - **EMIs, mandates, subscriptions and bills** come from [RecurringEngine]: each active series'
 *   expected dates in the range (several for a weekly one), at its expected amount. A series
 *   whose amount varies is marked estimated. A date already past by the as-of day is overdue.
 *
 * Dues are sorted by date, then kind, then label. Nothing is guessed: no cycle and no series
 * means no due. A due keeps its own currency; [DuesView.total] converts each at the as-of day's
 * rate and leaves out (and lists) one with no known rate.
 */
class DuesEngine(private val snapshot: LedgerSnapshot) {

    /** Dues in [range], with recurring payments found as of [asOf] (by default the range's first day). */
    fun upcoming(range: DateRange, asOf: LocalDate = range.start): DuesView {
        val bills = snapshot.cycles.filter { snapshot.isLiability(it.instrumentId) && it.statementDate <= asOf }
        val inRange = bills.filter { it.dueDate in range }
        val overdue = bills.groupBy { it.instrumentId }.values.mapNotNull { cycles ->
            cycles.maxBy { it.dueDate }.takeIf { it.dueDate < asOf && it.dueDate < range.start && hasLeft(it) }
        }
        val cardDues = (inRange + overdue).mapNotNull { bill(it, asOf) }
        val recurring = RecurringEngine(snapshot).recurring(asOf).active.flatMap { expected(it, range, asOf) }
        val dues = (cardDues + recurring).sortedWith(compareBy({ it.date }, { it.kind }, { it.label }))
        return DuesView(range, asOf, dues, snapshot.total(dues.mapNotNull { it.homeAmount }))
    }

    private fun bill(cycle: CardCycle, asOf: LocalDate): Due? {
        val owed = cycle.totalDue ?: cycle.minDue ?: return null
        val left = maxOf(owed - cycle.paid, Money.zero(owed.currency))
        val instrument = snapshot.instrument(cycle.instrumentId)
        return Due(
            kind = if (instrument?.type == InstrumentType.BNPL) DueKind.BNPL_BILL else DueKind.CARD_BILL,
            date = cycle.dueDate,
            instrumentId = cycle.instrumentId,
            label = instrument?.label ?: cycle.instrumentId,
            payeeId = null,
            amount = left,
            totalDue = cycle.totalDue,
            minDue = cycle.minDue,
            paid = cycle.paid,
            status = when {
                left.isZero -> DueStatus.PAID
                cycle.paid.isZero -> DueStatus.UNPAID
                else -> DueStatus.PARTLY_PAID
            },
            estimated = false,
            overdue = cycle.dueDate < asOf && !left.isZero,
            fromMoneyHeld = true,
            homeAmount = snapshot.toHome(left, asOf),
        )
    }

    private fun hasLeft(cycle: CardCycle): Boolean = (cycle.totalDue ?: cycle.minDue)?.let { it > cycle.paid } == true

    /** The series' expected dates in [range]: its next date, then every cadence step after it. */
    private fun expected(series: RecurringSeries, range: DateRange, asOf: LocalDate): List<Due> =
        generateSequence(series.nextExpected) { series.cadence.next(it) }
            .takeWhile { it <= range.endInclusive }
            .filter { it >= range.start }
            .map { date ->
                Due(
                    kind = when (series.kind) {
                        RecurringKind.EMI -> DueKind.EMI
                        RecurringKind.SUBSCRIPTION -> DueKind.SUBSCRIPTION
                        RecurringKind.BILL -> DueKind.BILL
                    },
                    date = date,
                    instrumentId = series.instrumentId,
                    label = series.payeeName,
                    payeeId = series.payeeId,
                    amount = series.expectedAmount,
                    totalDue = null,
                    minDue = null,
                    paid = null,
                    status = DueStatus.EXPECTED,
                    estimated = !series.fixedPrice,
                    overdue = date < asOf,
                    fromMoneyHeld = snapshot.holdsMoney(series.instrumentId),
                    homeAmount = snapshot.toHome(series.expectedAmount, asOf),
                )
            }.toList()
}
