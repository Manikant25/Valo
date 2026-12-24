"""Three-view monthly totals: recomputed here from the ledger, the inbox and the
statements with a separate implementation, and checked for internal identities.
G2 compares the app's ledger with these numbers exactly."""

from __future__ import annotations

from collections import defaultdict

from evals.tests.helpers import V1_PERSONAS
from evals.tests.test_ledger import _walk_numbers

CASH_LIKE = {"BANK_ACCOUNT", "UPI_LITE", "WALLET", "CASH"}
OWED = {"CREDIT_CARD", "BNPL"}
MONTHS = [f"2026-{m:02d}" for m in range(1, 13)]

# (kind, direction) -> counts as spending (+1), negative spending (-1) or not (0)
SPENT_SIGN = {
    ("PURCHASE", "DEBIT"): 1, ("EMI", "DEBIT"): 1, ("FEE", "DEBIT"): 1, ("INTEREST", "DEBIT"): 1,
    ("REFUND", "CREDIT"): -1,
}
# on cash-like instruments: (kind, direction) -> (in sign, out sign)
CASH_SIGN = {
    ("INCOME", "CREDIT"): (1, 0), ("INTEREST", "CREDIT"): (1, 0),
    ("PURCHASE", "DEBIT"): (0, 1), ("EMI", "DEBIT"): (0, 1), ("FEE", "DEBIT"): (0, 1),
    ("CARD_BILL_PAYMENT", "DEBIT"): (0, 1), ("REFUND", "CREDIT"): (0, -1),
}


def _captured(L: dict, messages: list[dict], statements: list[dict]) -> set[str]:
    seen = {tid for m in messages for tid in m["ledger_ids"]}
    on_statement = {tid for s in statements for tid in s["ledger_ids"]}
    return seen | on_statement


def _recompute(L: dict, messages: list[dict], statements: list[dict]) -> dict[str, dict]:
    inst = {i["id"]: i["type"] for i in L["instruments"]}
    txns = {e["id"]: e for e in L["transactions"]}
    captured = _captured(L, messages, statements)
    out = {m: {"spent": defaultdict(int), "in": 0, "out": 0, "gap": defaultdict(int), "gap_ids": [], "all_spent": 0}
           for m in MONTHS}
    for e in L["transactions"]:
        b = out[e["at"][:7]]
        key = (e["kind"], e["direction"])
        sign = SPENT_SIGN.get(key, 0)
        if sign:
            cat = e["category"] if e["kind"] != "REFUND" else txns[e["links"][0]["to"]]["category"]
        b["all_spent"] += sign * e["amount_paise"]
        if e["id"] not in captured:
            if key == ("PURCHASE", "DEBIT") and inst[e["instrument_id"]] in {"CASH", "UPI_LITE", "WALLET"}:
                b["gap"][e["instrument_id"]] += e["amount_paise"]
                b["gap_ids"].append(e["id"])
            continue
        if sign:
            b["spent"][cat] += sign * e["amount_paise"]
        if inst[e["instrument_id"]] in CASH_LIKE and key in CASH_SIGN:
            si, so = CASH_SIGN[key]
            b["in"] += si * e["amount_paise"]
            b["out"] += so * e["amount_paise"]
    return out


def test_totals_match_an_independent_recomputation(v1_ledgers, v1_messages, v1_statements, v1_totals):
    for p in V1_PERSONAS:
        T = v1_totals[p]
        assert [m["month"] for m in T["months"]] == MONTHS
        ref = _recompute(v1_ledgers[p], v1_messages[p], v1_statements[p])
        for m in T["months"]:
            r = ref[m["month"]]
            where = (p, m["month"])
            assert m["spent"]["by_category"] == {k: v for k, v in sorted(r["spent"].items())}, where
            assert m["spent"]["total_paise"] == sum(r["spent"].values()), where
            assert (m["cash_flow"]["in_paise"], m["cash_flow"]["out_paise"]) == (r["in"], r["out"]), where
            assert m["cash_flow"]["net_paise"] == r["in"] - r["out"], where
            assert m["unexplained"]["by_instrument"] == dict(sorted(r["gap"].items())), where
            assert m["unexplained"]["txn_ids"] == r["gap_ids"], where
            assert m["unexplained"]["total_paise"] == sum(r["gap"].values()), where
            # nothing is lost: captured spending + gaps = all spending in the ledger
            assert m["spent"]["total_paise"] + m["unexplained"]["total_paise"] == r["all_spent"], where


def test_owed_and_balances(v1_ledgers, v1_statements, v1_totals):
    for p in V1_PERSONAS:
        L, T = v1_ledgers[p], v1_totals[p]
        inst = {i["id"]: i for i in L["instruments"]}
        owed_ids = sorted(k for k, i in inst.items() if i["type"] in OWED)
        held_ids = sorted(k for k, i in inst.items() if i["type"] in CASH_LIKE)
        closing_by_statement = {(s["instrument_id"], s["period_start"][:7]): s["closing_balance_paise"] for s in v1_statements[p]}
        prev = {k: inst[k]["opening_balance_paise"] for k in owed_ids + held_ids}
        for m in T["months"]:
            o = m["owed"]
            assert sorted(o["by_instrument"]) == owed_ids
            assert o["end_paise"] == sum(o["by_instrument"].values())
            assert sum(prev[k] for k in owed_ids) + o["charged_paise"] - o["repaid_paise"] - o["refunded_paise"] == o["end_paise"]
            assert sorted(m["balances"]) == sorted(owed_ids + held_ids)
            for k, b in m["balances"].items():
                assert b["opening_paise"] == prev[k], (p, m["month"], k)
                if (k, m["month"]) in closing_by_statement:
                    assert b["closing_paise"] == closing_by_statement[(k, m["month"])], (p, m["month"], k)
                prev[k] = b["closing_paise"]
            for k in owed_ids:
                assert o["by_instrument"][k] == m["balances"][k]["closing_paise"]
        for k in owed_ids + held_ids:
            assert prev[k] == inst[k]["closing_balance_paise"], (p, k)


def test_year_is_the_sum_of_months(v1_totals):
    for p in V1_PERSONAS:
        T = v1_totals[p]
        y, ms = T["year"], T["months"]
        _walk_numbers(T)
        cats = defaultdict(int)
        for m in ms:
            for k, v in m["spent"]["by_category"].items():
                cats[k] += v
        assert y["spent"]["by_category"] == dict(sorted(cats.items()))
        assert y["spent"]["total_paise"] == sum(m["spent"]["total_paise"] for m in ms)
        assert y["cash_flow"]["in_paise"] == sum(m["cash_flow"]["in_paise"] for m in ms)
        assert y["cash_flow"]["out_paise"] == sum(m["cash_flow"]["out_paise"] for m in ms)
        assert y["owed_end_paise"] == ms[-1]["owed"]["end_paise"]
        assert y["unexplained"]["total_paise"] == sum(m["unexplained"]["total_paise"] for m in ms)


def test_rules_that_g2_depends_on(v1_ledgers, v1_totals):
    """Moves between own instruments never change Spent; card spend is in Spent
    in its month but reaches Cash flow only through the bill payment."""
    for p in V1_PERSONAS:
        L = v1_ledgers[p]
        inst = {i["id"]: i["type"] for i in L["instruments"]}
        for m in v1_totals[p]["months"]:
            month = [e for e in L["transactions"] if e["at"][:7] == m["month"]]
            card_spend = sum(e["amount_paise"] for e in month if inst[e["instrument_id"]] in OWED and e["direction"] == "DEBIT")
            bill_paid = sum(e["amount_paise"] for e in month if e["kind"] == "CARD_BILL_PAYMENT" and e["direction"] == "DEBIT")
            assert card_spend == m["owed"]["charged_paise"]
            assert bill_paid == m["owed"]["repaid_paise"]
            assert m["spent"]["total_paise"] > 0 and m["cash_flow"]["in_paise"] >= 0
    # the money a persona moves between own instruments is large and never counted
    sal = v1_ledgers["salaried"]
    moved = sum(e["amount_paise"] for e in sal["transactions"]
                if e["kind"] in ("INTERNAL_TRANSFER", "TOPUP", "ATM_WITHDRAWAL", "CARD_BILL_PAYMENT") and e["direction"] == "DEBIT")
    assert moved > v1_totals["salaried"]["year"]["spent"]["total_paise"] // 4
