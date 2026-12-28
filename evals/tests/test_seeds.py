from __future__ import annotations

from collections import Counter

from evals.generator.world import MERCHANTS, PEOPLE
from evals.seeds.schema import NO_TOOL_HANDLING, QUESTION_CATEGORIES, load_questions, load_tools, validate_call
from evals.tests.helpers import PERSONAS, real_names_in

KEYS = {"id", "category", "language", "persona", "question", "expected", "must_cover"}
TOOL_NAMES_FROM_SPEC = {
    "get_total_spend", "compare_periods", "get_owed", "get_upcoming_dues", "get_safe_to_spend",
    "explain_balance_change", "check_affordability", "get_goal_status", "simulate_cut", "get_recurring",
    "get_pending_refunds", "get_avoidable_costs", "get_unexplained_outflows", "list_transactions",
}


def test_tool_schema_matches_the_spec():
    schema = load_tools()
    # query_money (#270) is called by Kotlin from the question's words, never picked by the model.
    assert {t["name"] for t in schema["tools"] if not t.get("hidden")} == TOOL_NAMES_FROM_SPEC
    assert {t["name"] for t in schema["tools"] if t.get("hidden")} == {"query_money"}
    assert len(schema["enums"]["range"]) == 11
    assert len(schema["enums"]["category"]) == 18


def test_five_per_category_two_in_hinglish():
    qs = load_questions()
    assert Counter(q["category"] for q in qs) == {c: 5 for c in QUESTION_CATEGORIES}
    hinglish = Counter(q["category"] for q in qs if q["language"] == "hinglish")
    assert hinglish == {c: 2 for c in QUESTION_CATEGORIES}
    assert {q["language"] for q in qs} == {"en", "hinglish"}
    assert len({q["id"] for q in qs}) == len(qs)
    assert len({q["question"] for q in qs}) == len(qs)


def test_expected_calls_validate_against_the_schema(ledgers):
    schema = load_tools()
    merchants = {m["name"] for m in MERCHANTS.values()} | {p["name"] for p in PEOPLE.values()}
    for q in load_questions():
        assert KEYS <= set(q) <= KEYS | {"fuzzy"}, q["id"]
        assert q["persona"] in PERSONAS
        assert not real_names_in(q["question"]), q["id"]
        exp = q["expected"]
        if q["category"] in NO_TOOL_HANDLING:
            assert exp["tool"] is None and exp["handling"] == NO_TOOL_HANDLING[q["category"]], q["id"]
            assert exp["handling"] in schema["handlings"]
            if q["category"] == "scam":
                assert exp["llm_runs"] is False
            continue
        L = ledgers[q["persona"]]
        errors = validate_call(
            schema, exp["tool"], exp["args"],
            instruments={i["id"] for i in L["instruments"]},
            goals={g["id"] for g in L["profile"]["goals"]},
            merchants=merchants,
        )
        assert errors == [], (q["id"], errors)
        assert q["must_cover"], q["id"]
        if "fuzzy" in q:
            assert q["fuzzy"]["resolved_to"] == exp["args"]["filter"], q["id"]


def test_validator_rejects_bad_calls():
    schema = load_tools()
    assert validate_call(schema, "nope", {})
    assert validate_call(schema, "get_total_spend", {"range": "this_month"})  # missing view
    assert validate_call(schema, "get_total_spend", {"range": "next_month", "view": "spent"})
    assert validate_call(schema, "list_transactions", {"range": "today", "limit": 21})
    assert validate_call(schema, "check_affordability", {"amount": 8000.0})
    assert validate_call(schema, "simulate_cut", {"filter": {"categories": ["car"]}, "percent": 10})
    assert validate_call(schema, "get_owed", {"range": "this_month"})
    assert validate_call(schema, "get_goal_status", {"goal_id": "moon"}, goals={"goa_trip"})
    assert validate_call(schema, "get_total_spend", {"range": "today", "view": "spent", "filter": {}})
