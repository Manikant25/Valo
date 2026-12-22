package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.domain.tools.ToolSchemas
import com.manikant.valo.feature.assistant.impl.ResultCard.RowLabel
import com.manikant.valo.feature.assistant.impl.ResultCard.Shown
import kotlinx.serialization.json.JsonObject

/** The cards for what repeats, what is waiting, what was spent where and what could be saved. */
internal object FindingCards {

    fun read(tool: String, json: JsonObject, currency: Currency?): ResultCard? = when (tool) {
        ToolSchemas.GET_RECURRING -> recurring(json, currency)
        ToolSchemas.GET_PENDING_REFUNDS -> refunds(json, currency)
        ToolSchemas.LIST_TRANSACTIONS -> transactions(json, currency)
        ToolSchemas.GET_AVOIDABLE_COSTS -> avoidable(json, currency)
        ToolSchemas.GET_UNEXPLAINED_OUTFLOWS -> unexplained(json, currency)
        ToolSchemas.EXPLAIN_BALANCE_CHANGE -> balanceChange(json, currency)
        ToolSchemas.SIMULATE_CUT -> cut(json, currency)
        else -> null
    }

    private fun recurring(json: JsonObject, currency: Currency?): ResultCard.Recurring {
        val items = json.cardObjects("payments").mapNotNull { payment ->
            val name = payment.cardText("name")
            val amount = payment.cardText("amount")
            if (name == null || amount == null) return@mapNotNull null
            ResultCard.Repeat(
                name = name,
                kind = payment.cardText("kind").orEmpty(),
                every = payment.cardText("every"),
                amount = Shown(amount, currency),
                varies = payment.cardFlag("amount_varies"),
                next = payment.cardText("next"),
                priceRise = payment.cardText("price_rise"),
            )
        }
        return ResultCard.Recurring(json.cardInt("active_count") ?: items.size, items, json.cardInt("more") ?: 0)
    }

    private fun refunds(json: JsonObject, currency: Currency?): ResultCard.Refunds? {
        val total = json.cardText("total") ?: return null
        val items = json.cardObjects("waiting").mapNotNull { item ->
            val amount = item.cardText("amount")
            val failedOn = item.cardText("failed_on")
            if (amount == null || failedOn == null) return@mapNotNull null
            ResultCard.Waiting(
                payee = item.cardText("payee"),
                amount = Shown(amount, currency),
                failedOn = failedOn,
                daysWaiting = item.cardInt("days_waiting"),
                instrument = item.cardText("instrument"),
            )
        }
        return ResultCard.Refunds(json.cardInt("count") ?: items.size, Shown(total, currency), items)
    }

    private fun transactions(json: JsonObject, currency: Currency?): ResultCard.Transactions {
        val rows = json.cardObjects("rows").mapNotNull { row ->
            val date = row.cardText("date")
            val amount = row.cardText("amount")
            if (date == null || amount == null) return@mapNotNull null
            ResultCard.Txn(
                date = date,
                amount = Shown(amount, currency),
                payee = row.cardText("payee"),
                category = row.cardText("category"),
                kind = row.cardText("kind").orEmpty(),
                instrument = row.cardText("instrument"),
            )
        }
        return ResultCard.Transactions(json.cardText("period").orEmpty(), json.cardInt("matching") ?: rows.size, rows)
    }

    private fun avoidable(json: JsonObject, currency: Currency?): ResultCard.AvoidableCosts? {
        val total = json.cardText("total") ?: return null
        return ResultCard.AvoidableCosts(
            period = json.cardText("period").orEmpty(),
            total = Shown(total, currency),
            byType = kindRows(json, "by_type", "type", currency),
        )
    }

    private fun unexplained(json: JsonObject, currency: Currency?): ResultCard.Unexplained? {
        val total = json.cardText("unexplained_total") ?: return null
        val items = json.cardObjects("outflows").mapNotNull { gap ->
            val instrument = gap.cardText("instrument") ?: return@mapNotNull null
            ResultCard.Gap(
                instrument = instrument,
                putIn = Shown(gap.cardText("put_in").orEmpty(), currency),
                logged = Shown(gap.cardText("logged").orEmpty(), currency),
                unexplained = Shown(gap.cardText("unexplained").orEmpty(), currency),
                estimated = gap.cardFlag("estimated"),
            )
        }
        return ResultCard.Unexplained(
            period = json.cardText("period").orEmpty(),
            total = Shown(total, currency),
            coveragePercent = json.cardInt("coverage_pct"),
            items = items,
        )
    }

    private fun balanceChange(json: JsonObject, currency: Currency?): ResultCard.BalanceChange? {
        val moneyIn = json.cardText("money_in")
        val moneyOut = json.cardText("money_out")
        if (moneyIn == null || moneyOut == null) return null
        return ResultCard.BalanceChange(
            period = json.cardText("period").orEmpty(),
            instrument = json.cardText("instrument"),
            moneyIn = Shown(moneyIn, currency),
            moneyOut = Shown(moneyOut, currency),
            outByKind = kindRows(json, "out_by_kind", "kind", currency),
        )
    }

    private fun cut(json: JsonObject, currency: Currency?): ResultCard.Cut? {
        val monthly = json.cardText("monthly_saving") ?: return null
        return ResultCard.Cut(
            percent = json.cardInt("cut_percent"),
            monthlySaving = Shown(monthly, currency),
            spentIn90Days = Shown(json.cardText("spent_in_90_days").orEmpty(), currency),
        )
    }

    /** Lines of `{<kindKey>: …, "amount": …}`, as bars against the largest. */
    private fun kindRows(json: JsonObject, key: String, kindKey: String, currency: Currency?): List<ResultCard.Row> =
        ResultCard.rows(
            json.cardObjects(key).mapNotNull { line ->
                val kind = line.cardText(kindKey)
                val amount = line.cardText("amount")
                if (kind == null || amount == null) null else RowLabel.Kind(kind) to Shown(amount, currency)
            },
        )
}
