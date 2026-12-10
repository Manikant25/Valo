package com.manikant.valo.domain.ingest

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/** What a message that moves no money still tells the ledger, read by a template. */
sealed interface MessageNotice {

    /**
     * A card statement was generated: the ledger turns it into a
     * [com.manikant.valo.core.model.CardCycle] that bill payments are matched to.
     */
    data class CardStatement(
        val cardLast4: String,
        /** The day the message arrived: banks send it on the statement date. */
        val statementDate: LocalDate,
        val totalDue: Money,
        val minDue: Money,
        val dueDate: LocalDate,
    ) : MessageNotice

    /** An AutoPay pre-debit notice: [amount] will be debited on [debitOn]. Not a transaction until it happens. */
    data class UpcomingMandateDebit(
        val amount: Money,
        val accountLast4: String,
        val payee: String,
        val debitOn: LocalDate,
        val mandateRef: String,
    ) : MessageNotice
}
