"""Training questions for the LoRA data (#42): templates, English only by default, valid targets,
and the leak rule against every eval set. Pure Python: no model, no tools-cli."""

from __future__ import annotations

from collections import Counter

import pytest

from evals.seeds.schema import load_tools, validate_call
from evals.tests.helpers import FIXTURES_V1
from evals.training import dedup
from evals.training import questions as Q


@pytest.fixture(scope="module")
def personas() -> list[Q.Persona]:
    return [Q.load_persona(FIXTURES_V1, p) for p in Q.PERSONAS]


@pytest.fixture(scope="module")
def evals() -> list[dedup.EvalText]:
    return dedup.eval_questions()


@pytest.fixture(scope="module")
def generated(personas) -> list[dict]:
    return Q.generate(personas, 1500, seed=1)


def test_the_same_seed_gives_the_same_questions(personas, generated):
    assert Q.generate(personas, 1500, seed=1) == generated
    assert Q.generate(personas, 1500, seed=2) != generated


def test_english_only_unless_asked(personas, generated):
    assert {q["language"] for q in generated} == {"en"}
    mixed = Q.generate(personas, 600, seed=1, languages=("en", "hinglish"))
    assert "hinglish" in {q["language"] for q in mixed}
    for q in generated + mixed:
        assert not any("\u0900" <= ch <= "\u097f" for ch in q["question"]), q["question"]


def test_every_target_is_a_valid_call(personas, generated):
    schema = load_tools()
    goals = {g for p in personas for g, _ in p.goals}
    accounts = {a for p in personas for a, _ in p.accounts}
    for q in generated:
        if q["expected"] is None:
            assert q["intent"] == "chat" and q["answer"]
            continue
        problems = validate_call(schema, q["expected"]["tool"], q["expected"]["args"], instruments=accounts,
                                 goals=goals)
        assert problems == [], (q["question"], problems)


def test_every_tool_is_covered(generated):
    tools = Counter(q["expected"]["tool"] for q in generated if q["expected"])
    assert set(tools) == {t["name"] for t in load_tools()["tools"] if not t.get("hidden")}


def test_no_template_is_left_with_a_slot(generated):
    assert not [q["question"] for q in generated if "{" in q["question"] or "}" in q["question"]]


def test_every_eval_question_counts_as_a_leak_of_itself(evals):
    assert len(evals) > 500
    for e in evals:
        assert dedup.question_leak(e.text, None, evals) is not None, e.text


def test_the_leak_rule_is_the_app_rule_and_stricter(evals):
    # Same words, other order and case.
    assert dedup.question_leak("this month how much did I spend?", None, evals)
    # Near the S5 question with the same call (Jaccard 0.5..0.7) leaks only with that call.
    same_call = {"tool": "get_recurring", "args": {}}
    assert dedup.question_leak("Which payments repeat each month?", same_call, evals)
    assert dedup.question_leak("Which payments repeat each month?", {"tool": "get_owed", "args": {}}, evals) is None
    assert dedup.similarity(dedup.words("Rs 8,000 is it?"), dedup.words("is it 8 000 rs")) == 1.0


def test_generated_questions_mostly_survive_the_leak_filter(generated, evals):
    leaks = [q for q in generated if dedup.question_leak(q["question"], q["expected"], evals)]
    assert len(leaks) < 0.1 * len(generated)
