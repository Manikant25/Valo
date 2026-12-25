package com.manikant.valo.domain.review

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.SpentView
import com.manikant.valo.domain.ledger.merchant.Categories
import com.manikant.valo.domain.tools.ToolLedger

/** What every rule reads for one review: the ledger, the month and the one before, and their Spent views. */
internal class ReviewContext(
    val ledger: ToolLedger,
    val contributions: List<GoalContribution>,
    val text: ReviewText,
    val month: DateRange,
    val previous: DateRange,
    val name: String,
    val previousName: String,
    val spent: SpentView,
    val before: SpentView,
) {
    val snapshot: LedgerSnapshot get() = ledger.snapshot
    val home: Currency get() = ledger.snapshot.homeCurrency

    /** The month before had spending to compare with. */
    val comparable: Boolean get() = before.transactionCount > 0 && before.total.minor > 0L

    /** A merchant or payee by the name the user knows, else as printed. */
    fun payeeName(id: String?, printed: String?): String? = id?.let(ledger.names::get) ?: printed

    companion object {
        /** A category's name as a heading or a sentence's first word writes it: "Food delivery". */
        fun label(id: String): String = Categories.name(id).replaceFirstChar { it.uppercaseChar() }

        /** A category's name inside a sentence: "food delivery". */
        fun inline(id: String): String = Categories.name(id)
    }
}
