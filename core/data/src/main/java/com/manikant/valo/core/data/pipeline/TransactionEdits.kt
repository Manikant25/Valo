package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.domain.ledger.merchant.Categories

/**
 * The user's [TransactionEdit]s laid over a ledger, as it is shown: the ledger as built and stored
 * stays as captured, so an excluded transaction can always be restored and a rebuild never loses
 * an edit. A hand-added transaction ([isManual]) takes an amount or a date; a captured one only
 * as a [TransactionEdit.correction].
 */
internal object TransactionEdits {

    fun apply(view: LedgerView, edits: List<TransactionEdit>): LedgerView {
        val byId = edits.associateBy { it.transactionId }.filterKeys { view.transaction(it) != null }
        if (byId.isEmpty()) return view
        val hidden = byId.values.filter {
            it.hidden != TransactionEdit.Hidden.NONE
        }.mapTo(HashSet()) { it.transactionId }
        val transactions = view.transactions
            .filterNot { it.id in hidden }
            .map { txn -> byId[txn.id]?.let { edited(txn, it, view.isManual(txn.id)) } ?: txn }
            .sortedWith(compareBy<Transaction> { it.occurredAt }.thenBy { it.id })
        val names = byId.values.filter { it.payee != null && it.transactionId !in hidden }
            .associate { it.transactionId to it.payee!! }
        return view.copy(
            transactions = transactions,
            links = view.links.filterNot { it.fromId in hidden || it.toId in hidden },
            merchantNames = view.merchantNames + names,
        )
    }

    /** The transactions [edits] leave out as excluded (not deleted), as captured: the user can restore them. */
    fun excluded(view: LedgerView, edits: List<TransactionEdit>): List<Transaction> {
        val ids = edits.filter { it.hidden == TransactionEdit.Hidden.EXCLUDED }.mapTo(HashSet()) { it.transactionId }
        return view.transactions.filter { it.id in ids }
    }

    private fun edited(txn: Transaction, edit: TransactionEdit, manual: Boolean): Transaction {
        val kind = edit.kind ?: txn.kind
        val figures = manual || edit.correction
        val amount = edit.amount?.takeIf { figures && it.currency == txn.amount.currency } ?: txn.amount
        return txn.copy(
            kind = kind,
            // A move between the user's own accounts (or income) has no spending category.
            categoryId = if (Categories.uncategorized(kind, txn.direction)) null else txn.categoryId,
            note = edit.note?.let { it.trim().ifEmpty { null } } ?: txn.note,
            amount = amount,
            occurredAt = edit.occurredAt?.takeIf { figures } ?: txn.occurredAt,
            balanceAfter = txn.balanceAfter?.takeIf { amount == txn.amount },
        )
    }
}

/** Whether every source of transaction [id] is the user's own entry (quick add): it has no bank record. */
fun LedgerView.isManual(id: String): Boolean =
    sourcesOf(id).let { sources -> sources.isNotEmpty() && sources.all { it.sourceType == SourceType.QUICK_ADD } }
