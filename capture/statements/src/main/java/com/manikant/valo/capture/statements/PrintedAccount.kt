package com.manikant.valo.capture.statements

import com.manikant.valo.capture.statements.table.normalizeLabel
import com.manikant.valo.core.model.InstrumentType

/**
 * The account or card a statement file says it belongs to, as far as its text says: the last 4
 * digits of the number it prints (`Account No: XXXXXXXX4821`, `Card Number 4375 XXXX XXXX 1049`)
 * and whether it reads like a bank account's or a credit card's. Either can be `null`.
 */
data class PrintedAccount(
    val last4: String? = null,
    /** [InstrumentType.BANK_ACCOUNT] or [InstrumentType.CREDIT_CARD]; `null` when the text doesn't say. */
    val type: InstrumentType? = null,
) {
    companion object {
        val NONE = PrintedAccount()
    }
}

/**
 * Reads a [PrintedAccount] from a statement's text outside its transaction rows (a CSV's lines
 * above the header, a PDF's lines that aren't rows): a narration such as `NEFT TO A/C XX9876` or
 * `CREDIT CARD PAYMENT` names someone else's account, so rows are never read.
 *
 * - **Number:** the first number after an account or card label, masked or not; its last 4 digits.
 * - **Type:** card wording (`Credit Card`, `Card No`, `Minimum Amount Due`, `Credit Limit`) makes it a
 *   card; else bank wording (`Account No`, `IFSC`, `Savings Account`) a bank account; else unknown.
 */
internal object PrintedAccountReader {

    /**
     * [lines] are where the number may be (above the table); [summary] more lines only read for the
     * type, such as balance rows and the summary under the table (`Total Amount Due`).
     */
    fun read(lines: List<String>, summary: List<String> = emptyList()): PrintedAccount {
        val number = lines.firstNotNullOfOrNull { line -> NUMBER.find(line) }
        val last4 = number?.groupValues?.get(2)?.filter(Char::isDigit)?.takeLast(LAST4)
        val words = (lines + summary).joinToString(" ", prefix = " ", postfix = " ") { normalizeLabel(it) }
        val type = when {
            CARD_WORDS.any { " $it " in words } -> InstrumentType.CREDIT_CARD
            number?.groupValues?.get(1)?.contains("card", ignoreCase = true) == true -> InstrumentType.CREDIT_CARD
            number != null || BANK_WORDS.any { " $it " in words } -> InstrumentType.BANK_ACCOUNT
            else -> null
        }
        return PrintedAccount(last4, type)
    }

    private const val LAST4 = 4

    /**
     * A label, an optional `No`/`Number` and separator, then a number of up to 30 characters,
     * masked with `X`, `*` or `•` and grouped with spaces or dashes, that ends in 4 digits.
     */
    private val NUMBER = Regex(
        """\b(credit\s+card|card|account|acct|a/c|a\.c\.?)\s*(?:no\.?|number|num)?\s*[:#.\-]?\s*""" +
            """([0-9Xx*•][0-9Xx*• \-]{0,26}\d{4})\b""",
        RegexOption.IGNORE_CASE,
    )

    private val CARD_WORDS = listOf(
        "credit card",
        "card no",
        "card number",
        "total amount due",
        "minimum amount due",
        "min amount due",
        "minimum due",
        "credit limit",
        "available credit limit",
    )

    private val BANK_WORDS = listOf(
        "savings account",
        "current account",
        "account no",
        "account number",
        "a c no",
        "ifsc",
        "micr",
    )
}
