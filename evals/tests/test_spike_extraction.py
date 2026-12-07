"""Unit tests for the S1 extraction harness: printed-value normalisation, reply
parsing and the extraction scorer. No model or server needed."""

from __future__ import annotations

import pytest

from evals.spikes import extraction, scoring
from evals.spikes.normalise import last4, parse_amount, parse_date, printed_spans

RECEIVED = "2026-03-20T13:26:40+05:30"


# ---------------------------------------------------------------- normalise

@pytest.mark.parametrize("printed,paise", [
    ("292.00", 29200), ("1,41,989.09", 14198909), ("1178", 117800), ("1234.5", 123450),
    ("Rs. 50", 5000), ("₹2,352", 235200), (12, 1200), ("12.345", None), ("abc", None), (None, None), (True, None),
])
def test_parse_amount(printed, paise):
    assert parse_amount(printed) == paise


@pytest.mark.parametrize("printed,iso", [
    ("20-03-26", "2026-03-20"), ("07-Mar-26", "2026-03-07"), ("26-JAN-26", "2026-01-26"),
    ("07/01/2026 07:03", "2026-01-07"), ("2026-03-29:18:14:01", "2026-03-29"), ("10Feb26", "2026-02-10"),
    ("8 Jan", "2026-01-08"), ("Mar 05, 2026", "2026-03-05"), ("05 Mar 2026", "2026-03-05"),
    ("31-02-26", None), ("", None), (None, None),
])
def test_parse_date(printed, iso):
    assert parse_date(printed, RECEIVED) == iso


def test_date_without_year_never_lands_in_the_future():
    assert parse_date("28 Dec", "2026-01-02T10:00:00+05:30") == "2025-12-28"


def test_last4():
    assert last4("XX8744") == "8744"
    assert last4("12") is None
    assert last4(None) is None


def test_printed_spans_prefer_last_number_for_balance():
    text = "Rs.500.00 debited. Avl Bal Rs.500.00"
    spans = printed_spans(text, {"amount": 50000, "balance": 50000, "date": None})
    assert spans == {"amount": "500.00", "balance": "500.00", "date": None}


# ---------------------------------------------------------------- reply parsing

GOOD = {"is_txn": True, "kind": "PURCHASE", "amount": "292.00", "direction": "DEBIT", "account_last4": "8744",
        "merchant": "tiffin@zen", "ref_no": "607913128383", "balance": "46536.97", "date": "20-03-26"}
TEXT = ("Rs.292.00 debited from Zenora Bank A/c XX8744 on 20-03-26 to VPA tiffin@zen. UPI Ref No 607913128383. "
        "Avl Bal Rs.46536.97")


def test_extract_json_object_tolerates_fences_and_chatter():
    assert extraction.extract_json_object('```json\n{"a": 1}\n```') == {"a": 1}
    assert extraction.extract_json_object('Sure! {"a": {"b": "}"}} done') == {"a": {"b": "}"}}
    assert extraction.extract_json_object("no json") is None


def test_schema_errors():
    assert extraction.schema_errors(GOOD) == []
    bad = dict(GOOD, amount=292.0, kind="SHOPPING", extra=1)
    errs = extraction.schema_errors(bad)
    assert any("amount" in e for e in errs) and any("kind" in e for e in errs) and any("extra" in e for e in errs)
    assert extraction.schema_errors([]) == ["not an object"]


def test_normalise_converts_printed_values():
    pred = extraction.normalise(GOOD, RECEIVED)
    assert pred["amount"] == 29200 and pred["balance"] == 4653697 and pred["date"] == "2026-03-20"


def test_normalise_blanks_fields_of_non_transactions():
    pred = extraction.normalise(dict(GOOD, is_txn=False), RECEIVED)
    assert pred["is_txn"] is False and all(pred[f] is None for f in extraction.TXN_FIELDS)
    assert extraction.normalise({"kind": "PURCHASE"}, RECEIVED) is None


def test_validator_needs_whole_amount_token_and_printed_date():
    assert extraction.validator_passes(GOOD, TEXT)
    assert not extraction.validator_passes(dict(GOOD, amount="29"), TEXT)
    assert not extraction.validator_passes(dict(GOOD, date="2026-03-20"), TEXT)
    assert not extraction.validator_passes(dict(GOOD, is_txn=False), TEXT)


def test_output_schema_matches_fields():
    schema = extraction.output_schema()
    assert tuple(schema["required"]) == extraction.FIELDS


def test_fewshot_pool_never_uses_eval_messages_or_heldout_formats():
    items = extraction.load_items()
    pool = extraction.FewShotPool(extraction.load_fewshot(), items)
    heldout = {i["format_id"] for i in items if i["split"] == "heldout"}
    eval_sources = {i["source_message_id"] for i in items}
    for item in items:
        for ex in pool.examples(item, "same"):
            assert ex["format_id"] not in heldout
            assert ex.get("source_message_id", ex["id"]) not in eval_sources
    held_item = next(i for i in items if i["split"] == "heldout")
    assert pool.examples(held_item, "same") == pool.examples(held_item, "generic")


# ---------------------------------------------------------------- extraction scorer

def _item(i, is_txn, amount=100, cls="transaction", split="seen"):
    truth = {f: None for f in extraction.FIELDS}
    truth["is_txn"] = is_txn
    if is_txn:
        truth.update(kind="PURCHASE", amount=amount, direction="DEBIT")
    return {"id": f"x{i}", "split": split, "format_id": "f", "class": cls, "truth": truth}


def test_score_extraction_counts_precision_recall_and_fields():
    items = [_item(1, True), _item(2, True), _item(3, False, cls="scam"), _item(4, False, cls="otp")]
    recs = {
        "x1": {"pred": dict(items[0]["truth"]), "parsed_ok": True, "schema_ok": True, "validator_ok": True},
        "x2": {"pred": dict(items[1]["truth"], amount=999), "parsed_ok": True, "schema_ok": True,
               "validator_ok": True},
        "x3": {"pred": dict(items[0]["truth"]), "parsed_ok": True, "schema_ok": True},
        # x4: no reply at all
    }
    s = scoring.score_extraction(items, recs)
    assert s["is_txn"]["tp"] == 2 and s["is_txn"]["fp"] == 1 and s["is_txn"]["fn"] == 0
    assert s["is_txn"]["false_positive_classes"] == {"scam": 1}
    assert s["field_accuracy_on_txns"]["amount"] == 0.5
    assert s["field_accuracy_on_txns"]["direction"] == 1.0
    assert s["json_valid"] == 0.75
    assert s["validator"]["amount_accuracy_on_accepted"] == 0.5


def test_field_is_wrong_when_model_said_not_a_transaction():
    item = _item(1, True)
    pred = {f: None for f in extraction.FIELDS}
    pred["is_txn"] = False
    assert not scoring.field_correct("merchant", pred, item["truth"])
