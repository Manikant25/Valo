"""The #41 device-run driver's pure parts: targets, the sweep plan, Macrobenchmark's JSON, the tables."""

from __future__ import annotations

from evals.harness import device_perf as dp


def test_cold_start_target_depends_on_ram():
    assert dp.meminfo_total_mb("MemTotal:       11522132 kB\nMemFree: 1 kB\n") == 11252
    assert dp.meminfo_total_mb("nothing") is None
    assert dp.cold_start_target_ms(11252) == 1500
    assert dp.cold_start_target_ms(3700) == 2500  # A "4 GB" phone.
    assert dp.cold_start_target_ms(None) == 1500


def test_packages_per_flavor():
    assert dp.package("play") == "com.manikant.valo"
    assert dp.package("full") == "com.manikant.valo.full"


def test_perf_config_becomes_string_extras():
    extras = dp.PerfConfig(name="t1", backend="gpu", model="m.litertlm", mtp="off", cool_s=60).extras()
    pairs = dict(zip(extras[1::3], extras[2::3]))
    assert set(extras[0::3]) == {"--es"}
    assert pairs == {"out": "t1", "count": "20", "backend": "gpu", "mtp": "off", "delayS": "0", "coolS": "60",
                     "gapMs": "0", "start": "warm", "grammar": "on", "backlog": "off", "path": "chat", "warmupMs": "0", "contextReady": "on", "mode": "questions", "model": "m.litertlm"}
    assert "model" not in dp.PerfConfig(name="t2").extras()


def test_sweep_varies_mtp_only_on_gpu():
    plan = dp.sweep_plan(["cpu", "gpu", "npu"], [None, "other q4.litertlm"], ["on", "off"], count=20, cool_s=120,
                         stamp="s")
    names = [c.name for c in plan]
    assert names == [
        "sweep-s-cpu-default-model", "sweep-s-gpu-default-model-mtpon", "sweep-s-gpu-default-model-mtpoff",
        "sweep-s-npu-default-model",
        "sweep-s-cpu-other_q4", "sweep-s-gpu-other_q4-mtpon", "sweep-s-gpu-other_q4-mtpoff", "sweep-s-npu-other_q4",
    ]
    assert {c.cool_s for c in plan} == {120}
    assert plan[4].model == "other q4.litertlm"
    assert [c.mtp for c in dp.sweep_plan(["gpu"], [None], ["default"], count=1, cool_s=0, stamp="s")] == ["default"]


MACRO = {
    "benchmarks": [
        {"name": "startupBaselineProfile", "className": "com.manikant.valo.benchmarks.StartupBenchmark",
         "metrics": {"timeToInitialDisplayMs": {"minimum": 400, "maximum": 600, "median": 480.5},
                     "timeToFullDisplayMs": {"median": 900.0}}},
        {"name": "startupNoCompilation", "className": "com.manikant.valo.benchmarks.StartupBenchmark",
         "metrics": {"timeToInitialDisplayMs": {"median": 1900.0}}},
        {"name": "homeScroll", "className": "com.manikant.valo.benchmarks.ScrollBenchmark",
         "sampledMetrics": {"frameDurationCpuMs": {"P50": 4.1, "P90": 7.9, "P95": 9.0, "P99": 14.2},
                            "frameOverrunMs": {"P50": -10.0, "P90": -4.5, "P99": 3.0}}},
        {"name": "firstToken", "className": "com.manikant.valo.benchmarks.ChatFirstTokenBenchmark",
         "metrics": {"ValoChatFirstTokenFirstMs": {"median": 1234.0}, "ValoChatAnswerFirstMs": {"median": 9000.0}}},
    ],
}


def test_macrobenchmark_json_becomes_rows_and_tables():
    rows = dp.benchmark_results(MACRO)
    assert rows[0] == {"test": "startupBaselineProfile", "class": "StartupBenchmark", "timeToInitialDisplayMs": 480.5,
                       "timeToFullDisplayMs": 900.0}
    assert rows[2]["frameDurationCpuMs_p90"] == 7.9
    assert "frameDurationCpuMs_p95" not in rows[2]

    headers, startup = dp.startup_table(rows, 1500)
    assert headers[-1] == "target < 1500 ms"
    assert startup == [["startupBaselineProfile", "480", "900", "met"], ["startupNoCompilation", "1,900", "-", "-"]]
    assert dp.startup_table(rows, 400)[1][0][-1] == "MISSED"

    assert dp.scroll_table(rows)[1] == [["homeScroll", "4.1", "7.9", "14.2", "-10.0", "-4.5", "3.0"]]
    assert dp.first_token_table(rows)[1] == [["firstToken", "1,234", "9,000"]]


def test_perf_summary_row_and_render():
    summary = {
        "name": "thermal-auto", "backend": "GPU", "model_file": "m.litertlm", "load_ms": 6768,
        "metrics": {"questions": 20, "tool_selection": 0.95, "argument_accuracy": 1.0, "ttft_p50_ms": 4639,
                    "ttft_p90_ms": 5302, "total_p50_ms": 10025, "decode_tok_s_p50": 34.7, "decode_tok_s_min": 21.5,
                    "slowdown": {"decode_tok_s_last5_over_first5": 1.1},
                    "thermal": {"status_max": 0, "headroom_max": 0.91, "battery_temp_max_c": 35.6,
                                "plugged_any": True}},
    }
    row = dp.perf_row(summary)
    assert row[:7] == ["thermal-auto", "GPU", "m.litertlm", "6,768", 20, "95%", "100%"]
    assert row[-2:] == ["yes", ""]
    failed = dp.perf_row({"name": "sweep-npu", "error": "Model didn't load", "config": {"backend": "npu"}})
    assert failed[1] == "npu" and failed[-1] == "Model didn't load" and failed[5] == "-"

    table = dp.render(["a", "bb"], [["x", 1], ["yyy", 22]]).splitlines()
    assert table == ["a   | bb", "----+---", "x   | 1 ", "yyy | 22"]


def test_summary_reads_a_folder(tmp_path, capsys):
    import json

    (tmp_path / "x-benchmarkData.json").write_text(json.dumps(MACRO))
    (tmp_path / "check.json").write_text(json.dumps({"ram_mb": 3700}))
    (tmp_path / "run.summary.json").write_text(json.dumps({"name": "run", "metrics": {"questions": 3}}))
    dp.cmd_summary(tmp_path)
    out = capsys.readouterr().out
    assert "target < 2500 ms" in out and "homeScroll" in out and "firstToken" in out and "run" in out


def _summary(first: float | None, total: float | None) -> dict:
    stages = {}
    if first is not None:
        stages["first_answer_ms"] = {"n": 20, "p50": first, "p90": first * 2}
    if total is not None:
        stages["total_ms"] = {"n": 20, "p50": total, "p90": total * 2}
    return {"metrics": {"stages": stages}}


def test_guard_passes_within_tolerance_and_fails_past_it():
    baseline = _summary(2_000, 4_000)
    ok, rows = dp.guard(_summary(2_200, 3_000), baseline)
    assert ok
    assert [r[-1] for r in rows] == ["ok", "ok"]
    assert rows[0][3] == "+10%"

    ok, rows = dp.guard(_summary(2_400, 4_000), baseline)
    assert not ok
    assert rows[0][-1] == "REGRESSED"


def test_guard_fails_without_the_numbers():
    ok, rows = dp.guard(_summary(None, 4_000), _summary(2_000, 4_000))
    assert not ok
    assert rows[0][-1] == "no data"


def test_stage_table_lists_known_stages_in_order():
    summary = {"metrics": {"stages": {"tool_ms": {"n": 3, "p50": 4.0, "p90": 9.0},
                                      "first_answer_ms": {"n": 3, "p50": 2500.0, "p90": 3100.0},
                                      "unknown_ms": {"n": 1, "p50": 1.0, "p90": 1.0}}}}
    headers, rows = dp.stage_table(summary)
    assert headers == ["stage", "key", "n", "p50", "p90"]
    assert [r[1] for r in rows] == ["first_answer_ms", "tool_ms"]
    assert rows[0][3] == "2,500"


def test_extract_mode_reaches_the_app():
    extras = dp.PerfConfig(name="extract-auto", count=60, mode="extract").extras()
    assert extras[extras.index("mode") + 1] == "extract"
    assert dp.PerfConfig(name="t").extras()[-1] == "questions"


def test_extraction_table_and_lines():
    summary = {"extraction": {
        "extractions": 40,
        "outcomes": {"parsed": 38, "invalid": 1, "timeout": 1, "cancelled": 0, "error": 0},
        "stages": {"fork_ms": {"n": 40, "p50": 2100.0, "p90": 7900.0},
                   "total_ms": {"n": 40, "p50": 18000.0, "p90": 24000.0},
                   "unknown_ms": {"n": 1, "p50": 1, "p90": 1}},
        "slowdown": {"fork_ms_last5_over_first5": 3.1, "total_ms_last5_over_first5": None},
    }}
    headers, rows = dp.extraction_table(summary)
    assert headers[0] == "extraction part"
    assert [r[1] for r in rows] == ["total_ms", "fork_ms"]
    assert rows[1][3] == "2,100"
    lines = dp.extraction_lines(summary)
    assert "parsed 38, invalid 1, timeout 1" in lines and "cancelled" not in lines
    assert "fork_ms 3.1" in lines and "total_ms -" in lines
    assert dp.extraction_table({}) == (headers, [])


def test_summary_prints_a_folder_s_extractions(tmp_path, capsys):
    (tmp_path / "extract-auto-1.summary.json").write_text(
        '{"name": "extract-auto-1", "metrics": {"questions": 0}, '
        '"extraction": {"extractions": 2, "outcomes": {"parsed": 2}, '
        '"stages": {"ttft_ms": {"n": 2, "p50": 900.0, "p90": 1200.0}}, "slowdown": {}}}')
    dp.cmd_summary(tmp_path)
    out = capsys.readouterr().out
    assert "turn: first token" in out and "extractions: 2 (parsed 2)" in out



def _extract_run(p50, p90, parsed=60, total=60):
    return {"config": {"mode": "extract"},
            "extraction": {"extractions": total, "outcomes": {"parsed": parsed, "timeout": total - parsed},
                           "stages": {"total_ms": {"n": total, "p50": p50, "p90": p90}}}}


def test_extraction_guard_checks_times_and_parsed_share():
    baseline = _extract_run(3_500, 6_000)
    ok, rows = dp.guard_extraction(_extract_run(3_800, 6_500), baseline)
    assert ok and [r[-1] for r in rows] == ["ok", "ok", "ok"]

    ok, rows = dp.guard_extraction(_extract_run(4_200, 6_000), baseline)
    assert not ok and rows[0][-1] == "REGRESSED" and rows[0][3] == "+20%"

    ok, rows = dp.guard_extraction(_extract_run(3_500, 6_000, parsed=58), baseline)
    assert not ok and rows[2][-1] == "REGRESSED"

    ok, rows = dp.guard_extraction({"config": {"mode": "extract"}}, baseline)
    assert not ok and rows[0][-1] == "no data"


def test_guard_picks_the_baseline_by_the_run(tmp_path, capsys):
    run = tmp_path / "extract.summary.json"
    run.write_text(__import__("json").dumps(_extract_run(2_500, 4_000)))
    assert dp.cmd_guard(run, None) == 0
    assert "extraction total_ms p50" in capsys.readouterr().out
    assert dp.is_extraction_run(_extract_run(1, 1)) and not dp.is_extraction_run(_summary(1, 1))


def test_committed_extraction_baseline_passes_its_own_guard():
    import json
    baseline = json.loads(dp.EXTRACTION_BASELINE.read_text())
    assert dp.is_extraction_run(baseline)
    assert dp.guard_extraction(baseline, baseline)[0]
