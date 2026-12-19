package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.regions.ActiveRegions

/**
 * What a statement line's narration says: who the money went to or came from, and the kind when
 * the words give it away. Banks wrap the payee in rails and references (the region packs know
 * their rails' layouts; card terminals print `POS 8440 CAREPLUS PHARMACY` everywhere); messages
 * print the payee bare, so the bare names and the payment handle are what duplicate matching,
 * refunds and the merchant resolver compare.
 */
internal data class StatementNarration(
    /** The UPI ID first when there is one, then the name; empty when the line names no one. */
    val counterparties: List<String>,
    val kindHint: TxnKind,
) {
    companion object {
        /** A card terminal's line: `POS <last 4> <merchant>`. */
        private val POS = Regex("""^POS\s+\d{4}\s+(.+)$""")
        private val REFUND = Regex("""^REFUND\s+(.+)$""")
        private val PAYMENT = Regex("""^(?:RE)?PAYMENT\s+RECEIVED\b.*$""")
        private const val FAILED = "FAILED"

        fun read(description: String, direction: Direction, regions: ActiveRegions): StatementNarration {
            val text = description.trim().replace(Regex("""\s+"""), " ")
            val generic = if (direction == Direction.DEBIT) TxnKind.PURCHASE else TxnKind.INCOME
            val rail = regions.railNarrations.firstNotNullOfOrNull { it.matchEntire(text) }
            val refund = REFUND.matchEntire(text)
            return when {
                rail != null -> rail(rail, generic)

                PAYMENT.matches(text.uppercase()) -> StatementNarration(emptyList(), TxnKind.CARD_BILL_PAYMENT)

                refund != null -> StatementNarration(listOf(refund.groupValues[1]), TxnKind.REFUND)

                else -> {
                    val bare = (regions.namedNarrations + POS).firstNotNullOfOrNull { it.matchEntire(text) }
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
