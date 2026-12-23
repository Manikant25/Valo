"""The retrieval ablation's configs, metrics and comparison (no model, no tools-cli)."""

from __future__ import annotations

import pytest

from evals.harness import ablation, run_evals


def test_configs_name_the_examples_and_the_snapshot():
    assert ablation.parse_config("retrieved+snapshot") == ("retrieved", True)
    assert ablation.parse_config("none+no-snapshot") == ("none", False)
    for bad in ("retrieved", "embedded+snapshot", "fixed+maybe"):
        with pytest.raises(ValueError):
            ablation.parse_config(bad)


def _row(tool_ok=True, prompt_ms=100.0, tokens=300, calls=1, turns=2):
    return {"outcome": "answered", "tool_ok": tool_ok, "args_ok": tool_ok, "grounding": "first_try",
            "covered": tool_ok, "wall_ms": 900, "first_prompt_ms": prompt_ms, "first_prefill_tokens": tokens,
            "tool_calls": calls, "model_turns": turns}


def test_metrics_carry_time_to_first_token_prompt_size_and_calls():
    m = run_evals.assistant_metrics([_row(), _row(tool_ok=False, prompt_ms=300.0, tokens=100, calls=2, turns=3)])
    assert m["tool_selection"] == 0.5
    assert m["ttft_p50_ms"] == 200.0 and m["ttft_p90_ms"] == 280.0
    assert m["first_prefill_tokens_mean"] == 200.0
    assert m["tool_calls_per_question"] == 1.5 and m["model_turns_per_question"] == 2.5


def test_compare_gives_points_for_rates_and_units_for_the_rest():
    base = run_evals.assistant_metrics([_row(), _row()])
    worse = run_evals.assistant_metrics([_row(), _row(tool_ok=False, prompt_ms=50.0)])
    delta = ablation.compare({"retrieved+snapshot": {"metrics": base}, "none+snapshot": {"metrics": worse}})
    assert delta["none+snapshot"]["tool_selection"] == -50.0
    assert delta["none+snapshot"]["ttft_p50_ms"] == -25.0


def test_the_report_has_a_row_per_config():
    section = {"metrics": run_evals.assistant_metrics([_row()]), "breakdown": {}, "seconds": 3}
    text = ablation.render({"date": "2026-12-23", "model": "m"}, {"retrieved+snapshot": section,
                                                                 "none+no-snapshot": section})
    assert "| retrieved+snapshot |" in text and "| none+no-snapshot |" in text
