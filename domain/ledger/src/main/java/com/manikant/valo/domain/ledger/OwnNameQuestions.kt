package com.manikant.valo.domain.ledger

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.merchant.PersonNames
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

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
 * - while Valo knows nothing of the user's name: a name that both got money from the user and
 *   sent them money, or a person's name ([PersonNames.isPersonName]) that got a payment of at
 *   least [LARGE_SHARE_PERCENT]% of that month's spending (a move to the user's own account
 *   elsewhere is usually the month's biggest "spend"; owner's decision after the phone check).
 *
 * Names the user already answered about are never asked again: a "yes" makes them the user (and
 * stops the questions that need no name), a "no" refuses them ([OwnParties.refuse]), so the next
 * is asked only if it too is large. Most money sent first.
 */
object OwnNameQuestions {

    /** A single payment at least this share of its month's spending is large enough to ask about. */
    const val LARGE_SHARE_PERCENT = 10

    /**
     * [zone] is where months are read; [regionWords] are the active packs' business words, so a
     * shop isn't taken for a person.
     */
    fun find(
        transactions: List<Transaction>,
        own: OwnParties,
        zone: TimeZone = TimeZone.UTC,
        regionWords: Set<String> = emptySet(),
    ): List<OwnNameQuestion> {
        val people = transactions.filter { txn -> txn.counterparty?.let(Counterparty::isVpa) == false }
        val payers = people.filter { it.direction == Direction.CREDIT && it.kind == TxnKind.INCOME }
            .mapNotNullTo(HashSet()) { own.personKey(it.counterparty.orEmpty()) }
        val spends = people.filter { it.direction == Direction.DEBIT && it.kind == TxnKind.PURCHASE }
        val large = if (own.knowsOwner) emptySet() else largePayments(transactions, spends, own, zone, regionWords)
        return spends
            .filter { txn ->
                val name = txn.counterparty.orEmpty()
                val key = own.personKey(name)
                val nameless = !own.knowsOwner && (key in payers || key in large)
                (own.sharesFirstName(name) || nameless) && !own.isOwner(name) && !own.isRefused(name)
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

    /** Person keys of people paid at least [LARGE_SHARE_PERCENT]% of a month's purchases in one payment. */
    private fun largePayments(
        all: List<Transaction>,
        spends: List<Transaction>,
        own: OwnParties,
        zone: TimeZone,
        regionWords: Set<String>,
    ): Set<String> {
        fun monthOf(txn: Transaction) = txn.occurredAt.toLocalDateTime(zone).date.let { it.year to it.month }
        val monthly = all.filter { it.direction == Direction.DEBIT && it.kind == TxnKind.PURCHASE }
            .groupBy { monthOf(it) to it.amount.currency }
            .mapValues { (_, txns) -> txns.sumOf { it.amount.minor } }
        return spends.filter { txn ->
            val month = monthly[monthOf(txn) to txn.amount.currency] ?: 0L
            val words = own.personKey(txn.counterparty.orEmpty())?.split(' ')?.filter { it.length > 1 }.orEmpty()
            txn.amount.minor * PERCENT >= month * LARGE_SHARE_PERCENT && PersonNames.isPersonName(words, regionWords)
        }.mapNotNullTo(HashSet()) { own.personKey(it.counterparty.orEmpty()) }
    }

    private const val PERCENT = 100
}
