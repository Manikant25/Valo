package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/**
 * Matches card and BNPL bill payments to the statement cycle they pay, and recomputes each
 * cycle's [CardCycle.paid] from the payments matched to it.
 *
 * - The card-side credit of a payment pays the card's latest cycle generated on or before the
 *   payment date.
 * - An account debit whose card-side credit was never captured pays the one cycle, on any card,
 *   that was open on the payment date (statement date to due date plus
 *   [LedgerConfig.cycleGraceDays]) and whose total or minimum due equals the amount. If several
 *   cycles fit, none is chosen.
 */
internal class CycleMatcher(private val registry: InstrumentRegistry, private val config: LedgerConfig) {

    fun match(
        transactions: List<Transaction>,
        links: List<TxnLink>,
        cycles: List<CardCycle>,
    ): Pair<List<CardCycle>, List<TxnLink>> {
        val paired = links.filter {
            it.linkType == LinkType.TRANSFER_PAIR
        }.flatMap { listOf(it.fromId, it.toId) }.toSet()
        val payments = transactions.filter { it.kind == TxnKind.CARD_BILL_PAYMENT }
        val matched = payments.mapNotNull { payment ->
            val onCard = registry.instrument(payment.instrumentId)?.type in TransferMatcher.LIABILITIES
            val cycle = when {
                onCard && payment.direction == Direction.CREDIT -> cardSide(payment, cycles)
                !onCard && payment.direction == Direction.DEBIT && payment.id !in paired -> accountSide(payment, cycles)
                else -> null
            }
            cycle?.let { payment to it }
        }
        val paid = cycles.map { cycle ->
            val total = matched.filter { it.second == cycle }.map { it.first.amount }
                .fold(Money.zero(cycle.paid.currency)) { sum, amount -> sum + amount }
            cycle.copy(paid = total)
        }
        val cycleLinks = matched.map { (payment, cycle) ->
            TxnLink(payment.id, cycle.key, LinkType.BILL_PAYMENT_FOR_CYCLE)
        }
        return paid to cycleLinks
    }

    private fun cardSide(payment: Transaction, cycles: List<CardCycle>): CardCycle? {
        val day = payment.occurredAt.toLocalDateTime(config.zone).date
        return cycles.filter { it.instrumentId == payment.instrumentId && it.statementDate <= day }
            .maxByOrNull { it.statementDate }
    }

    private fun accountSide(payment: Transaction, cycles: List<CardCycle>): CardCycle? {
        val day = payment.occurredAt.toLocalDateTime(config.zone).date
        return cycles.filter {
            day >= it.statementDate && day <= it.dueDate.plus(DatePeriod(days = config.cycleGraceDays)) &&
                (payment.amount == it.totalDue || payment.amount == it.minDue)
        }.singleOrNull()
    }
}
