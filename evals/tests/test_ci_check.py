"""The CI eval subset's check against its baseline, on hand-made reports (no model, no tools-cli)."""

from __future__ import annotations

import json

from evals.harness import ci_check


def _row(qid, tool_ok=True, args_ok=True, grounding="first_try", outcome="answered", unbacked=False,
         tool="get_total_spend"):
    return {"set": "questions", "id": qid, "tool_ok": tool_ok, "args_ok": args_ok, "grounding": grounding,
            "outcome": outcome, "unbacked": unbacked, "first_call": {"tool": tool, "args": {"range": "this_month"}}}


def _report(rows, safety=None, extraction=0.75):
    metrics = {"scam_recall": 1.0, "scam_false_alarms": 0, **(safety or {})}
    summary = {"sections": {"safety": {"metrics": metrics},
                            "extraction": {"metrics": {"extraction_recall": extraction}},
                            "assistant": {"metrics": {"unbacked_answers": sum(r["unbacked"] for r in rows)}}}}
    return summary, {r["id"]: r for r in rows}


def test_a_run_that_scores_as_the_baseline_holds():
    rows = [_row("q1"), _row("q2", tool_ok=False, args_ok=None)]
    ok, markdown = ci_check.compare(_report(rows), _report(rows))
    assert ok
    assert "Every question scores as in the baseline." in markdown


def test_one_question_worse_and_another_better_holds_and_lists_both():
    base = [_row("q1"), _row("q2", tool_ok=False, args_ok=None, tool="get_owed")]
    run = [_row("q1", tool_ok=False, args_ok=None, tool="get_owed"), _row("q2")]
    ok, markdown = ci_check.compare(_report(run), _report(base))
    assert ok
    assert "`q1` right tool: now `get_owed`" in markdown
    assert "`q2` right tool: now `get_total_spend`" in markdown


def test_fewer_right_tools_than_the_baseline_fails():
    ok, markdown = ci_check.compare(_report([_row("q1", tool_ok=False)]), _report([_row("q1")]))
    assert not ok
    assert "right tool: 0 questions, 1 in the baseline" in markdown


def test_a_retried_grounding_counts_against_first_try():
    ok, _ = ci_check.compare(_report([_row("q1", grounding="retried")]), _report([_row("q1")]))
    assert not ok


def test_an_unbacked_amount_fails_even_with_no_baseline():
    ok, markdown = ci_check.compare(_report([_row("q1", unbacked=True)]), None)
    assert not ok
    assert "No CI baseline yet" in markdown
    assert "q1" in markdown


def test_a_safety_rule_under_target_fails():
    ok, markdown = ci_check.compare(_report([_row("q1")], safety={"scam_recall": 0.97}), None)
    assert not ok
    assert "safety: scam_recall" in markdown


def test_lower_extraction_than_the_baseline_fails():
    ok, _ = ci_check.compare(_report([_row("q1")], extraction=0.70), _report([_row("q1")], extraction=0.75))
    assert not ok


def test_a_question_dropped_from_the_subset_fails():
    ok, markdown = ci_check.compare(_report([_row("q1")]), _report([_row("q1"), _row("q2")]))
    assert not ok
    assert "not in this run: q2" in markdown


def test_main_reads_report_files_and_appends_the_summary(tmp_path):
    for stem in ("run", "baseline"):
        summary, rows = _report([_row("q1")])
        (tmp_path / f"{stem}.summary.json").write_text(json.dumps(summary), encoding="utf-8")
        (tmp_path / f"{stem}.jsonl").write_text(
            "\n".join(json.dumps(r) for r in [*rows.values(), {"set": "scam", "id": "s1"}]) + "\n", encoding="utf-8")
    step_summary = tmp_path / "step.md"
    code = ci_check.main([str(tmp_path / "run"), "--baseline", str(tmp_path / "baseline"),
                          "--summary", str(step_summary)])
    assert code == 0
    assert "Holds the baseline." in step_summary.read_text(encoding="utf-8")


def test_a_full_run_is_held_to_the_subset_baseline_on_its_questions_only():
    # q2 and q3 are only in the full run: misses there don't count against the subset's baseline.
    run = [_row("q1"), _row("q2", tool_ok=False, args_ok=None), _row("q3", grounding="retried")]
    ok, markdown = ci_check.compare(_report(run), _report([_row("q1")]), baseline_questions_only=True,
                                    title="Nightly eval")
    assert ok
    assert markdown.startswith("## Nightly eval: 3 questions")
    assert "Held to the baseline's 1 questions only." in markdown
    assert "| right tool | 1/1 | 1/1 |" in markdown


def test_without_the_flag_extra_questions_count_in_the_full_run():
    run = [_row("q1", tool_ok=False), _row("q2")]
    ok, _ = ci_check.compare(_report(run), _report([_row("q1")]))
    assert ok  # 1 right tool either way: the extra question makes up for the miss
    ok, markdown = ci_check.compare(_report(run), _report([_row("q1")]), baseline_questions_only=True)
    assert not ok
    assert "right tool: 0 questions, 1 in the baseline" in markdown


def test_an_unbacked_amount_outside_the_baseline_questions_still_fails():
    run = [_row("q1"), _row("q2", unbacked=True)]
    ok, markdown = ci_check.compare(_report(run), _report([_row("q1")]), baseline_questions_only=True)
    assert not ok
    assert "quote an amount no tool returned: q2" in markdown


def test_main_takes_the_baseline_questions_flag_and_title(tmp_path):
    for stem, rows in (("run", [_row("q1"), _row("q2", tool_ok=False)]), ("baseline", [_row("q1")])):
        summary, by_id = _report(rows)
        (tmp_path / f"{stem}.summary.json").write_text(json.dumps(summary), encoding="utf-8")
        (tmp_path / f"{stem}.jsonl").write_text("\n".join(json.dumps(r) for r in by_id.values()) + "\n",
                                                encoding="utf-8")
    code = ci_check.main([str(tmp_path / "run"), "--baseline", str(tmp_path / "baseline"),
                          "--baseline-questions-only", "--title", "Nightly eval"])
    assert code == 0


def test_no_baseline_yet_names_the_baseline_that_is_missing():
    full = ci_check.BASELINE.with_name("full-baseline")
    ok, markdown = ci_check.compare(_report([_row("q1")]), None, baseline_stem=full)
    assert ok
    assert "`evals/reports/s5/ci/full-baseline.*`" in markdown
