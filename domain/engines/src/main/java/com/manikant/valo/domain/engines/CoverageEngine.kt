package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate

/** Money that went into cash, UPI Lite or a wallet and isn't accounted for yet. */
data class UnexplainedOutflow(
    /** The cash, UPI Lite or wallet instrument; [CoverageEngine.CASH] when the ledger has no cash instrument. */
    val instrumentId: String,
    val type: InstrumentType,
    /** Put in during the range: ATM withdrawals, top-ups, refunds to it. */
    val loaded: Money,
    /** Spends from it that a message, statement or the user logged. */
    val logged: Money,
    /** Closing minus opening balance, when both are known; otherwise `null` and assumed zero. */
    val balanceChange: Money?,
    /** loaded − logged − balance change: spent, but nobody said on what. */
    val unexplained: Money,
    /** Loads and spends in another currency with no known rate: left out of the amounts above. */
    val unconverted: List<String> = emptyList(),
) {
    /** Exact when the balance at both ends of the range is known; otherwise an estimate. */
    val exact: Boolean get() = balanceChange != null
}

/** How much of the range's spending is accounted for. */
data class CoverageReport(
    val range: DateRange,
    /** The *Spent* total. */
    val spent: Money,
    val unexplained: Money,
    val outflows: List<UnexplainedOutflow>,
    /** Spending with no exchange rate, per currency in its own currency: left out of [spent]. */
    val notConverted: List<Money> = emptyList(),
    /** Spends and refunds that went into [spent]. */
    val countedSpends: Int = 0,
    /** Spends (not refunds) with no exchange rate, left out of [spent]. */
    val unconvertedSpends: Int = 0,
) {
    /**
     * spent ÷ (spent + unexplained + spending with no rate), rounded down; 100 when there's
     * nothing to explain and nothing was left out.
     *
     * Spending with no exchange rate is not accounted for in the home currency. Its value there
     * isn't known, so each such spend weighs as much as the average spend that was converted;
     * with none converted, nothing is accounted for (0). Either way the meter never reads 100
     * while amounts are left out.
     */
    val percent: Int
        get() {
            if (unconvertedSpends > 0 && (countedSpends == 0 || spent.minor <= 0L)) return 0
            val leftOut = if (unconvertedSpends == 0) 0L else spent.minor * unconvertedSpends / countedSpends
            val gap = maxOf(unexplained.minor, 0L) + leftOut
            val whole = spent.minor + gap
            return if (whole <= 0L || gap == 0L) PERCENT else (spent.minor.coerceAtLeast(0L) * PERCENT / whole).toInt()
        }

    /** Every outflow's balance at both ends was known. */
    val exact: Boolean get() = outflows.all { it.exact }

    /** No spending was left out for want of an exchange rate. */
    val converted: Boolean get() = unconvertedSpends == 0 && notConverted.isEmpty()

    private companion object {
        const val PERCENT = 100
    }
}

/**
 * The coverage meter (PROJECT §6: gaps are shown, never filled). Spends from cash, UPI Lite and
 * wallets often reach no message, so the money put into them is followed instead:
 *
 * unexplained = opening balance + loaded − logged spends − closing balance
 *
 * - **Loaded:** credits to the instrument (top-ups, refunds), plus ATM withdrawals and top-ups
 *   seen only from the paying account: an ATM withdrawal fills cash, a top-up fills the UPI Lite
 *   or wallet that account funds.
 * - **Balances** at the range's ends come from [BalanceAnchor]s dated the range's first day and
 *   the day after it (a balance message, the user counting their cash). Without both, the
 *   balance is assumed unchanged and the result is an estimate ([UnexplainedOutflow.exact]).
 *
 * Unexplained money never enters *Spent* or *Cash flow*; it lowers the coverage percentage.
 *
 * Amounts are in the ledger's home currency, each converted at its own day's rate; one with no
 * known rate is left out and listed ([UnexplainedOutflow.unconverted]), and a balance with no
 * known rate counts as not known. Spending with no known rate is not accounted for either: it
 * lowers the percentage too ([CoverageReport.percent]) and is listed in its own currency
 * ([CoverageReport.notConverted]).
 */
class CoverageEngine(private val snapshot: LedgerSnapshot) {

    private val spend = SpendEngine(snapshot)

    fun coverage(range: DateRange, balances: List<BalanceAnchor> = emptyList()): CoverageReport {
        val inRange = snapshot.within(range)
        val loads = inRange.mapNotNull { txn -> loadTarget(txn)?.let { it to txn } }
        val outflows = gapInstruments().map { (id, type) ->
            val loaded = snapshot.sumInHome(loads.filter { it.first == id }.map { it.second })
            val logged = snapshot.sumInHome(
                inRange.filter { it.instrumentId == id && it.direction == Direction.DEBIT && it.kind !in NEVER_MOVES },
            )
            val opening = balanceOn(balances, id, range.start)
            val closing = balanceOn(balances, id, range.dayAfter)
            val change = if (opening != null && closing != null) closing - opening else null
            UnexplainedOutflow(
                instrumentId = id,
                type = type,
                loaded = loaded.total,
                logged = logged.total,
                balanceChange = change,
                unexplained = loaded.total - logged.total - (change ?: snapshot.zero()),
                unconverted = loaded.unconvertedIds + logged.unconvertedIds,
            )
        }
        val spent = spend.spent(range)
        val leftOut = spent.unconverted.toSet()
        return CoverageReport(
            range = range,
            spent = spent.total,
            unexplained = snapshot.total(outflows.map { it.unexplained }),
            outflows = outflows,
            notConverted = spent.notConverted,
            countedSpends = spent.transactionCount,
            unconvertedSpends = inRange.count { it.id in leftOut && it.direction == Direction.DEBIT },
        )
    }

    /** [id]'s balance anchored on [day], in the home currency; `null` when none is, or it has no known rate. */
    private fun balanceOn(balances: List<BalanceAnchor>, id: String, day: LocalDate): Money? =
        balances.firstOrNull { it.instrumentId == id && it.date == day }?.let { snapshot.toHome(it.balance, it.date) }

    /** Cash, UPI Lite and wallets, plus cash itself when the ledger never named it but money was withdrawn. */
    private fun gapInstruments(): List<Pair<String, InstrumentType>> {
        val known = snapshot.instruments.filter { it.type in LedgerSnapshot.GAP_TYPES }.map { it.id to it.type }
        val cash = known.firstOrNull { it.second == InstrumentType.CASH }
        return if (cash != null) known else known + (CASH to InstrumentType.CASH)
    }

    /** The cash, UPI Lite or wallet instrument [txn] puts money into, if it does. */
    private fun loadTarget(txn: Transaction): String? {
        val type = snapshot.typeOf(txn)
        return when {
            txn.kind in NEVER_MOVES -> null

            type in LedgerSnapshot.GAP_TYPES -> txn.instrumentId.takeIf { txn.direction == Direction.CREDIT }

            txn.direction != Direction.DEBIT || txn.id in snapshot.paired -> null

            txn.kind == TxnKind.ATM_WITHDRAWAL ->
                snapshot.instruments.firstOrNull { it.type == InstrumentType.CASH }?.id ?: CASH

            txn.kind == TxnKind.TOPUP -> toppedUp(txn)

            else -> null
        }
    }

    /**
     * The UPI Lite or wallet a top-up seen only from the paying account loaded: the only one that
     * account funds (or the only one there is), else the one the payee names: `upilite@paykite`
     * names UPI Lite, `addmoney@pocketly` the wallet whose issuer is Pocketly, or `PCKTLY` as its
     * SMS sender code abbreviates it.
     */
    private fun toppedUp(txn: Transaction): String? {
        val all = snapshot.instruments.filter { it.type in TOPPED_UP }
        val candidates = all.filter { it.fundedBy == txn.instrumentId }.ifEmpty { all }
        val payee = txn.counterparty.orEmpty().lowercase()
        val words = payee.split(NON_ALPHANUMERIC).filter { it.isNotEmpty() }
        val named = candidates.filter { instrument ->
            val issuer = instrument.issuer?.lowercase()?.filter { it.isLetterOrDigit() }.orEmpty()
            val namesIssuer = issuer.isNotEmpty() && words.any { it == issuer || abbreviates(issuer, it) }
            namesIssuer || (instrument.type == InstrumentType.UPI_LITE && LITE in payee.filter { it.isLetterOrDigit() })
        }
        return (candidates.singleOrNull() ?: named.singleOrNull())?.id
    }

    /** SMS sender codes drop letters but keep the first and the order: `pcktly` abbreviates `pocketly`. */
    private fun abbreviates(code: String, name: String): Boolean {
        if (code.first() != name.first()) return false
        var next = 0
        name.forEach { if (next < code.length && it == code[next]) next++ }
        return next == code.length
    }

    companion object {
        /** Cash, when the ledger has no cash instrument of its own yet. */
        const val CASH = "cash"

        private const val LITE = "upilite"
        private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")
        private val TOPPED_UP = setOf(InstrumentType.UPI_LITE, InstrumentType.WALLET)
        private val NEVER_MOVES = setOf(TxnKind.FAILED, TxnKind.REVERSAL)
    }
}
