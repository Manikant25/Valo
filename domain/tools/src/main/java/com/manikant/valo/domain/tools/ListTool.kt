package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** `list_transactions`: rows for "show me" questions, newest first; for display, never for adding up. */
internal class ListTool(private val ledger: ToolLedger, private val scope: ToolScope, private val text: ResultText) {

    fun listTransactions(call: ValidCall): JsonObject {
        val named = call.range()
        val range = scope.resolve(named) ?: return rangeUnavailable(named)
        val limit = (call.long("limit") ?: DEFAULT_LIMIT).toInt()
        val filter = call.filter()
        val rows = ledger.snapshot.within(range)
            .filter { filter == null || scope.matches(it, filter) }
            .sortedByDescending { it.occurredAt }
        return buildJsonObject {
            put("period", text.period(range))
            put("matching", rows.size)
            put("shown", minOf(limit, rows.size))
            putJsonArray("rows") { rows.take(limit).forEach { addJsonObject { row(it) } } }
        }
    }

    private fun JsonObjectBuilder.row(txn: Transaction) {
        val sign = if (txn.direction == Direction.DEBIT) AmountKind.Debit else AmountKind.Credit
        put("date", text.date(ledger.snapshot.dateOf(txn)))
        put("amount", text.money(txn.amount, sign))
        put("kind", txn.kind.name.lowercase())
        text.payee(txn)?.let { put("payee", it) }
        put("category", scope.categoryOf(txn))
        put("instrument", text.instrument(txn.instrumentId))
    }

    private companion object {
        const val DEFAULT_LIMIT = 10L
    }
}
