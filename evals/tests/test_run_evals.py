"""run_evals' split of the question set: tagged questions are asked but scored apart (no model, no tools-cli)."""

from __future__ import annotations

import argparse
import json

from evals.harness import ci_check, run_evals


def _q(qid: str, category: str, tags: list[str] | None = None) -> dict:
    q = {"id": qid, "category": category, "language": "en", "persona": "salaried", "question": f"Question {qid}?",
         "expected": {"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}, "must_cover": ["total"]}
    return {**q, "tags": tags} if tags else q


QUESTIONS = [_q("a1", "total_picture"), _q("a2", "total_picture"), _q("b1", "owed"), _q("b2", "owed"),
             _q("fx1", "total_picture", ["multi_currency"]), _q("fx2", "owed", ["multi_currency"]),
             _q("fx3", "owed", ["multi_currency"])]


class FakeCli:
    """Answers every question with its expected call, as a perfect model would."""

    def __init__(self, questions: list[dict]):
        self.expected = {q["question"]: q["expected"] for q in questions}

    def instruments(self, persona: str) -> dict[str, str]:
        return {}

    def request(self, op: str, **fields) -> dict:
        assert op == "ask"
        call = self.expected[fields["question"]]
        return {"outcome": "answered", "answer": "Done.", "grounding": "first_try", "wall_ms": 1,
                "runs": [{"status": "done", "call": call, "result": {}}], "turns": [{"prompt_ms": 1}]}

    def ground(self, *args, **kwargs) -> dict:
        return {"grounded": True}


def _args() -> argparse.Namespace:
    return argparse.Namespace(examples="retrieved", no_snapshot=False)


def test_only_known_tags_are_reported_apart():
    assert [run_evals.apart(q) for q in QUESTIONS] == [None] * 4 + ["multi_currency"] * 3
    assert run_evals.apart(_q("x", "owed", ["something_else"])) is None


def test_a_subset_picks_the_first_questions_of_each_category_so_never_one_that_comes_last():
    assert [q["id"] for q in run_evals.subset(QUESTIONS, 2)] == ["a1", "a2", "b1", "b2"]


def test_questions_reported_apart_have_their_own_section_and_rows(tmp_path):
    held = [q for q in QUESTIONS if not run_evals.apart(q)]
    tagged = [q for q in QUESTIONS if run_evals.apart(q)]
    cli, details = FakeCli(held + tagged), []
    main = run_evals.assistant(cli, held, details, _args())
    fx = run_evals.assistant(cli, tagged, details, _args(), set_name="multi_currency",
                             title=run_evals.APART["multi_currency"])
    assert main["metrics"]["tool_selection"] == fx["metrics"]["tool_selection"] == 1.0
    assert fx["title"].startswith("Assistant: multi-currency")
    assert [r["set"] for r in details] == ["questions"] * 4 + ["multi_currency"] * 3
    # ci_check holds only the `questions` rows: a question reported apart can't fail the baseline.
    stem = tmp_path / "run"
    stem.with_name("run.summary.json").write_text(json.dumps({"sections": {"assistant": main, "multi_currency": fx}}))
    stem.with_name("run.jsonl").write_text("".join(json.dumps(r) + "\n" for r in details))
    _, rows = ci_check.load(stem)
    assert set(rows) == {q["id"] for q in held}
