package com.manikant.valo.core.data.pipeline

import com.manikant.valo.domain.ledger.InstrumentChoices

/**
 * This ledger with the user's [choices] applied to what it already holds: confirmed labels,
 * types, funding and statement days replace the discovered ones, merged instruments' transactions
 * move to the instrument they were merged into, and an instrument that isn't the user's goes,
 * with its transactions, their sources and links, and its card cycles.
 *
 * For a restored ledger, whose messages weren't kept: a rebuild applies the choices itself, and
 * also settles what this can't (a transfer to an account that isn't the user's is spending).
 */
internal fun LedgerView.withChoices(choices: InstrumentChoices): LedgerView {
    if (choices.isEmpty()) return this
    val dropped = transactions.filter { choices.isNotMine(it.instrumentId) }.map { it.id }.toSet()
    val kept = instruments.filter { choices.canonicalId(it.id) == it.id && !choices.isNotMine(it.id) }
    return copy(
        instruments = kept.map { instrument ->
            val chosen = choices.of(instrument.id)?.takeIf { it.mergedInto == null }?.instrument ?: instrument
            choices.withFunding(chosen)
        },
        transactions = transactions.filterNot { it.id in dropped }.map { txn ->
            val owner = choices.canonicalId(txn.instrumentId)
            if (owner == txn.instrumentId) txn else txn.copy(instrumentId = owner)
        },
        sources = sources.filterNot { it.transactionId in dropped },
        links = links.filterNot { it.fromId in dropped || it.toId in dropped },
        cycles = cycles.filterNot { choices.isNotMine(it.instrumentId) }
            .map { it.copy(instrumentId = choices.canonicalId(it.instrumentId)) }
            .distinctBy { it.instrumentId to it.statementDate },
        merchantNames = merchantNames - dropped,
    )
}
