package com.manikant.valo.domain.tools

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/** `direction`: money going out (the Spent view), coming in (income and interest), or both (with the net). */
enum class QueryDirection(val wire: String) {
    OUT("out"),
    IN("in"),
    BOTH("both"),
    ;

    companion object {
        fun fromWire(wire: String?): QueryDirection? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * `metric`: what one figure the result leads with. [SUM] is the total; [COUNT], [MEDIAN], [MIN]
 * and [MAX] read single transactions; [AVG] is per transaction, or per day, week or month with
 * `per`; [SHARE] is the filtered total as a percentage of all spending in the range.
 */
enum class QueryMetric(val wire: String) {
    SUM("sum"),
    COUNT("count"),
    AVG("avg"),
    MEDIAN("median"),
    MIN("min"),
    MAX("max"),
    SHARE("share"),
    ;

    companion object {
        fun fromWire(wire: String?): QueryMetric? = entries.firstOrNull { it.wire == wire }
    }
}

/** `per`: an average per day, week or month of the range (weeks of 7 days, months of 30.44). */
enum class QueryPer(val wire: String, val days: Double, val label: String) {
    DAY("day", 1.0, "per day"),
    WEEK("week", DAYS_PER_WEEK, "per week"),
    MONTH("month", DAYS_PER_MONTH, "per month"),
    ;

    companion object {
        fun fromWire(wire: String?): QueryPer? = entries.firstOrNull { it.wire == wire }
    }
}

/** The average month's length, as `per: month` divides by it. */
internal const val DAYS_PER_MONTH = 30.44

/** A week's length, as `per: week` divides by it. */
internal const val DAYS_PER_WEEK = 7.0

/** `group_by` for `query_money`: the totals' groups, with calendar months, Monday weeks and weekdays. */
enum class QueryGroup(val wire: String) {
    CATEGORY("category"),
    MERCHANT("merchant"),
    INSTRUMENT("instrument"),
    CHANNEL("channel"),
    CURRENCY("currency"),
    MONTH("month"),
    WEEK("week"),
    WEEKDAY("weekday"),

    /** The question's own terms, side by side: "food vs shopping". */
    TERM("term"),
    ;

    companion object {
        fun fromWire(wire: String?): QueryGroup? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * `kind`: transactions of one kind, whatever the Spent view counts: what came in as income or
 * interest, refunds, failed payments, fees and interest charged, moves between the user's own
 * accounts, cash withdrawn, EMIs.
 */
enum class QueryKind(val wire: String, val kinds: Set<TxnKind>, val direction: Direction) {
    INCOME("income", setOf(TxnKind.INCOME), Direction.CREDIT),
    INTEREST("interest", setOf(TxnKind.INTEREST), Direction.CREDIT),
    REFUND("refund", setOf(TxnKind.REFUND), Direction.CREDIT),
    FAILED("failed", setOf(TxnKind.FAILED), Direction.DEBIT),
    FEE("fee", setOf(TxnKind.FEE, TxnKind.INTEREST), Direction.DEBIT),
    TRANSFER("transfer", setOf(TxnKind.INTERNAL_TRANSFER), Direction.DEBIT),

    /** Money put into investments (#294): funds, shares, deposits, pension schemes. */
    INVESTMENT("investment", setOf(TxnKind.INVESTMENT), Direction.DEBIT),
    CASH("cash", setOf(TxnKind.ATM_WITHDRAWAL), Direction.DEBIT),
    EMI("emi", setOf(TxnKind.EMI), Direction.DEBIT),
    ;

    companion object {
        fun fromWire(wire: String?): QueryKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** `sort`: the rows or groups, largest or smallest amount first, or latest first. */
enum class QuerySort(val wire: String) {
    LARGEST("largest"),
    SMALLEST("smallest"),
    LATEST("latest"),
    ;

    companion object {
        fun fromWire(wire: String?): QuerySort? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * `vs`: the figure beside a baseline. [USUAL] is the average month of the three full months
 * before this one; [PREVIOUS] is the same number of days just before the range.
 */
enum class QueryVs(val wire: String) {
    USUAL("usual"),
    PREVIOUS("previous"),
    ;

    companion object {
        fun fromWire(wire: String?): QueryVs? = entries.firstOrNull { it.wire == wire }
    }
}
