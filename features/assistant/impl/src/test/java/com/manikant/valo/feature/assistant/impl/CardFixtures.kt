package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** One synthetic result for every tool that has a card, shared by the card model and view tests. */
internal object CardFixtures {

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun done(tool: String, result: String, args: String = "{}") =
        ToolOutcome.Done(ToolCall(tool, json(args)), json(result))

    val byCategory = done(
        "get_total_spend",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "view": "spent", "total": "₹64,455.67",
           "transaction_count": 73, "coverage_pct": 97,
           "by_category": [{"name": "rent", "amount": "₹24,000"}, {"name": "food_delivery", "amount": "₹6,844"},
                           {"name": "2 others", "amount": "₹1,200"}]}""",
        """{"range": "this_month", "view": "spent", "group_by": "category"}""",
    )

    val byMerchant = done(
        "get_total_spend",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "view": "spent", "total": "₹9,420",
           "transaction_count": 12,
           "by_merchant": [{"name": "Corner Bakery", "amount": "₹5,120"}, {"name": "Lumen Books", "amount": "₹3,100"},
                           {"name": "3 others", "amount": "₹1,200"}]}""",
        """{"range": "this_month", "view": "spent", "group_by": "merchant"}""",
    )

    val compare = done(
        "compare_periods",
        """{"currency": "INR", "view": "spent", "period_a": "1 Dec – 31 Dec", "total_a": "₹64,455.67",
           "period_b": "1 Nov – 30 Nov", "total_b": "₹74,708.67", "change": "₹10,253 less (14%)",
           "days_a": 31, "days_b": 30}""",
    )

    val owed = done(
        "get_owed",
        """{"currency": "INR", "total_owed": "₹20,304.85", "accounts": [
             {"name": "KSTRBK Credit Card ••8148", "owed": "₹14,929.85", "bill_unpaid": "₹17,559.85",
              "bill_due_date": "7 Jan 2027", "bill_overdue": false},
             {"name": "AMBRBK Credit Card ••9664", "owed": "₹5,375", "bill_unpaid": "₹0",
              "bill_due_date": "23 Dec"}]}""",
    )
    val dues = done(
        "get_upcoming_dues",
        """{"currency": "INR", "period": "1 Jan – 31 Jan", "open_count": 2, "open_total": "₹22,349", "paid_count": 1,
           "dues": [{"label": "Greenleaf Home Finance", "kind": "emi", "date": "5 Jan", "amount": "₹21,350"},
                    {"label": "NetNova Broadband", "kind": "bill", "date": "7 Jan", "amount": "₹999", "overdue": true}],
           "more": 3}""",
    )
    val safe = done(
        "get_safe_to_spend",
        """{"currency": "INR", "per_day": "₹25,093", "available_until_payday": "₹7,77,910.20", "days_left": 31,
           "payday": "31 Jan 2027", "held": "₹8,21,735.55", "card_bills": "₹17,559.85", "other_bills": "₹26,265.50",
           "some_balances_unknown": true}""",
    )
    val safeShort = done(
        "get_safe_to_spend",
        """{"currency": "INR", "per_day": "₹0", "available_until_payday": "₹0", "days_left": 6, "payday": "31 Jan 2027",
           "held": "₹4,210", "card_bills": "₹9,800", "other_bills": "₹1,150", "shortfall": "₹6,740"}""",
    )
    val affordAbroad = done(
        "check_affordability",
        """{"currency": "INR", "price": "€90", "price_in_home_currency": "₹8,370", "affordable": true,
           "available_until_payday_after": "₹52,630", "per_day_after": "₹1,697", "days_left": 31}""",
    )
    val afford = done(
        "check_affordability",
        """{"currency": "INR", "price": "₹8,000", "affordable": true, "available_until_payday_before": "₹7,77,910.20",
           "available_until_payday_after": "₹7,69,910.20", "per_day_after": "₹24,835", "days_left": 31}""",
    )
    val recurring = done(
        "get_recurring",
        """{"currency": "INR", "active_count": 9, "payments": [
             {"name": "Greenleaf Home Finance", "kind": "emi", "every": "month", "amount": "₹21,350", "next": "5 Jan 2027"},
             {"name": "Streamly", "kind": "subscription", "every": "month", "amount": "₹649", "next": "14 Jan 2027",
              "price_rise": "₹499 to ₹649 on 14 Jun"}], "more": 1}""",
    )
    val refunds = done(
        "get_pending_refunds",
        """{"currency": "INR", "count": 1, "total": "₹3,318", "waiting": [{"payee": "Bazaarly", "amount": "₹3,318",
           "failed_on": "29 Dec", "days_waiting": 2, "instrument": "ZENBNK A/c ••8744"}]}""",
    )
    val transactions = done(
        "list_transactions",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "matching": 3, "shown": 1, "rows": [{"date": "11 Dec",
           "amount": "−₹903.83", "kind": "purchase", "payee": "Citypowerboard", "category": "bills_utilities",
           "instrument": "TIDEBK A/c ••9363"}]}""",
    )
    val avoidable = done(
        "get_avoidable_costs",
        """{"currency": "INR", "period": "1 Jan – 31 Dec", "total": "₹1,689.50", "by_type": [
             {"type": "interest", "amount": "₹1,028.70"}, {"type": "card_fee", "amount": "₹590"},
             {"type": "bank_fee", "amount": "₹70.80"}], "largest": []}""",
    )
    val unexplained = done(
        "get_unexplained_outflows",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "coverage_pct": 97, "unexplained_total": "₹1,400",
           "outflows": [{"instrument": "Cash", "put_in": "₹1,000", "logged": "₹0", "unexplained": "₹1,000",
                         "estimated": true}]}""",
    )
    val balance = done(
        "explain_balance_change",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "money_in": "₹1,63,270.44", "money_out": "₹1,41,437.07",
           "out_by_kind": [{"kind": "card_bill_payment", "amount": "₹50,576.13"}, {"kind": "purchase", "amount": "₹48,525.24"}],
           "largest": []}""",
    )
    val cut = done(
        "simulate_cut",
        """{"currency": "INR", "based_on": "the last 90 days", "spent_in_90_days": "₹10,230", "cut_percent": 40,
           "monthly_saving": "₹1,364"}""",
    )

    val everyCard = listOf(
        byCategory, compare, owed, dues, safe, afford, recurring, refunds, transactions, avoidable, unexplained,
        balance, cut,
    )
}
