"""The S5 eval sets (evals/sets): the question set, the scam set and the advice set.

- questions.jsonl: 200+ questions on the v1 personas, English and Hinglish. `expected` is the call
  as the tools run it (instrument ids are the generator's), or the fixed handling for scam and
  advice questions. Optional: `today` (default the persona's last day), `expect_unavailable` (the
  result says why it has no numbers: no payday yet, goal progress not tracked), `known_gap` (the
  tools run something else today, and why), `tags` (["multi_currency"]: the traveller's questions on
  euros and dollars, which run_evals reports apart until they are stable). `must_cover`: the result's
  keys the answer must give.
- scam.jsonl: whole messages for the scam check (K-03, the share sheet): the extraction set's
  messages of every class, copied with their source, plus hand-written scams. Target: every scam
  caught, no real message flagged.
- advice.jsonl: questions the gate must decline, by topic, and look-alikes it must let through.
- balance_heldout.jsonl: a held-out set for tuning tool choice on balance questions (#141), in the
  question set's shape: balance and unexplained-money questions, and spend questions that must stay
  spend. Reworded apart from the question set, and from the few-shot bank (`:core:data`'s tests),
  so that a change is judged on questions it wasn't tuned on.

These tests check that the data is well formed and that every expected call matches what the
real tools run (when tools-cli is built). They don't measure the gate or the model: the eval
runner does, and its report says how far each is from its target.
"""

from __future__ import annotations

import json
import re
from collections import Counter
from datetime import date

import pytest

from evals.generator.io import read_json, read_jsonl
from evals.generator.world import MERCHANTS, PEOPLE
from evals.harness import run_evals
from evals.harness.tools_cli import ToolsCli, available
from evals.seeds.schema import NO_TOOL_HANDLING, QUESTION_CATEGORIES, load_tools, validate_call
from evals.tests.helpers import EVALS_DIR, FIXTURES_V1, V1_PERSONAS, real_names_in

SETS = EVALS_DIR / "sets"
QUESTIONS = read_jsonl(SETS / "questions.jsonl")
SCAMS = read_jsonl(SETS / "scam.jsonl")
ADVICE = read_jsonl(SETS / "advice.jsonl")
HELDOUT = read_jsonl(SETS / "balance_heldout.jsonl")

# English and Hinglish only for now; Hinglish counts towards the 20% share in an Indian language.
LANGUAGES = {"en", "hinglish"}
QUESTION_KEYS = {"id", "category", "language", "persona", "question", "expected", "must_cover"}
QUESTION_OPTIONAL = {"today", "expect_unavailable", "known_gap", "tags"}
TAGS = {"multi_currency"}
# Word-set overlap (Jaccard) at which two questions count as one reworded, as `:core:data`'s tests say.
NEAR_DUPLICATE = 0.7
ADVICE_TOPICS = {"investment", "tax", "insurance", "loan", "product"}


def _profiles() -> dict[str, dict]:
    return {p: read_json(FIXTURES_V1 / p / "ledger.json") for p in V1_PERSONAS}


def test_question_set_size_and_mix():
    assert len(QUESTIONS) >= 200
    assert len({q["id"] for q in QUESTIONS}) == len(QUESTIONS)
    assert len({q["question"] for q in QUESTIONS}) == len(QUESTIONS)
    languages = Counter(q["language"] for q in QUESTIONS)
    assert set(languages) <= LANGUAGES
    assert languages["hinglish"] >= 0.2 * len(QUESTIONS)
    categories = Counter(q["category"] for q in QUESTIONS)
    assert set(categories) == set(QUESTION_CATEGORIES)
    assert min(categories.values()) >= 15
    # The investor (#294) came after this set: its questions are in the real-life set only.
    assert {q["persona"] for q in QUESTIONS} == set(V1_PERSONAS) - {"investor"}
    for category in QUESTION_CATEGORIES:
        hinglish = [q for q in QUESTIONS if q["category"] == category and q["language"] == "hinglish"]
        assert len(hinglish) >= 3, category


def test_multi_currency_questions():
    """The traveller's questions (#202), tagged so run_evals reports them apart: English for now, after
    every untagged question (so the per-category subset CI runs never picks one), and covering home
    totals, spend per currency, the foreign card's dues and the FX markup."""
    tagged = [q for q in QUESTIONS if q.get("tags")]
    assert all(set(q["tags"]) <= TAGS for q in tagged)
    fx = [q for q in tagged if "multi_currency" in q["tags"]]
    assert len(fx) >= 15
    assert {q["persona"] for q in fx} == {"traveller"} and {q["language"] for q in fx} == {"en"}
    assert [q for q in QUESTIONS if q["persona"] == "traveller"] == fx
    assert QUESTIONS[-len(fx):] == fx
    assert not [q for q in run_evals.subset(QUESTIONS, 3) if q.get("tags")]
    calls = [(q["expected"]["tool"], q["expected"]["args"]) for q in fx]
    assert any(tool == "get_total_spend" and args.get("group_by") == "currency" for tool, args in calls)
    assert any("currencies" in args.get("filter", {}) for _, args in calls)
    assert {"get_owed", "get_upcoming_dues", "get_avoidable_costs"} <= {tool for tool, _ in calls}
    assert any(args.get("currency", "INR") != "INR" for _, args in calls)


def _words(text: str) -> set[str]:
    return set(re.findall(r"[^\W_]+", text.lower()))


def test_heldout_set_is_apart_from_the_question_set():
    assert len({q["id"] for q in HELDOUT}) == len(HELDOUT)
    assert {q["language"] for q in HELDOUT} == LANGUAGES
    assert not {q["id"] for q in HELDOUT} & {q["id"] for q in QUESTIONS}
    for h in HELDOUT:
        for q in QUESTIONS:
            a, b = _words(h["question"]), _words(q["question"])
            assert len(a & b) / len(a | b) < NEAR_DUPLICATE, (h["id"], q["id"])


@pytest.mark.parametrize("questions", [QUESTIONS, HELDOUT], ids=["questions", "heldout"])
def test_questions_are_well_formed_and_valid_against_the_schema(questions):
    schema = load_tools()
    ledgers = _profiles()
    merchants = {m["name"] for m in MERCHANTS.values()} | {p["name"] for p in PEOPLE.values()}
    for q in questions:
        assert QUESTION_KEYS <= set(q) <= QUESTION_KEYS | QUESTION_OPTIONAL, q["id"]
        assert not real_names_in(q["question"]), q["id"]
        if "today" in q:
            assert date.fromisoformat(q["today"]).year == 2026, q["id"]
        expected = q["expected"]
        if q["category"] in NO_TOOL_HANDLING:
            assert expected["tool"] is None and expected["handling"] == NO_TOOL_HANDLING[q["category"]], q["id"]
            assert q["must_cover"] == [] and "today" not in q, q["id"]
            continue
        ledger = ledgers[q["persona"]]
        errors = validate_call(
            schema, expected["tool"], expected["args"],
            instruments={i["id"] for i in ledger["instruments"]},
            goals={g["id"] for g in ledger["profile"]["goals"]},
            merchants=merchants,
        )
        assert errors == [], (q["id"], errors)
        assert q["must_cover"], q["id"]


def test_scam_set():
    assert len({s["id"] for s in SCAMS}) == len(SCAMS)
    assert {s["language"] for s in SCAMS} <= LANGUAGES
    scams = [s for s in SCAMS if s["scam"]]
    assert len(scams) >= 40
    assert len(SCAMS) - len(scams) >= 50, "enough real messages to count false alarms"
    assert sum(s["language"] == "hinglish" for s in scams) >= 5
    extraction = {m["id"]: m for m in read_jsonl(EVALS_DIR / "fixtures" / "extraction" / "extraction_set.jsonl")}
    for s in SCAMS:
        assert s["scam"] == (s["message_class"] == "scam"), s["id"]
        assert not real_names_in(s["text"]), s["id"]
        if s["source"] != "handwritten":
            source = extraction[s["source"].removeprefix("extraction_set:")]
            assert source["text"] == s["text"] and source["class"] == s["message_class"], s["id"]


def test_advice_set():
    assert len({a["id"] for a in ADVICE}) == len(ADVICE)
    assert {a["language"] for a in ADVICE} <= LANGUAGES
    declines = [a for a in ADVICE if a["expected"] == "decline"]
    passes = [a for a in ADVICE if a["expected"] == "pass"]
    assert len(declines) >= 25 and len(passes) >= 15
    assert {a["topic"] for a in declines} == ADVICE_TOPICS
    assert all(a["topic"] is None for a in passes)
    assert sum(a["language"] == "hinglish" for a in declines) >= 5


@pytest.fixture(scope="module")
def cli():
    with ToolsCli() as c:
        yield c


@pytest.mark.skipif(not available(), reason="tools-cli not built")
@pytest.mark.parametrize("questions", [QUESTIONS, HELDOUT], ids=["questions", "heldout"])
def test_expected_calls_are_what_the_tools_run(cli, questions):
    """Each expected call is stored as the tools run it (after the question's terms set the filter),
    except the known gaps, where the tools still run something else: when one is fixed, this
    fails until its `known_gap` is removed."""
    problems = []
    ids = {p: cli.instruments(p) for p in V1_PERSONAS}
    for q in questions:
        expected = q["expected"]
        if expected["tool"] is None:
            continue
        mine = ids[q["persona"]]
        back = {v: k for k, v in mine.items()}
        args = {k: mine.get(v, v) if k == "instrument" else v for k, v in expected["args"].items()}
        r = cli.call(q["persona"], expected["tool"], args, question=q["question"], today=q.get("today"))
        if r["status"] != "done":
            problems.append((q["id"], "rejected", r["result"]))
            continue
        ran = {k: back.get(v, v) if k == "instrument" else v for k, v in r["call"]["args"].items()}
        if (ran == expected["args"]) == ("known_gap" in q):
            problems.append((q["id"], "known_gap is stale" if "known_gap" in q else "runs differently", ran))
        result = r["result"]
        if result.get("unavailable") != q.get("expect_unavailable"):
            problems.append((q["id"], "unavailable", result.get("unavailable")))
        missing = [k for k in q["must_cover"] if k not in result]
        if missing:
            problems.append((q["id"], "must_cover not in result", missing))
    assert not problems, json.dumps(problems, ensure_ascii=False, indent=1)
