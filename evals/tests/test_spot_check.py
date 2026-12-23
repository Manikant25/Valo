"""The on-device spot check's subset and the scoring of a phone export, on hand-made rows."""

from __future__ import annotations

from collections import Counter

from evals.generator.io import read_jsonl
from evals.harness import spot_check


def test_the_packaged_subset_is_up_to_date():
    # Debug builds package this file; regenerate it with `python -m evals.harness.spot_check subset`.
    assert read_jsonl(spot_check.SUBSET) == spot_check.subset_rows()


def test_the_subset_has_30_questions_and_100_messages_across_formats():
    rows = spot_check.subset_rows()
    questions = [r for r in rows if r["set"] == "questions"]
    messages = [r for r in rows if r["set"] == "extraction"]
    assert len(questions) == 30
    assert Counter(q["category"] for q in questions)["scam"] == 1
    assert {q["language"] for q in questions} == {"en", "hinglish"}
    assert len(messages) == 100
    assert Counter(m["split"] for m in messages) == {"seen": 50, "heldout": 50}
    # Every held-out format at least once.
    heldout = {m["format_id"] for m in read_jsonl(spot_check.EXTRACTION) if m["split"] == "heldout"}
    assert heldout <= {m["format_id"] for m in messages}


def _subset():
    rows = spot_check.subset_rows()
    question = next(r for r in rows if r["set"] == "questions" and r["category"] == "total_picture")
    scam = next(r for r in rows if r["set"] == "questions" and r["category"] == "scam")
    message = next(r for r in rows if r["set"] == "extraction" and r["truth"]["is_txn"])
    return rows, question, scam, message


def test_an_export_scores_like_a_desktop_run():
    rows, question, scam, message = _subset()
    truth = message["truth"]
    expected = question["expected"]
    export = [
        {"set": "questions", "id": question["id"], "gate": "pass", "outcome": "answered", "answer": "You spent 1,000.",
         "grounding": "first_try", "unbacked": False, "instruments": {}, "wall_ms": 4000, "ttft_ms": 900,
         "turns": [{"prompt_ms": 800}],
         "runs": [{"status": "done", "call": {"tool": expected["tool"], "args": expected["args"]},
                   "result": {"total": "₹1,000"}}]},
        {"set": "questions", "id": scam["id"], "gate": "scam", "outcome": "guarded"},
        {"set": "extraction", "id": message["id"], "result": "accepted", "model_ran": True, "wall_ms": 1200,
         "ttft_ms": 300, "extraction": {
             "kind": truth["kind"], "direction": truth["direction"], "amount": {"minor": truth["amount"]},
             "account_last4": truth["account_last4"], "merchant": truth["merchant"], "ref_no": truth["ref_no"],
             "date": "1999-01-01"}},
    ]
    sections, details = spot_check.score(export, rows)
    assistant = sections["assistant"]["metrics"]
    assert assistant["tool_selection"] == 1.0
    assert assistant["argument_accuracy"] == 1.0
    assert assistant["covers_must_cover"] == 1.0
    assert assistant["gate_questions"] == 1.0
    assert assistant["first_token_p50_ms"] == 900
    extraction = sections["extraction"]["metrics"]
    assert extraction["extraction_recall"] == 1.0
    assert extraction["extraction_amount_correct"] == 1.0
    assert extraction["merchant_correct"] == 1.0
    assert extraction["date_correct"] == 0.0
    assert extraction["model_read"] == 1
    assert len(details) == 3
