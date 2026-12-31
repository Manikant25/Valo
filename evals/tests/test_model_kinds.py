from __future__ import annotations

from evals.spikes import model_kinds as mk


def test_model_kind_reads_only_a_transaction_answer():
    assert mk.model_kind('{"is_txn": true, "kind": "PURCHASE"}') == "PURCHASE"
    assert mk.model_kind('{"is_txn": false, "kind": null}') is None
    assert mk.model_kind("not json") is None


def test_report_compares_the_model_s_kind_with_the_app_s():
    rows = [
        {"id": "a", "split": "heldout", "truth": "FAILED", "model": "PURCHASE", "app": "FAILED", "read": True},
        {"id": "b", "split": "heldout", "truth": "REFUND", "model": "INCOME", "app": "INCOME", "read": True},
        {"id": "c", "split": "heldout", "truth": "PURCHASE", "model": "PURCHASE", "app": "PURCHASE", "read": True},
    ]
    out = mk.report(rows, n_txn=10)
    assert out["model_kind_right"] == 0.3333 and out["app_kind_right"] == 0.6667
    assert out["changed"] == [("PURCHASE -> FAILED (truth FAILED)", 1)]
    assert out["still_wrong"] == [("REFUND -> INCOME", 1)]
    assert out["seen"]["n"] == 0 and out["heldout"]["n"] == 3
