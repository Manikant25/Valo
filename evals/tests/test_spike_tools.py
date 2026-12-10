"""Unit tests for the S1 tool-calling eval: scorer, eval set and prompt rendering."""

from __future__ import annotations

import json

import pytest

from evals.spikes import scoring, tool_eval


# ---------------------------------------------------------------- tool scorer

def test_args_exact_ignores_list_order_only():
    e = {"range": "this_year", "filter": {"categories": ["fuel"], "merchants": ["A", "B"]}}
    assert scoring.args_exact(e, {"range": "this_year", "filter": {"merchants": ["B", "A"], "categories": ["fuel"]}})
    assert not scoring.args_exact(e, {"range": "this_year", "filter": {"categories": ["fuel"]}})


def test_args_lenient_ignores_presentation_args():
    e = {"range": "this_month", "view": "spent", "group_by": "channel"}
    assert scoring.args_lenient(e, {"range": "this_month", "view": "spent"})
    assert not scoring.args_lenient(e, {"range": "last_month", "view": "spent", "group_by": "channel"})


def test_score_tools():
    items = [{"id": "a", "category": "owed", "language": "en", "expected": {"tool": "get_owed", "args": {}}},
             {"id": "b", "category": "scam", "language": "hinglish",
              "expected": {"tool": "scam_warning", "args": {}}}]
    preds = {"a": {"tool": "get_owed", "args": {}, "schema_errors": []},
             "b": {"tool": None, "args": None, "schema_errors": ["no tool call"]}}
    s = scoring.score_tools(items, preds, tool_eval.HANDLING_TOOLS)
    assert s["tool_selection"] == 0.5 and s["args_exact"] == 0.5
    assert s["scope_and_scam"]["correct"] == 0.0 and s["money_questions"]["tool_selection"] == 1.0
    assert s["schema_valid_of_calls"] == 1.0 and s["no_call_rate"] == 0.5


# ---------------------------------------------------------------- tool eval set

@pytest.fixture(scope="module")
def tool_schema():
    return tool_eval.tools_schema()


def test_tool_eval_set_shape():
    items = tool_eval.load_eval_set()
    assert len(items) == 40
    assert len({i["id"] for i in items}) == 40
    assert sum(1 for i in items if i["language"] == "hinglish") >= 8
    assert {i["source"] for i in items} <= {"seed", "paraphrase", "extension"}


def test_every_expected_call_is_schema_valid(tool_schema):
    for item in tool_eval.load_eval_set():
        persona = tool_eval.Persona(tool_eval.load_ledger(item["persona"]))
        e = item["expected"]
        assert tool_eval.call_errors(tool_schema, persona, e["tool"], e["args"]) == [], item["id"]


def test_parse_reply_modes():
    native = {"tool_calls": [{"function": {"name": "get_owed", "arguments": "{}"}}], "content": ""}
    assert tool_eval.parse_reply(native, "native")["tool"] == "get_owed"
    text = {"tool_calls": [], "content": '{"tool": "get_recurring", "args": {}}'}
    assert tool_eval.parse_reply(text, "native")["via"] == "text_json"
    assert tool_eval.parse_reply(text, "json")["via"] == "json"
    assert tool_eval.parse_reply({"content": "Hello"}, "json")["tool"] is None


def test_prompts_render_for_every_persona(tool_schema):
    for p in ("salaried", "freelancer", "student", "family"):
        persona = tool_eval.Persona(tool_eval.load_ledger(p))
        for mode in ("native", "json"):
            text = tool_eval.system_prompt(persona, mode, tool_schema)
            assert "{today}" not in text and "{snapshot}" not in text
            assert persona.today_text() in text and persona.snapshot() in text
            assert ('"tool": "get_pending_refunds"' in text)
        schema = tool_eval.json_mode_schema(tool_schema, persona)
        assert len(schema["anyOf"]) == len(tool_schema["tools"]) + 2
        json.dumps(tool_eval.native_tools(tool_schema, persona))
