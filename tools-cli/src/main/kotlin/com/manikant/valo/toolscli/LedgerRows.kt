package com.manikant.valo.toolscli

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.NamedRange
import com.manikant.valo.domain.engines.Payees
import com.manikant.valo.domain.engines.RangeResolver
import com.manikant.valo.domain.engines.RangeSpec
import com.manikant.valo.domain.engines.SpendChannel
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.tools.ToolChannel
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.datetime.atStartOfDayIn
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * A persona's ledger as the tools read it, one row per transaction, for benchmarks whose expected
 * answers the tools can't express yet (the last six months, an average per week, spending without
 * rent): the evals add these rows up themselves and check that they agree with `get_total_spend`
 * on every named range. Measurement only: nothing here is used by the app.
 *
 * Each row has the date in the ledger's zone, kind, direction, category (a refund's is the refunded
 * purchase's, as the Spent view counts it), payee name, instrument and channel, the amount as
 * printed and in the home currency (`null` without a rate), and `spent_minor`: what it adds to the
 * Spent view (negative for a refund, `null` when it isn't spending). `ranges` is every named range
 * resolved for the ledger's today, `null` for one that can't be worked out.
 */
internal object LedgerRows {

    fun of(ledger: ToolLedger): JsonObject {
        val snapshot = ledger.snapshot
        val engine = SpendEngine(snapshot)
        val clock = FixedClock(ledger.today.atStartOfDayIn(snapshot.zone))
        val resolver = RangeResolver(clock, snapshot.zone)
        return buildJsonObject {
            put("today", ledger.today.toString())
            put("home_currency", snapshot.homeCurrency.code)
            putJsonObject("ranges") {
                NamedRange.entries.forEach { named ->
                    val range = resolver.resolve(
                        RangeSpec.Named(named),
                        payday = ledger.payday,
                        cards = snapshot.instruments.filter { snapshot.isLiability(it.id) },
                        cycles = snapshot.cycles,
                    )
                    if (range == null) {
                        put(named.wire, JsonNull)
                    } else {
                        putJsonObject(named.wire) {
                            put("start", range.start.toString())
                            put("end", range.endInclusive.toString())
                        }
                    }
                }
            }
            putJsonArray("rows") {
                snapshot.transactions.sortedBy { it.occurredAt }.forEach { txn ->
                    val day = snapshot.dateOf(txn)
                    val home = snapshot.toHome(txn.amount, day)?.minor
                    val spent = when {
                        txn.direction == Direction.DEBIT && txn.kind in SpendEngine.SPENDING -> home
                        txn.direction == Direction.CREDIT && txn.kind == TxnKind.REFUND -> home?.let { -it }
                        else -> null
                    }
                    addJsonObject {
                        put("id", txn.id)
                        put("date", day.toString())
                        put("kind", txn.kind.name.lowercase())
                        put("direction", txn.direction.name.lowercase())
                        put("category", engine.categoryOf(txn))
                        put("payee", (txn.merchantId?.let(ledger.names::get) ?: Payees.name(txn)).json())
                        put("counterparty", txn.counterparty.json())
                        put("instrument", txn.instrumentId)
                        put("channel", ToolChannel.of(SpendChannel.of(snapshot.typeOf(txn))).wire)
                        put("holds_money", snapshot.holdsMoney(txn.instrumentId))
                        put("currency", txn.amount.currency.code)
                        put("amount_minor", txn.amount.minor)
                        put("home_minor", home?.let(::JsonPrimitive) ?: JsonNull)
                        put("spent_minor", spent?.let(::JsonPrimitive) ?: JsonNull)
                    }
                }
            }
        }
    }

    private fun String?.json() = this?.let(::JsonPrimitive) ?: JsonNull

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }
}
