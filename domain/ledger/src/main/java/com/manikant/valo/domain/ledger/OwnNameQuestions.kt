package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind

/**
 * A person the user paid who may be the user themselves, at a bank Valo doesn't read: Home asks
 * "Is [name] you?" once (#294). [sent] is what they were paid, in the currency of the first
 * payment, over [payments] payments.
 */
data class OwnNameQuestion(val name: String, val sent: Money, val payments: Int)

/**
 * Who to ask about: people the user paid (a spend to a name, not a UPI ID) that the ledger
 * didn't take for the user, but might be:
 * - a full name that shares the user's first name ([OwnParties.sharesFirstName]) but never sent
 *   them money (with money back, the ledger already took it for the user);
 * - while Valo knows nothing of the user's name, a name that both got money from the user and
 *   sent them money.
 *
 * Names the user already answered about are never asked again: a "yes" makes them the user, a
 * "no" refuses them ([OwnParties.refuse]). Most money sent first.
 */
object OwnNameQuestions {

    fun find(transactions: List<Transaction>, own: OwnParties): List<OwnNameQuestion> {
        val people = transactions.filter { txn -> txn.counterparty?.let(Counterparty::isVpa) == false }
        val payers = people.filter { it.direction == Direction.CREDIT && it.kind == TxnKind.INCOME }
            .mapNotNullTo(HashSet()) { own.personKey(it.counterparty.orEmpty()) }
        return people
            .filter { it.direction == Direction.DEBIT && it.kind == TxnKind.PURCHASE }
            .filter { txn ->
                val name = txn.counterparty.orEmpty()
                val unsure = own.sharesFirstName(name) || (!own.knowsOwner && own.personKey(name) in payers)
                unsure && !own.isOwner(name) && !own.isRefused(name)
            }
            .groupBy { own.personKey(it.counterparty.orEmpty()) }
            .values
            .map { paid ->
                val currency = paid.first().amount.currency
                val sent = paid.map { it.amount }.filter { it.currency == currency }.reduce(Money::plus)
                OwnNameQuestion(paid.first().counterparty.orEmpty(), sent, paid.size)
            }
            .sortedWith(compareByDescending<OwnNameQuestion> { it.sent.minor }.thenBy { it.name })
    }
}
