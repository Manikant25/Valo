package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/** One statement cycle of a credit card or BNPL instrument, usually read from a statement-generated message. */
data class CardCycle(
    val instrumentId: String,
    val statementDate: LocalDate,
    val dueDate: LocalDate,
    val totalDue: Money?,
    val minDue: Money?,
    /** Sum of bill payments matched to this cycle so far. */
    val paid: Money,
) {
    init {
        require(dueDate >= statementDate) { "due date before statement date" }
    }
}
