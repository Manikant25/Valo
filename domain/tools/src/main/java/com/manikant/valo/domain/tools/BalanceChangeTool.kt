package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.homeAmountOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * `explain_balance_change`: where the money held went in a range. The largest debits from
 * accounts, wallets and cash (or from one `instrument`), and the totals by kind, so "I barely
 * spent anything" meets the card bill and the EMI.
 */
internal class BalanceChangeTool(
    private val ledger: ToolLedger,
    private val scope: ToolScope,
    private val text: ResultText,
) {

    private val snapshot = ledger.snapshot
    private val home = snapshot.homeCurrency

    fun explainBalanceChange(call: ValidCall): JsonObject {
        val named = call.range()
        val range = scope.resolve(named) ?: return rangeUnavailable(named)
        val instrument = call.stringOrNull("instrument")
        val moved = snapshot.within(range).filter {
            if (instrument != null) it.instrumentId == instrument else snapshot.holdsMoney(it.instrumentId)
        }
        val out = moved.filter { it.direction == Direction.DEBIT }
            .mapNotNull { txn -> snapshot.homeAmountOf(txn)?.let { amount -> txn to amount } }
        val moneyIn = moved.filter { it.direction == Direction.CREDIT }.mapNotNull { snapshot.homeAmountOf(it) }
        val byKind = out.groupBy { it.first.kind }.mapValues { (_, items) -> items.map { it.second }.sum(home) }
        return buildJsonObject {
            put("period", text.period(range))
            instrument?.let { put("instrument", text.instrument(it)) }
            put("money_in", text.money(moneyIn.sum(home)))
            put("money_out", text.money(out.map { it.second }.sum(home)))
            putJsonArray("out_by_kind") {
                byKind.entries.sortedByDescending { it.value }.forEach { (kind, total) ->
                    addJsonObject {
                        put("kind", kind.name.lowercase())
                        put("amount", text.money(total))
                    }
                }
            }
            putJsonArray("largest") {
                out.sortedByDescending { it.second }.take(LARGEST).forEach { (txn, amount) ->
                    addJsonObject { outflow(txn, amount) }
                }
            }
        }
    }

    private fun JsonObjectBuilder.outflow(txn: Transaction, amount: Money) {
        put("kind", txn.kind.name.lowercase())
        put("amount", text.money(amount))
        put("date", text.date(snapshot.dateOf(txn)))
        // A bill payment, transfer or top-up went to one of the user's own instruments: name that one.
        val to = when (txn.kind) {
            TxnKind.CARD_BILL_PAYMENT, TxnKind.INTERNAL_TRANSFER, TxnKind.TOPUP ->
                snapshot.otherLegOf(txn)?.let { text.instrument(it.instrumentId) } ?: text.payee(txn)

            else -> text.payee(txn)
        }
        to?.let { put("to", it) }
    }

    private companion object {
        const val LARGEST = 5
    }
}
