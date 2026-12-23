"""The LLM-value report's arithmetic, on hand-made scored rows (no model, no tools-cli)."""

from __future__ import annotations

from evals.harness import llm_value


def _row(id_, is_txn=True, accepted=True, correct=True, asked=False, fmt="f", ms=None):
    return {"id": id_, "format_id": fmt, "is_txn": is_txn, "accepted": accepted,
            "needs_review": is_txn and not accepted, "correct": (correct if accepted and is_txn else None),
            "model_asked": asked, "model_ms": ms}


def test_extraction_value_counts_what_the_model_adds_and_what_it_breaks():
    pairs = [
        (_row("a"), _row("a")),                                                   # templates read it
        (_row("b", accepted=False), _row("b", asked=True, fmt="g", ms=500)),      # the model adds it
        (_row("c", accepted=False), _row("c", correct=False, asked=True, fmt="g", ms=700)),  # a wrong reading
        (_row("d", is_txn=False, accepted=False), _row("d", is_txn=False, asked=True, ms=300)),  # noise accepted
        (_row("e", accepted=False), _row("e", accepted=False, asked=True, ms=900)),  # still in review
    ]
    v = llm_value.extraction_value(pairs)
    assert v["transactions"] == 4 and v["model_asked"] == 4 and v["model_asked_transactions"] == 3
    assert v["templates"]["captured"] == 1 and v["with_model"]["captured"] == 2
    assert v["extra_captured"] == 1 and v["extra_by_format"] == {"g": 1}
    assert v["errors_added"] == 2 and sorted(v["errors_added_ids"]) == ["c", "d"]
    assert v["lost"] == 0
    assert v["with_model"]["transactions_in_review"] == 1
    assert v["with_model"]["precision"] == 0.5 and v["templates"]["precision"] == 1.0
    assert v["model_p50_ms"] == 600.0


def test_lite_screens_show_only_their_own_calls():
    assert llm_value.on_lite_screen({"tool": "get_owed", "args": {}})
    assert llm_value.on_lite_screen({"tool": "get_upcoming_dues", "args": {"range": "this_week"}})
    assert llm_value.on_lite_screen({"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}})
    assert not llm_value.on_lite_screen({"tool": "get_total_spend", "args": {
        "range": "this_month", "view": "spent", "filter": {"categories": ["groceries"]}}})
    assert not llm_value.on_lite_screen({"tool": "compare_periods", "args": {}})
    assert not llm_value.on_lite_screen({"tool": None})


def _q(id_, tool, args=None, category="owed"):
    return {"id": id_, "category": category, "expected": {"tool": tool, "args": args or {}}}


def _answer(id_, ok=True, outcome="answered", unbacked=False):
    return {"id": id_, "outcome": outcome, "tool_ok": ok, "args_ok": ok, "covered": ok, "unbacked": unbacked}


def test_question_value_compares_chat_with_lite_mode():
    questions = [_q("q1", "get_owed"), _q("q2", "compare_periods", category="comparison"),
                 _q("q3", "get_recurring", category="recurring"), _q("q4", "compare_periods", category="comparison"),
                 _q("s1", None, category="scam")]
    rows = [_answer("q1"), _answer("q2"), _answer("q3", ok=False), _answer("q4", unbacked=True)]
    v = llm_value.question_value(questions, rows, {"s1": True})
    assert v["open_questions"] == 4 and v["gated_stopped_by_rules"] == 1
    assert v["lite_chat_answered"] == 0 and v["lite_screens_upper_bound"] == 2
    assert v["chat_correct"] == 2 and v["chat_answered"] == 4
    assert v["extra_vs_lite_chat"] == 2 and v["extra_vs_lite_screens"] == 1 and v["screen_only"] == 1
    assert v["by_category"]["comparison"] == {"n": 2, "lite_screens": 0, "chat_correct": 1}


def test_questions_are_read_back_from_an_ablation_run(tmp_path):
    path = tmp_path / "run.jsonl"
    path.write_text('{"set": "questions", "config": "retrieved+snapshot", "id": "q1", "tool_ok": true}\n'
                    '{"set": "questions", "config": "none+snapshot", "id": "q1", "tool_ok": false}\n'
                    '{"set": "scam", "id": "s1"}\n', encoding="utf-8")
    assert llm_value.question_rows(path, "retrieved+snapshot") == [{"id": "q1", "tool_ok": True}]
