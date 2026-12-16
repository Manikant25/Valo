package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.time.Duration.Companion.minutes

/** Why a charge stands out. */
enum class AnomalyType {
    /** Much larger than what the user usually spends, and than they ever spent there. */
    LARGE_CHARGE,

    /** The first payment ever to a merchant. */
    NEW_MERCHANT,

    /** The same amount to the same payee from the same money, minutes after another charge. */
    POSSIBLE_DUPLICATE,
}

/** One charge that stands out. */
data class Anomaly(
    val type: AnomalyType,
    val transactionId: String,
    val date: LocalDate,
    val instrumentId: String,
    val payeeId: String?,
    val payeeName: String?,
    val amount: Money,
    /**
     * For a large charge: the user's usual larger spend it was compared with (the 90th
     * percentile), in the home currency.
     */
    val typical: Money? = null,
    /** For a possible duplicate: the earlier charge it repeats. */
    val duplicateOf: String? = null,
)

/** Anomalies among the charges in [range], by date. */
data class AnomaliesView(val range: DateRange, val items: List<Anomaly>)

/**
 * Charges worth a second look (APP_SPEC A-03 "possible duplicates", Home "Needs you"). Only
 * purchases (debits) are checked: EMIs, fees and moves between own instruments never are.
 *
 * - **Large charge:** at least [LARGE_MULTIPLE] times the 90th percentile of the user's purchases
 *   in the [BASELINE_DAYS] days before it (with at least [MIN_BASELINE] of them, else nothing is
 *   "usual" yet), more than twice the largest earlier charge from the same payee, and not part of
 *   a recurring series (school fees are large but expected).
 * - **New merchant:** the first debit ever to a merchant the ledger names (a merchant id; people
 *   paid by UPI are left out), once the ledger has [MIN_HISTORY_DAYS] days of history before it,
 *   so the first weeks don't flag everything.
 * - **Possible duplicate:** a purchase with the same amount, payee and money (the same instrument
 *   or one funded by it) as another within [DUPLICATE_WINDOW_MINUTES] minutes, neither refunded.
 *   Duplicate messages for one payment are merged by the ledger before this, and a payment
 *   retried after a failure isn't flagged: the failed debit isn't a purchase.
 */
class AnomalyEngine(private val snapshot: LedgerSnapshot) {

    fun anomalies(range: DateRange): AnomaliesView {
        val purchases = snapshot.transactions.filter { it.direction == Direction.DEBIT && it.kind == TxnKind.PURCHASE }
        val inRange = purchases.filter { snapshot.dateOf(it) in range }
        val refunded = snapshot.links.filter { it.linkType == LinkType.REFUND_OF }.map { it.toId }.toSet()
        val recurring = RecurringEngine(snapshot).recurring(range.endInclusive).series
            .flatMap { it.transactionIds }.toSet()
        val items = inRange.filter { it.id !in recurring }.mapNotNull { large(it, purchases) } +
            inRange.mapNotNull(::newMerchant) +
            inRange.mapNotNull { duplicate(it, purchases, refunded) }
        return AnomaliesView(range, items.sortedWith(compareBy({ it.date }, { it.type }, { it.transactionId })))
    }

    /** Compared in the home currency, each purchase at its day's rate; one with no known rate is never large. */
    private fun large(txn: Transaction, purchases: List<Transaction>): Anomaly? {
        val day = snapshot.dateOf(txn)
        val since = day.minus(BASELINE_DAYS, DateTimeUnit.DAY)
        val amount = snapshot.homeAmountOf(txn)
        val baseline = purchases.filter { snapshot.dateOf(it).let { date -> date >= since && date < day } }
            .mapNotNull { snapshot.homeAmountOf(it) }.sorted()
        if (amount == null || baseline.size < MIN_BASELINE) return null
        val typical = baseline[baseline.size * PERCENTILE / PERCENT]
        val payee = Payees.key(txn)
        val payeeMax = purchases.filter { it.occurredAt < txn.occurredAt && payee != null && Payees.key(it) == payee }
            .mapNotNull { snapshot.homeAmountOf(it) }.maxOrNull()
        val large = amount >= typical * LARGE_MULTIPLE && (payeeMax == null || amount > payeeMax * 2)
        return if (large) anomaly(AnomalyType.LARGE_CHARGE, txn, typical = typical) else null
    }

    private fun newMerchant(txn: Transaction): Anomaly? {
        val merchant = txn.merchantId ?: return null
        val first = snapshot.transactions.first()
        val enoughHistory = snapshot.dateOf(first) <= snapshot.dateOf(txn).minus(MIN_HISTORY_DAYS, DateTimeUnit.DAY)
        val seenBefore = snapshot.transactions.any {
            it.direction == Direction.DEBIT && it.merchantId == merchant && it.occurredAt < txn.occurredAt
        }
        return if (enoughHistory && !seenBefore) anomaly(AnomalyType.NEW_MERCHANT, txn) else null
    }

    private fun duplicate(txn: Transaction, purchases: List<Transaction>, refunded: Set<String>): Anomaly? {
        val payee = Payees.key(txn)
        if (payee == null || txn.id in refunded) return null
        val earlier = purchases.subList(0, purchases.indexOf(txn)).lastOrNull {
            it.id !in refunded && txn.occurredAt - it.occurredAt <= DUPLICATE_WINDOW_MINUTES.minutes &&
                it.amount == txn.amount && Payees.key(it) == payee && root(it.instrumentId) == root(txn.instrumentId)
        }
        return earlier?.let { anomaly(AnomalyType.POSSIBLE_DUPLICATE, txn, duplicateOf = it.id) }
    }

    /** The account or card a debit card or UPI handle draws on, or the instrument itself. */
    private fun root(id: String): String {
        var current = id
        repeat(MAX_FUNDING_DEPTH) { current = snapshot.instrument(current)?.fundedBy ?: return current }
        return current
    }

    private fun anomaly(type: AnomalyType, txn: Transaction, typical: Money? = null, duplicateOf: String? = null) =
        Anomaly(
            type = type,
            transactionId = txn.id,
            date = snapshot.dateOf(txn),
            instrumentId = txn.instrumentId,
            payeeId = Payees.key(txn),
            payeeName = Payees.name(txn),
            amount = txn.amount,
            typical = typical,
            duplicateOf = duplicateOf,
        )

    companion object {
        const val LARGE_MULTIPLE = 3
        const val BASELINE_DAYS = 90
        const val MIN_BASELINE = 20
        const val MIN_HISTORY_DAYS = 30
        const val DUPLICATE_WINDOW_MINUTES = 10

        private const val PERCENTILE = 90
        private const val PERCENT = 100
        private const val MAX_FUNDING_DEPTH = 4
    }
}
