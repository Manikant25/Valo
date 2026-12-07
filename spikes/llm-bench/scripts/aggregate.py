#!/usr/bin/env python3
"""Summarises llm-bench runs (median, min and max over runs) into summary.json.

Usage: aggregate.py <dir with *-runN.json files from run_bench.sh>

Each metric is first reduced within a run (for example the median of the 3 warm questions or of
the 6 extraction messages) and then summarised across runs.
"""
import glob
import json
import os
import re
import statistics
import sys


def summary(values):
    values = [v for v in values if v is not None]
    if not values:
        return None
    return {
        "median": round(statistics.median(values), 2),
        "min": round(min(values), 2),
        "max": round(max(values), 2),
        "n": len(values),
    }


def load_runs(directory):
    runs = {}
    for path in sorted(glob.glob(os.path.join(directory, "*-run[0-9]*.json"))):
        if path.endswith(".host.json"):
            continue
        with open(path) as f:
            run = json.load(f)
        host_path = path[: -len(".json")] + ".host.json"
        if os.path.exists(host_path):
            with open(host_path) as f:
                run["host"] = json.load(f)
        bs_path = path[: -len(".json")] + ".batterystats.txt"
        if os.path.exists(bs_path):
            with open(bs_path, errors="replace") as f:
                run["batterystats"] = f.read()
        runs.setdefault((run["suite"], run["backend"]), []).append(run)
    return runs


def memory(runs):
    return {
        "peak_rss_mb": summary([r["memory"]["peakRssMb"] for r in runs]),
        "peak_pss_mb": summary([r["memory"]["peakPssMb"] for r in runs]),
        "peak_pss_anon_mb": summary([r["memory"]["peakPssAnonMb"] for r in runs]),
        "peak_pss_file_mb": summary([r["memory"]["peakPssFileMb"] for r in runs]),
        "vm_hwm_mb": summary([r["memory"]["vmHwmMb"] for r in runs]),
        "host_dumpsys_peak_total_pss_mb": summary(
            [r["host"]["host_peak_total_pss_kb"] / 1024 for r in runs if r.get("host", {}).get("host_peak_total_pss_kb")]
        ),
        "graphics_mb_max_snapshot": summary(
            [max((s["graphicsMb"] for s in r["memory"]["snapshots"]), default=0) for r in runs]
        ),
    }


def median_of(turns, key):
    values = [t[key] for t in turns if t.get(key) is not None]
    return statistics.median(values) if values else None


def llm(runs):
    ok = [r for r in runs if r.get("llm")]
    res = [r["llm"] for r in ok]

    def extraction(constrained, key):
        out = []
        for r in res:
            turns = [e["turn"] for e in r["extractions"] if e["constrained"] == constrained and e["turn"]["totalMs"] > 0]
            out.append(median_of(turns, key))
        return summary(out)

    def accuracy(constrained):
        correct = total = valid = count = 0
        for r in res:
            for e in r["extractions"]:
                if e["constrained"] == constrained:
                    correct += e["score"]["fieldsCorrect"]
                    total += e["score"]["fieldsTotal"]
                    valid += e["score"]["validJson"]
                    count += 1
        return {"fields_correct": correct, "fields_total": total, "valid_json": valid, "messages": count}

    return {
        "runs_ok": len(ok),
        "errors": [r["error"].splitlines()[0] for r in runs if r.get("error")],
        "load_ms": summary([r["loadMs"] for r in res]),
        "warmup_ms": summary([r["warmupMs"] for r in res]),
        "cold_prompt_tokens": summary([r["coldPrompt"]["runtimePrefillTokens"] for r in res]),
        "cold_ttft_ms": summary([r["coldPrompt"]["ttftMs"] for r in res]),
        "cold_ttft_runtime_ms": summary([r["coldPrompt"]["runtimeTtftMs"] for r in res]),
        "prefill_tokens_per_s_runtime": summary([r["coldPrompt"]["runtimePrefillTokensPerSecond"] for r in res]),
        "prefix_prefill_ms": summary([r["prefixPrefillMs"] for r in res]),
        "warm_ttft_ms": summary([median_of(r["warmPrompts"], "ttftMs") for r in res]),
        "decode_tokens": summary([r["decode"]["runtimeDecodeTokens"] or r["decode"]["chunks"] for r in res]),
        "decode_tokens_per_s_wall": summary([r["decode"]["decodeTokensPerSecond"] for r in res]),
        "decode_tokens_per_s_runtime": summary([r["decode"]["runtimeDecodeTokensPerSecond"] for r in res]),
        "extraction_constrained_ms": extraction(True, "totalMs"),
        "extraction_free_ms": extraction(False, "totalMs"),
        "extraction_constrained_accuracy": accuracy(True),
        "extraction_free_accuracy": accuracy(False),
        "memory": memory(ok),
    }


def batterystats_mah(text, uid):
    if not text or not uid:
        return None, None
    app = int(uid) - 10000
    capacity = re.search(r"Capacity: ([\d.]+)", text)
    mah = None
    for pattern in (rf"UID u0a{app}: ([\d.]+)", rf"Uid u0a{app}: ([\d.]+)"):
        m = re.search(pattern, text)
        if m:
            mah = float(m.group(1))
            break
    return mah, float(capacity.group(1)) if capacity else None


def battery(runs):
    ok = [r for r in runs if r.get("battery")]
    rows = []
    for r in ok:
        b = r["battery"]
        mah, capacity = batterystats_mah(r.get("batterystats"), r.get("host", {}).get("uid"))
        rows.append({
            "wall_s": (b["after"]["elapsedMs"] - b["before"]["elapsedMs"]) / 1000,
            "cpu_s": (b["after"]["processCpuMs"] - b["before"]["processCpuMs"]) / 1000,
            "charge_counter_delta_mah": (b["before"]["chargeCounterUah"] - b["after"]["chargeCounterUah"]) / 1000,
            "level_delta_pct": b["before"]["levelPct"] - b["after"]["levelPct"],
            "plugged_flag_before": b["before"]["plugged"],
            "batterystats_app_mah": mah,
            "batterystats_capacity_mah": capacity,
            "batterystats_pct_of_capacity": round(100 * mah / capacity, 3) if mah and capacity else None,
            "temp_rise_c": b["after"]["temperatureC"] - b["before"]["temperatureC"],
            "question_median_s": statistics.median(
                [(q["toolCall"]["totalMs"] + q["answer"]["totalMs"]) / 1000 for q in b["questions"]]
            ),
            "tool_call_ttft_median_ms": statistics.median([q["toolCall"]["ttftMs"] for q in b["questions"]]),
        })
    out = {"runs_ok": len(ok), "errors": [r["error"].splitlines()[0] for r in runs if r.get("error")], "per_run": rows}
    for key in rows[0] if rows else []:
        if key != "plugged_flag_before":
            out[key] = summary([row[key] for row in rows])
    out["memory"] = memory(ok)
    return out


def embed(runs):
    ok = [r for r in runs if r.get("embed")]
    res = [r["embed"] for r in ok]
    return {
        "runs_ok": len(ok),
        "errors": [r["error"].splitlines()[0] for r in runs if r.get("error")],
        "dimensions": res[0]["dimensions"] if res else None,
        "load_ms": summary([r["loadMs"] for r in res]),
        "embed_1000_one_by_one_ms": summary([r["oneByOneMs"] for r in res]),
        "embed_1000_batched_ms": summary([r["batchMs"] for r in res]),
        "nn_top1": [f'{r["top1Hits"]}/{r["queries"]}' for r in res],
        "nn_top5": [f'{r["top5Hits"]}/{r["queries"]}' for r in res],
        "examples": res[0]["examples"] if res else [],
        "memory": memory(ok),
    }


def main():
    directory = sys.argv[1]
    runs = load_runs(directory)
    first = next(iter(runs.values()))[0]
    out = {"device": first["device"], "runtime": first["runtime"], "results": {}}
    for (suite, backend), group in sorted(runs.items()):
        handler = {"llm": llm, "battery": battery, "embed": embed}[suite]
        out["results"][f"{suite}-{backend}"] = {"model": group[0]["model"], "model_bytes": group[0]["modelBytes"],
                                               **handler(group)}
    with open(os.path.join(directory, "summary.json"), "w") as f:
        json.dump(out, f, indent=2, ensure_ascii=False)
        f.write("\n")
    print(json.dumps(out["results"], indent=2, ensure_ascii=False)[:6000])


if __name__ == "__main__":
    main()
