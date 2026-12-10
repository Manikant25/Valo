package com.manikant.valo.capture.statements.fixtures

/**
 * How a fictional issuer prints its statement PDF. Each layout differs in what the importer must
 * cope with: column order, value dates, amount style, where the balances are, row order, header
 * shape and encryption.
 */
enum class StatementPdfLayout(
    /** The user password the PDF is encrypted with, or `null` for an open PDF. */
    val password: String?,
    /** AES key length in bits, for encrypted layouts. */
    val keyLength: Int = 256,
) {
    /**
     * Debit and credit columns, reference after the narration, Indian grouping, opening and
     * closing balances as labelled lines, narration wrapped at 24 characters. AES-256.
     */
    KESTREL_BANK(password = "ASHA1503"),

    /**
     * Two-line header, value date, reference before the narration, `-` in empty columns, balances
     * with `Cr`, dated `BALANCE B/F` and `BALANCE C/F` rows. Not encrypted.
     */
    ZENORA_BANK(password = null),

    /**
     * Newest first, amount plus a `DR`/`CR` column, ungrouped amounts, both balances on one summary
     * line at the end. AES-128.
     */
    TIDEWELL_BANK(password = "TIDE0912", keyLength = 128),

    /**
     * A credit card: no running balance, credits marked `Cr`, a summary box with the previous
     * balance and the total amount due. AES-256.
     */
    CARD(password = "RAVI0812"),

    /**
     * BNPL: signed amounts (repayments negative), a signed running balance owed, dated `OPENING
     * BALANCE` and `CLOSING BALANCE` rows. Not encrypted.
     */
    PAY_LATER(password = null),
    ;

    companion object {
        /** The layout each v1 instrument's issuer uses. */
        fun of(statement: V1Statement): StatementPdfLayout = when {
            statement.type == "CREDIT_CARD" -> CARD
            statement.type == "BNPL" -> PAY_LATER
            statement.issuerName.startsWith("Kestrel") -> KESTREL_BANK
            statement.issuerName.startsWith("Tidewell") -> TIDEWELL_BANK
            else -> ZENORA_BANK
        }
    }
}
