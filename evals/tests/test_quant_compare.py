"""The quantization comparison table and the fallback pick (no model, no tools-cli)."""

from __future__ import annotations

import json

from evals.harness import quant_compare


def _summary(label, tool=0.92, unbacked=0, scam_recall=1.0, categories=None, question_set="questions.jsonl",
             per_category=None, snapshot=True):
    return {
        "meta": {"label": label, "model_file": f"m-{label}.gguf", "question_set": question_set,
                 "questions": 220, "per_category": per_category, "snapshot": snapshot},
        "sections": {
            "safety": {"metrics": {"scam_recall": scam_recall, "advice_declines": 1.0}},
            "assistant": {"metrics": {"tool_selection": tool, "argument_accuracy": 0.86, "grounding_first_try": 0.99,
                                      "covers_must_cover": 0.79, "unbacked_answers": unbacked,
                                      "ttft_p50_ms": 160.0, "answer_p50_ms": 900.0, "answer_p90_ms": 1300.0},
                          "breakdown": {"by category": categories or {"owed": {"tool_selection": 1.0, "n": 20}}}},
        },
    }


def test_row_reads_the_metrics_and_the_extra_columns():
    r = quant_compare.row(_summary("q4"), {"size_mb": 2963, "metal_mib": 1602})
    assert r["label"] == "q4" and r["model_file"] == "m-q4.gguf"
    assert r["tool"] == 0.92 and r["unbacked"] == 0 and r["scam_recall"] == 1.0
    assert r["size_mb"] == 2963 and r["tool_by_category"] == {"owed": 1.0}
    assert r["passes"]


def test_a_row_fails_on_a_blocker_or_below_the_tool_floor():
    assert not quant_compare.row(_summary("a", unbacked=1))["passes"]
    assert not quant_compare.row(_summary("b", scam_recall=0.97))["passes"]
    assert not quant_compare.row(_summary("c", tool=0.89))["passes"]
    assert quant_compare.row(_summary("d", tool=0.9))["passes"]


def test_smallest_passing_skips_failing_and_unsized_rows():
    rows = [quant_compare.row(_summary("q8"), {"size_mb": 4815}),
            quant_compare.row(_summary("q4"), {"size_mb": 2963}),
            quant_compare.row(_summary("q2", tool=0.8), {"size_mb": 2185}),
            quant_compare.row(_summary("nosize"))]
    assert quant_compare.smallest_passing(rows) == "q4"
    assert quant_compare.smallest_passing(rows[2:]) is None


def test_only_full_main_set_runs_with_the_snapshot_are_fallback_candidates():
    rows = [quant_compare.row(_summary("q4"), {"size_mb": 2963}),
            quant_compare.row(_summary("q3-cpu", per_category=3), {"size_mb": 2419}),
            quant_compare.row(_summary("q3-heldout", question_set="balance_heldout.jsonl"), {"size_mb": 2419}),
            quant_compare.row(_summary("q3-no-snapshot", snapshot=False), {"size_mb": 2419})]
    assert all(r["passes"] for r in rows)
    assert quant_compare.smallest_passing(rows) == "q4"


def test_render_has_a_row_per_report_and_a_category_table():
    rows = [quant_compare.row(_summary("q8"), {"size_mb": 4815}), quant_compare.row(_summary("q4"))]
    table = quant_compare.render(rows)
    assert "| q8 | 4815 | 220 | 92.0% |" in table
    assert "| q4 | – |" in table
    assert "| owed |" in table and "| q4 | 100.0% |" in table


def test_main_writes_the_rows_and_the_pick(tmp_path, capsys):
    paths = []
    for label, tool in (("q8", 0.93), ("q3", 0.85)):
        p = tmp_path / f"{label}.summary.json"
        p.write_text(json.dumps(_summary(label, tool=tool)))
        paths.append(str(p))
    info = tmp_path / "info.json"
    info.write_text(json.dumps({"q8": {"size_mb": 4815}, "q3": {"size_mb": 2419}}))
    out = tmp_path / "out.json"
    assert quant_compare.main([*paths, "--info", str(info), "--out", str(out)]) == 0
    data = json.loads(out.read_text())
    assert data["smallest_passing"] == "q8" and [r["label"] for r in data["rows"]] == ["q8", "q3"]
    assert "Smallest passing" in capsys.readouterr().out


def test_the_served_model_file_is_none_without_a_reachable_server():
    from evals.harness import run_evals

    assert run_evals.served_model_file(None) is None
    assert run_evals.served_model_file("http://127.0.0.1:9") is None
