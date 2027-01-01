from __future__ import annotations

from collections import Counter, defaultdict
from datetime import date, datetime, timedelta

from evals.generator.catalogue import TXN_KINDS
from evals.generator.ledger import ASSET_TYPES, LIABILITY_TYPES
from evals.tests.helpers import PERSONAS


def _walk_numbers(x, path="$"):
    if isinstance(x, float):
        raise AssertionError(f"float at {path}: money and counts must be integers")
    if isinstance(x, dict):
        for k, v in x.items():
            _walk_numbers(v, f"{path}.{k}")
    elif isinstance(x, list):
        for i, v in enumerate(x):
            _walk_numbers(v, f"{path}[{i}]")


def test_four_personas_over_90_days(ledgers):
    assert sorted(ledgers) == sorted(PERSONAS)
    for L in ledgers.values():
        assert L["days"] == 90
        assert L["start_date"] == "2026-01-01" and L["end_date"] == "2026-03-31"
        assert L["amount_unit"] == "paise"


def test_no_floats_anywhere(ledgers, messages):
    for p in PERSONAS:
        _walk_numbers(ledgers[p])
        _walk_numbers(messages[p])


def test_transactions_are_chronological_and_in_window(ledgers):
    for L in ledgers.values():
        start = datetime.fromisoformat(L["start_date"] + "T00:00:00+05:30")
        end = start + timedelta(days=L["days"])
        times = [datetime.fromisoformat(e["at"]) for e in L["transactions"]]
        assert times == sorted(times)
        assert all(start <= t < end for t in times)
        ids = [e["id"] for e in L["transactions"]]
        assert len(set(ids)) == len(ids)
        for e in L["transactions"]:
            assert isinstance(e["amount_paise"], int) and e["amount_paise"] > 0
            assert e["kind"] in TXN_KINDS and e["direction"] in ("DEBIT", "CREDIT")


def test_balances_reconcile(ledgers):
    """Replaying every entry from the opening balance reproduces each running
    balance and the closing balance; asset accounts never go negative."""
    for p, L in ledgers.items():
        inst = {i["id"]: i for i in L["instruments"]}
        bal = {k: v["opening_balance_paise"] for k, v in inst.items() if v["opening_balance_paise"] is not None}
        for e in L["transactions"]:
            i = inst[e["instrument_id"]]
            signed = e["amount_paise"] if e["direction"] == "CREDIT" else -e["amount_paise"]
            if i["type"] in LIABILITY_TYPES:
                signed = -signed
            else:
                assert i["type"] in ASSET_TYPES
            bal[i["id"]] += signed
            assert e["balance_after_paise"] == bal[i["id"]], (p, e["id"])
            if i["type"] in ASSET_TYPES:
                assert bal[i["id"]] >= 0, (p, e["id"])
            else:
                assert bal[i["id"]] <= i["credit_limit_paise"], (p, e["id"])
        for k, v in bal.items():
            assert inst[k]["closing_balance_paise"] == v, (p, k)


def own_elsewhere(e: dict) -> bool:
    """A move to the user's own account at a bank Valo doesn't read (v1 investor, #294): no credit leg."""
    return (e["kind"], e["direction"], e["links"]) == ("INTERNAL_TRANSFER", "DEBIT", []) and \
        (e["note"] or "").startswith("to own account at ")


def test_links_are_consistent(ledgers):
    for p, L in ledgers.items():
        txns = {e["id"]: e for e in L["transactions"]}
        cycles = {c["id"]: c for c in L["cycles"]}
        for e in L["transactions"]:
            for link in e["links"]:
                if link["type"] == "TRANSFER_PAIR":
                    o = txns[link["to"]]
                    assert {"type": "TRANSFER_PAIR", "to": e["id"]} in o["links"]
                    assert (o["kind"], o["amount_paise"], o["at"]) == (e["kind"], e["amount_paise"], e["at"])
                    assert {o["direction"], e["direction"]} == {"DEBIT", "CREDIT"}
                    assert o["instrument_id"] != e["instrument_id"]
                    assert o["ref_no"] == e["ref_no"]
                elif link["type"] == "REFUND_OF":
                    o = txns[link["to"]]
                    assert e["kind"] == "REFUND" and o["kind"] == "PURCHASE"
                    assert o["instrument_id"] == e["instrument_id"] and e["amount_paise"] <= o["amount_paise"]
                    assert o["at"] < e["at"]
                elif link["type"] == "REVERSAL_OF":
                    o = txns[link["to"]]
                    assert e["kind"] == "REVERSAL" and o["kind"] == "FAILED"
                    assert (o["amount_paise"], o["ref_no"], o["instrument_id"]) == (e["amount_paise"], e["ref_no"], e["instrument_id"])
                elif link["type"] == "PAYS_CYCLE":
                    assert link["to"] in cycles and e["kind"] == "CARD_BILL_PAYMENT" and e["direction"] == "CREDIT"
                else:
                    raise AssertionError(link)
            if e["kind"] in ("INTERNAL_TRANSFER", "TOPUP", "ATM_WITHDRAWAL", "CARD_BILL_PAYMENT") and not own_elsewhere(e):
                assert any(lk["type"] == "TRANSFER_PAIR" for lk in e["links"]), e["id"]
        for pend in L["pending_at_end"]:
            o = txns[pend["for_txn_id"]]
            assert date.fromisoformat(pend["expected_on"]) > date.fromisoformat(L["end_date"])
            assert o["kind"] == ("FAILED" if pend["type"] == "REVERSAL" else "PURCHASE")


def test_refs_unique_except_linked_pairs(ledgers):
    for p, L in ledgers.items():
        owners = defaultdict(list)
        for e in L["transactions"]:
            if e["ref_no"] is not None:
                owners[e["ref_no"]].append(e)
        for ref, es in owners.items():
            if len(es) > 1:
                assert len(es) == 2, (p, ref)
                a, b = es
                assert any(lk["to"] == a["id"] for lk in b["links"]), (p, ref)


def test_card_cycles_match_the_replayed_ledger(ledgers):
    for p, L in ledgers.items():
        inst = {i["id"]: i for i in L["instruments"]}
        for c in L["cycles"]:
            cut = c["statement_date"] + "T00:30:00+05:30"
            before = [e for e in L["transactions"] if e["instrument_id"] == c["instrument_id"] and e["at"] <= cut]
            outstanding = before[-1]["balance_after_paise"] if before else inst[c["instrument_id"]]["opening_balance_paise"]
            assert c["total_due_paise"] == outstanding, (p, c["id"])
            assert 0 < c["min_due_paise"] <= c["total_due_paise"]
            paid = sum(e["amount_paise"] for e in L["transactions"] if {"type": "PAYS_CYCLE", "to": c["id"]} in e["links"])
            assert c["paid_paise"] == paid, (p, c["id"])


def test_all_transaction_kinds_are_covered(ledgers):
    kinds = {e["kind"] for L in ledgers.values() for e in L["transactions"]}
    # Only generator v1's investor puts money into investments (#294).
    assert kinds == set(TXN_KINDS) - ({"INVESTMENT"} if "investor" not in ledgers else set())


def _has(L, **match):
    inst = {i["id"]: i for i in L["instruments"]}
    for e in L["transactions"]:
        ok = True
        for k, v in match.items():
            if k == "type":
                ok &= inst[e["instrument_id"]]["type"] == v
            else:
                ok &= e[k] == v
        if ok:
            return True
    return False


def test_persona_features(ledgers):
    sal, fre, stu, fam = (ledgers[p] for p in PERSONAS)
    for L in ledgers.values():
        assert _has(L, kind="INCOME") and _has(L, kind="FAILED") and _has(L, kind="REVERSAL")
        assert L["mandates"], L["persona"]
    # salaried: 2 bank accounts, 2 cards, UPI on a credit card, self-transfers, card bills, UPI Lite
    types = Counter(i["type"] for i in sal["instruments"])
    assert types["BANK_ACCOUNT"] == 2 and types["CREDIT_CARD"] == 2
    assert _has(sal, type="CREDIT_CARD", channel="upi", kind="PURCHASE")
    assert _has(sal, kind="INTERNAL_TRANSFER") and _has(sal, kind="CARD_BILL_PAYMENT")
    assert _has(sal, kind="TOPUP", type="UPI_LITE") and _has(sal, kind="PURCHASE", type="UPI_LITE")
    assert _has(sal, kind="REFUND", type="CREDIT_CARD")
    # freelancer: irregular income from several clients
    income = [e for e in fre["transactions"] if e["kind"] == "INCOME"]
    assert len({e["merchant"] for e in income}) >= 2 and len({e["amount_paise"] for e in income}) == len(income)
    # student: UPI Lite heavy, small amounts, wallet
    lite = [e for e in stu["transactions"] if e["instrument_id"].endswith("lite") and e["kind"] == "PURCHASE"]
    assert len(lite) >= 100 and max(e["amount_paise"] for e in lite) <= 100_000
    assert _has(stu, kind="TOPUP", type="WALLET") and _has(stu, kind="PURCHASE", type="WALLET")
    # family: EMIs (NACH and card), BNPL, AutoPay, cash, partial card payment with interest
    assert _has(fam, kind="EMI", channel="nach") and _has(fam, kind="EMI", type="CREDIT_CARD")
    assert _has(fam, kind="PURCHASE", type="BNPL") and _has(fam, kind="CARD_BILL_PAYMENT", type="BNPL")
    assert _has(fam, kind="PURCHASE", channel="autopay") and _has(fam, kind="PURCHASE", type="CASH")
    assert _has(fam, kind="INTEREST", type="CREDIT_CARD")
    assert any(c["paid_paise"] < c["total_due_paise"] for c in fam["cycles"] if c["due_date"] <= fam["end_date"])
    # something is still pending at the end (forgotten refunds, money waiting)
    assert any(L["pending_at_end"] for L in ledgers.values())
