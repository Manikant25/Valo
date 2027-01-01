package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.Direction

/**
 * What the single legs teach about the user before any is classified, so the result doesn't
 * depend on their order (#294). [all] is every candidate; [singles] those no pair explained.
 * - A name that shares a known name's first word ([OwnParties.sharesFirstName]) and that both
 *   received money from the user and sent them money is the user's own account elsewhere (the
 *   profile's "Arjun" and transfers to and from "ARJUN K MEHTA" at a bank Valo doesn't read).
 * - The UPI ID printed with the user's own name on a debit is theirs, so a later debit that
 *   prints only that ID is a transfer too.
 */
internal fun OwnParties.learnFrom(all: List<TxnCandidate>, singles: List<TxnCandidate>) {
    fun names(direction: Direction, from: List<TxnCandidate>) = from.filter { it.direction == direction }
        .flatMap { it.counterparties }
        .filterNot(Counterparty::isVpa)
    val payers = names(Direction.CREDIT, all).mapNotNullTo(HashSet(), ::personKey)
    names(Direction.DEBIT, singles)
        .filter { !isOwner(it) && sharesFirstName(it) && personKey(it) in payers }
        .forEach(::addOwnerName)
    singles.filter { debit -> debit.direction == Direction.DEBIT && debit.counterparties.any(::isOwner) }
        .forEach { debit -> debit.counterparties.filter(Counterparty::isVpa).forEach(::recordOwnHandle) }
}
