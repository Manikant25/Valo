package com.manikant.valo.domain.engines.golden

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File

/**
 * Generator v1's ground-truth monthly totals (`totals.json`, rules in `evals/generator/views.py`),
 * in paise. Instruments are the generator's ids.
 */
data class FixtureTotals(val months: List<Month>, val year: Year) {

    /** The year roll-up. */
    data class Year(val spent: Long, val cashNet: Long, val owedAtEnd: Long, val unexplained: Long)

    data class Month(
        /** `2026-01`. */
        val month: String,
        val spent: Long,
        val spentByCategory: Map<String, Long>,
        val cashIn: Long,
        val cashOut: Long,
        val cashNet: Long,
        val owed: Long,
        val owedByInstrument: Map<String, Long>,
        val charged: Long,
        val repaid: Long,
        val refunded: Long,
        val unexplained: Long,
        val unexplainedByInstrument: Map<String, Long>,
        /** Instrument → (opening, closing) balance of the month. */
        val balances: Map<String, Pair<Long, Long>>,
        /** What left without being spent, for a persona that has any (the investor, #294); else `null`. */
        val notSpent: NotSpent? = null,
    )

    /** Money put into investments, and moved to the user's own accounts Valo doesn't read. */
    data class NotSpent(val invested: Long, val movedOut: Long)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun load(persona: String, root: File): FixtureTotals {
            val totals = json.parseToJsonElement(File(File(root, persona), "totals.json").readText()).jsonObject
            val year = totals.obj("year")
            return FixtureTotals(
                months = totals.getValue("months").jsonArray.map { month(it.jsonObject) },
                year = Year(
                    spent = year.obj("spent").paise("total_paise"),
                    cashNet = year.obj("cash_flow").paise("net_paise"),
                    owedAtEnd = year.paise("owed_end_paise"),
                    unexplained = year.obj("unexplained").paise("total_paise"),
                ),
            )
        }

        private fun month(o: JsonObject): Month {
            val spent = o.obj("spent")
            val cash = o.obj("cash_flow")
            val owed = o.obj("owed")
            val gaps = o.obj("unexplained")
            return Month(
                month = o.getValue("month").jsonPrimitive.content,
                spent = spent.paise("total_paise"),
                spentByCategory = spent.amounts("by_category"),
                cashIn = cash.paise("in_paise"),
                cashOut = cash.paise("out_paise"),
                cashNet = cash.paise("net_paise"),
                owed = owed.paise("end_paise"),
                owedByInstrument = owed.amounts("by_instrument"),
                charged = owed.paise("charged_paise"),
                repaid = owed.paise("repaid_paise"),
                refunded = owed.paise("refunded_paise"),
                unexplained = gaps.paise("total_paise"),
                unexplainedByInstrument = gaps.amounts("by_instrument"),
                balances = o.obj("balances").mapValues { (_, v) ->
                    v.jsonObject.paise("opening_paise") to v.jsonObject.paise("closing_paise")
                },
                notSpent = o["not_spent"]?.jsonObject?.let {
                    NotSpent(it.paise("invested_paise"), it.paise("moved_out_paise"))
                },
            )
        }

        private fun JsonObject.obj(key: String) = getValue(key).jsonObject

        private fun JsonObject.paise(key: String) = getValue(key).jsonPrimitive.long

        private fun JsonObject.amounts(key: String) = obj(key).mapValues { it.value.jsonPrimitive.long }
    }
}
