package com.manikant.valo.core.model

/** What kind of money container an [Instrument] is. */
enum class InstrumentType {
    BANK_ACCOUNT,
    DEBIT_CARD,
    CREDIT_CARD,
    UPI_HANDLE,
    UPI_LITE,
    WALLET,
    BNPL,
    CASH,
}

/**
 * One place money lives or moves through: an account, a card, a UPI handle, a wallet, cash.
 * Together the user's instruments form their money map; only money leaving the whole map counts
 * as spending.
 */
data class Instrument(
    val id: String,
    val type: InstrumentType,
    /** Issuer as the user knows it, e.g. "Kestrel Bank". `null` for cash. */
    val issuer: String?,
    /** Last four digits only. Full account or card numbers are never stored. */
    val last4: String?,
    /** User-facing name, e.g. "Kestrel Salary ••8535". */
    val label: String,
    /** The instrument that pays for this one: debit card or UPI handle → bank account, UPI on a RuPay card → card. */
    val fundedBy: String?,
    /** Day of month the statement is generated; credit cards and BNPL only. */
    val statementDay: Int?,
    /** Day of month the bill is due; credit cards and BNPL only. */
    val dueDay: Int?,
    /** `false` while the instrument is only inferred from messages and not yet confirmed. */
    val confirmedByUser: Boolean,
) {
    init {
        require(last4 == null || LAST4.matches(last4)) { "last4 must be exactly four digits" }
        require(statementDay == null || statementDay in DAYS_OF_MONTH) { "statementDay out of range: $statementDay" }
        require(dueDay == null || dueDay in DAYS_OF_MONTH) { "dueDay out of range: $dueDay" }
    }

    private companion object {
        val LAST4 = Regex("^[0-9]{4}$")
        val DAYS_OF_MONTH = 1..31
    }
}
