package com.manikant.valo.core.common.feedback

/**
 * What a beta tester says is wrong with a number ("This number looks wrong", PLAN S6 Beta). Only
 * this kind and the number's [ReportSubject] are recorded: never the amount, merchant or message.
 *
 * [code] is the stable name written to the saved reports and the export; never rename one.
 */
enum class NumberProblem(val code: String) {
    WRONG_AMOUNT("wrong_amount"),

    /** A transaction on the wrong day. */
    WRONG_DATE("wrong_date"),
    WRONG_MERCHANT("wrong_merchant"),
    WRONG_CATEGORY("wrong_category"),
    DUPLICATE("duplicate"),
    MISSED_REFUND("missed_refund"),
    WRONG_CONVERSION("wrong_conversion"),
    MISSING_PAYMENT("missing_payment"),
    NOT_MINE("not_mine"),
    OTHER("other"),
    ;

    companion object {
        fun fromCode(code: String): NumberProblem? = entries.firstOrNull { it.code == code }
    }
}
