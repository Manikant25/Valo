"""Generator v1 ledgers: 6 personas x 12 months, consistent links, every special case."""

from __future__ import annotations

from collections import Counter

from evals.generator.personas_v1 import PERSONAS_V1
from evals.generator.special_cases import SPECIAL_CASES, applicable, counts
from evals.generator.views import capture_sources
from evals.tests import test_ledger as v0
from evals.tests.helpers import V1_PERSONAS


def test_six_personas_over_twelve_months(v1_ledgers, v1_manifest):
    assert sorted(v1_ledgers) == sorted(V1_PERSONAS)
    assert v1_manifest["generator_version"].startswith("1.")
    for L in v1_ledgers.values():
        assert L["days"] == 365 and L["amount_unit"] == "paise"
        assert L["start_date"] == "2026-01-01" and L["end_date"] == "2026-12-31"
        assert {e["at"][:7] for e in L["transactions"]} == {f"2026-{m:02d}" for m in range(1, 13)}


def test_same_invariants_as_v0(v1_ledgers, v1_messages):
    """Integers only, chronological, balances replay to every running and closing
    balance, transfer/refund/reversal/cycle links consistent, refs unique except
    linked pairs, cycles match the replayed ledger, every kind present."""
    v0.test_no_floats_anywhere(v1_ledgers, v1_messages)
    v0.test_transactions_are_chronological_and_in_window(v1_ledgers)
    v0.test_balances_reconcile(v1_ledgers)
    v0.test_links_are_consistent(v1_ledgers)
    v0.test_refs_unique_except_linked_pairs(v1_ledgers)
    v0.test_card_cycles_match_the_replayed_ledger(v1_ledgers)
    v0.test_all_transaction_kinds_are_covered(v1_ledgers)


def test_link_integrity(v1_ledgers):
    for p, L in v1_ledgers.items():
        txns = {e["id"]: e for e in L["transactions"]}
        inst = {i["id"]: i for i in L["instruments"]}
        paid_by_cycle = Counter()
        for e in L["transactions"]:
            types = [lk["type"] for lk in e["links"]]
            if e["kind"] == "REFUND":
                assert types == ["REFUND_OF"], e["id"]
                o = txns[e["links"][0]["to"]]
                assert o["category"] == e["category"] and o["merchant_key"] == e["merchant_key"]
            elif e["kind"] == "REVERSAL":
                assert types == ["REVERSAL_OF"], e["id"]
                assert txns[e["links"][0]["to"]]["at"] < e["at"]
            elif e["kind"] == "CARD_BILL_PAYMENT" and e["direction"] == "CREDIT":
                assert types == ["TRANSFER_PAIR", "PAYS_CYCLE"], e["id"]
                assert inst[e["instrument_id"]]["type"] in ("CREDIT_CARD", "BNPL")
                paid_by_cycle[e["links"][1]["to"]] += e["amount_paise"]
            elif e["kind"] in ("INTERNAL_TRANSFER", "TOPUP", "ATM_WITHDRAWAL", "CARD_BILL_PAYMENT"):
                assert types == ([] if v0.own_elsewhere(e) else ["TRANSFER_PAIR"]), e["id"]
            else:
                assert types == [], e["id"]
        reversed_ = {e["links"][0]["to"] for e in L["transactions"] if e["kind"] == "REVERSAL"}
        pending = {x["for_txn_id"] for x in L["pending_at_end"] if x["type"] == "REVERSAL"}
        failed = {e["id"] for e in L["transactions"] if e["kind"] == "FAILED"}
        assert failed == reversed_ | pending and not (reversed_ & pending), p
        for c in L["cycles"]:
            assert paid_by_cycle[c["id"]] == c["paid_paise"], c["id"]
            if c["due_date"] <= L["end_date"]:
                assert c["paid_paise"] > 0, f"{c['id']} due in the window but never paid"


def test_spending_entries_have_categories(v1_ledgers):
    for L in v1_ledgers.values():
        for e in L["transactions"]:
            if e["kind"] in ("PURCHASE", "EMI", "FEE", "INTEREST", "REFUND") and not (e["kind"] == "INTEREST" and e["direction"] == "CREDIT"):
                assert e["category"], e["id"]


def test_special_case_applicability_per_persona():
    """Which cases each persona can have, from its instruments and habits."""
    everyone = {"failed_debit", "reversal", "refund_full", "refund_partial", "fee_bank", "interest_bank", "autopay_debit",
                "mandate_registered", "mandate_predebit_notice", "duplicate_sms_and_notification", "statement_only",
                "collect_request", "balance_info", "otp", "promo", "scam", "atm_withdrawal", "unexplained_cash"}
    card = {"card_bill_payment", "emi_card", "fee_card", "statement_message"}
    expected = {
        "salaried": everyone | card | {"internal_transfer", "upi_on_credit_card", "upi_lite_topup", "unexplained_upi_lite"},
        "freelancer": everyone | card | {"internal_transfer"},
        "student": everyone | {"upi_lite_topup", "unexplained_upi_lite", "wallet_topup", "unexplained_wallet"},
        "family": everyone | card | {"internal_transfer", "bnpl_bill_payment", "partial_bill_payment", "interest_card",
                                     "emi_nach"},
        "traveller": everyone | card | {"internal_transfer", "partial_bill_payment", "interest_card", "fx_card_spend",
                                        "fx_markup"},
        "investor": everyone | card | {"internal_transfer", "own_account_elsewhere", "own_account_by_upi_id",
                                       "investment", "investment_redemption", "dividend"},
    }
    for p in V1_PERSONAS:
        assert applicable(PERSONAS_V1[p]) == expected[p], p
    assert set().union(*expected.values()) == set(SPECIAL_CASES), "every special case is covered by some persona"


def test_every_applicable_special_case_occurs(v1_ledgers, v1_messages, v1_manifest):
    for p in V1_PERSONAS:
        L, msgs = v1_ledgers[p], v1_messages[p]
        got = counts(L, msgs, capture_sources(L, msgs))
        assert got == v1_manifest["personas"][p]["special_cases"], p
        missing = [k for k in applicable(PERSONAS_V1[p]) if got[k] == 0]
        assert not missing, (p, missing)
        unexpected = [k for k, n in got.items() if n and k not in applicable(PERSONAS_V1[p])]
        assert not unexpected, (p, unexpected)


def test_special_cases_independently(v1_ledgers):
    """Spot checks that do not go through special_cases.counts."""
    for p, L in v1_ledgers.items():
        txns = {e["id"]: e for e in L["transactions"]}
        refunds = [(e, txns[e["links"][0]["to"]]) for e in L["transactions"] if e["kind"] == "REFUND"]
        assert any(r["amount_paise"] == o["amount_paise"] for r, o in refunds), p
        assert any(r["amount_paise"] < o["amount_paise"] for r, o in refunds), p
        assert all(r["at"][:10] > o["at"][:10] for r, o in refunds), p
    fam = v1_ledgers["family"]
    assert any(e["kind"] == "EMI" and e["channel"] == "nach" and e["mandate_id"] for e in fam["transactions"])
    installments = [e["emi_installment"] for e in fam["transactions"] if e["kind"] == "EMI" and e["channel"] == "card"]
    assert "12/12" in installments and "1/9" in installments
    sal = v1_ledgers["salaried"]
    assert any(x["type"] == "REVERSAL" for x in sal["pending_at_end"]), "a reversal still pending on 31 Dec"
    for L in v1_ledgers.values():
        mandates = {m["id"]: m for m in L["mandates"]}
        assert any(L["start_date"] <= m["created_on"] <= L["end_date"] for m in mandates.values())
        for e in L["transactions"]:
            if e["mandate_id"]:
                m = mandates[e["mandate_id"]]
                assert e["instrument_id"] == m["instrument_id"] and e["amount_paise"] <= m["max_amount_paise"]
                assert e["at"][:10] > m["created_on"]
