package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.domain.tools.OWED_NOT_KNOWN
import com.manikant.valo.domain.tools.ToolSchemas
import com.manikant.valo.feature.assistant.impl.ResultCard.Shown
import kotlinx.serialization.json.JsonObject

/** The cards for what is owed, due and safe to spend, read from their tools' results. */
internal object MoneyCards {

    fun read(tool: String, json: JsonObject, currency: Currency?): ResultCard? = when (tool) {
        ToolSchemas.GET_OWED -> owed(json, currency)
        ToolSchemas.GET_UPCOMING_DUES -> dues(json, currency)
        ToolSchemas.GET_SAFE_TO_SPEND -> safeToSpend(json, currency)
        ToolSchemas.CHECK_AFFORDABILITY -> affordability(json, currency)
        else -> null
    }

    private fun owed(json: JsonObject, currency: Currency?): ResultCard.Owed? {
        val total = json.cardText("total_owed") ?: return null
        val accounts = json.cardObjects("accounts").mapNotNull { line ->
            val name = line.cardText("name") ?: return@mapNotNull null
            ResultCard.OwedAccount(
                name = name,
                owed = Shown(line.cardText("owed").orEmpty(), currency),
                creditBalance = line.cardText("credit_balance")?.let { Shown(it, currency) },
                // A bill with nothing left unpaid is a paid bill: no "₹0 unpaid", no due date.
                billUnpaid = line.cardText("bill_unpaid")?.let { Shown(it, currency) }?.takeUnless { it.minor == 0L },
                dueDate = line.cardText("bill_due_date"),
                overdue = line.cardFlag("bill_overdue"),
                estimated = line.cardFlag("estimated"),
                notKnown = line.cardText("owed") == OWED_NOT_KNOWN,
            )
        }
        return ResultCard.Owed(
            total = Shown(total, currency),
            creditBalance = json.cardText("total_credit_balance")?.let { Shown(it, currency) },
            accounts = accounts,
            notConverted = json.cardText(ResultCard.NOT_CONVERTED)?.let { Shown(it, null) },
        )
    }

    private fun dues(json: JsonObject, currency: Currency?): ResultCard.Dues? {
        val total = json.cardText("open_total") ?: return null
        val items = json.cardObjects("dues").mapNotNull { due ->
            val label = due.cardText("label")
            val date = due.cardText("date")
            val amount = due.cardText("amount")
            if (label == null || date == null || amount == null) return@mapNotNull null
            ResultCard.Due(
                label = label,
                kind = due.cardText("kind").orEmpty(),
                date = date,
                amount = Shown(amount, currency),
                partlyPaid = due.cardFlag("partly_paid"),
                overdue = due.cardFlag("overdue"),
                estimated = due.cardFlag("estimated"),
            )
        }
        return ResultCard.Dues(
            period = json.cardText("period").orEmpty(),
            openCount = json.cardInt("open_count") ?: items.size,
            openTotal = Shown(total, currency),
            paidCount = json.cardInt("paid_count") ?: 0,
            items = items,
            more = json.cardInt("more") ?: 0,
        )
    }

    private fun safeToSpend(json: JsonObject, currency: Currency?): ResultCard.SafeToSpend? {
        val perDay = json.cardText("per_day")
        val available = json.cardText("available_until_payday")
        val payday = json.cardText("payday")
        if (perDay == null || available == null || payday == null) return null
        return ResultCard.SafeToSpend(
            perDay = Shown(perDay, currency),
            available = Shown(available, currency),
            daysLeft = json.cardInt("days_left"),
            payday = payday,
            held = Shown(json.cardText("held").orEmpty(), currency),
            cardBills = Shown(json.cardText("card_bills").orEmpty(), currency),
            otherBills = Shown(json.cardText("other_bills").orEmpty(), currency),
            shortfall = json.cardText("shortfall")?.let { Shown(it, currency) },
            someBalancesUnknown = json.cardFlag("some_balances_unknown"),
            goalSavings = json.cardText("goal_savings")?.let { Shown(it, currency) },
            buffer = json.cardText("safety_buffer")?.let { Shown(it, currency) },
        )
    }

    private fun affordability(json: JsonObject, currency: Currency?): ResultCard.Affordability? {
        val price = json.cardText("price")
        val after = json.cardText("available_until_payday_after")
        val perDay = json.cardText("per_day_after")
        if (price == null || after == null || perDay == null) return null
        return ResultCard.Affordability(
            price = Shown(price, currency),
            priceInHome = json.cardText("price_in_home_currency")?.let { Shown(it, currency) },
            affordable = json.cardFlag("affordable"),
            leftAfter = Shown(after, currency),
            perDayAfter = Shown(perDay, currency),
            daysLeft = json.cardInt("days_left"),
            availableBefore = json.cardText("available_until_payday_before")?.let { Shown(it, currency) },
        )
    }
}
