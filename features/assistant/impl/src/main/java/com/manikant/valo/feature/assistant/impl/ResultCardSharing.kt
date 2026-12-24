package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.feature.assistant.impl.ResultCard.RowLabel

// D-05 Share a chart, for the result cards. Amounts are masked by privacy mode while the picture is
// drawn (the share sheet turns it on unless the user shows them); names are left out here, before
// the card is drawn, so the picture never holds one the user didn't choose to show.

/** The cards that can be shared as a picture: the charts. Lists of payments stay in the chat. */
internal val ResultCard.shareable: Boolean
    get() = this !is ResultCard.Transactions && this !is ResultCard.Recurring

/** Whether the card shows names a shared picture leaves out unless shown: merchants, payees, accounts. */
internal val ResultCard.hasNames: Boolean
    get() = when (this) {
        is ResultCard.Spend -> rows.any { it.label is RowLabel.Name }

        is ResultCard.Owed -> accounts.isNotEmpty()

        is ResultCard.Dues -> items.isNotEmpty()

        is ResultCard.Refunds -> items.any { it.payee != null || it.instrument != null }

        is ResultCard.Unexplained -> items.isNotEmpty()

        is ResultCard.BalanceChange -> instrument != null

        is ResultCard.Transactions -> rows.any { it.payee != null || it.instrument != null }

        is ResultCard.Recurring -> items.isNotEmpty()

        is ResultCard.CashFlow, is ResultCard.Comparison, is ResultCard.SafeToSpend, is ResultCard.Affordability,
        is ResultCard.AvoidableCosts, is ResultCard.Cut,
        -> false
    }

/**
 * The card with every merchant, payee and account name replaced by [standIn] (its kind and its
 * place among the card's names, from 1). Categories, channels and kinds of charge stay: they say
 * what the money was for without saying where.
 */
internal fun ResultCard.withoutNames(standIn: (NameKind, Int) -> String): ResultCard = when (this) {
    is ResultCard.Spend -> {
        var n = 0
        copy(
            rows = rows.map { row ->
                if (row.label is RowLabel.Name) row.copy(label = RowLabel.Name(standIn(NameKind.Name, ++n))) else row
            },
        )
    }

    is ResultCard.Owed -> copy(
        accounts = accounts.mapIndexed { i, a ->
            a.copy(name = standIn(NameKind.Account, i + 1))
        },
    )

    is ResultCard.Dues -> copy(
        items = items.mapIndexed { i, due ->
            due.copy(label = standIn(NameKind.Payment, i + 1))
        },
    )

    is ResultCard.Refunds -> copy(
        items = items.mapIndexed { i, item ->
            item.copy(payee = item.payee?.let { standIn(NameKind.Payee, i + 1) }, instrument = null)
        },
    )

    is ResultCard.Unexplained -> copy(
        items = items.mapIndexed { i, gap -> gap.copy(instrument = standIn(NameKind.Account, i + 1)) },
    )

    is ResultCard.BalanceChange -> copy(instrument = null)

    is ResultCard.Transactions -> copy(
        rows = rows.mapIndexed { i, txn ->
            txn.copy(payee = txn.payee?.let { standIn(NameKind.Payee, i + 1) }, instrument = null)
        },
    )

    is ResultCard.Recurring -> copy(
        items = items.mapIndexed { i, r ->
            r.copy(name = standIn(NameKind.Payment, i + 1))
        },
    )

    is ResultCard.CashFlow, is ResultCard.Comparison, is ResultCard.SafeToSpend, is ResultCard.Affordability,
    is ResultCard.AvoidableCosts, is ResultCard.Cut,
    -> this
}
