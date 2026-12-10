package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/**
 * What a statement line's narration says: who the money went to or came from, and the kind when
 * the words give it away. Banks wrap the payee in rails and references
 * (`UPI/600210513469/UDUPI TIFFIN HOUSE/udupitiffin@paykite`, `NEFT DR-KSTRN26002-DEEPAK JOSHI`,
 * `POS 8440 CAREPLUS PHARMACY`); messages print the payee bare, so the bare names and the UPI ID
 * are what duplicate matching, refunds and the merchant resolver compare.
 */
internal data class StatementNarration(
    /** The UPI ID first when there is one, then the name; empty when the line names no one. */
    val counterparties: List<String>,
    val kindHint: TxnKind,
) {
    companion object {
        /** `UPI/<ref>/<name>/<upi id or FAILED>`, `UPI-AUTOPAY/…`, `IMPS/<ref>/<name>`, `REV-UPI/<ref>/<name>`. */
        private val RAIL =
            Regex("""^(REV-)?(?:UPI-AUTOPAY|UPI|IMPS|NETBANKING|NEFT|RTGS)/[^/]*/([^/]+)(?:/([^/]+))?$""")
        private val NEFT = Regex("""^(?:NEFT|RTGS)\s+(?:CR|DR)-[A-Z0-9]+-(.+)$""")
        private val PREFIXED = Regex("""^(?:POS\s+\d{4}|NACH\s+(?:DR|CR)|UPI)\s+(.+)$""")
        private val REFUND = Regex("""^REFUND\s+(.+)$""")
        private val PAYMENT = Regex("""^(?:RE)?PAYMENT\s+RECEIVED\b.*$""")
        private const val FAILED = "FAILED"

        fun read(description: String, direction: Direction): StatementNarration {
            val text = description.trim().replace(Regex("""\s+"""), " ")
            val generic = if (direction == Direction.DEBIT) TxnKind.PURCHASE else TxnKind.INCOME
            val rail = RAIL.matchEntire(text)
            val refund = REFUND.matchEntire(text)
            return when {
                rail != null -> rail(rail, generic)

                PAYMENT.matches(text.uppercase()) -> StatementNarration(emptyList(), TxnKind.CARD_BILL_PAYMENT)

                refund != null -> StatementNarration(listOf(refund.groupValues[1]), TxnKind.REFUND)

                else -> {
                    val bare = NEFT.matchEntire(text) ?: PREFIXED.matchEntire(text)
                    StatementNarration(listOf(bare?.groupValues?.get(1) ?: text).filter { it.isNotEmpty() }, generic)
                }
            }
        }

        private fun rail(match: MatchResult, generic: TxnKind): StatementNarration {
            val (reversal, name, tail) = match.destructured
            val kind = when {
                reversal.isNotEmpty() -> TxnKind.REVERSAL
                tail.equals(FAILED, ignoreCase = true) -> TxnKind.FAILED
                else -> generic
            }
            return StatementNarration(listOfNotNull(tail.takeIf(Counterparty::isVpa), name.trim()), kind)
        }
    }
}
