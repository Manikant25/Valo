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
        spec = run.get("speculativeDecoding", "default")
        runs.setdefault((run["suite"], run["backend"], run["model"], spec), []).append(run)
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
        "host_min_mem_available_mb": summary(
            [r["host"]["min_mem_available_kb"] / 1024 for r in runs if r.get("host", {}).get("min_mem_available_kb")]
        ),
    }


def device_state(runs):
    """Thermal, battery and memory state before and after each run, as sampled by run_bench.sh."""
    rows = []
    for r in runs:
        host = r.get("host", {})
        if "before" in host and "after" in host:
            b, a = host["before"], host["after"]
            rows.append({
                "run": r["run"],
                "thermal_status": [b["thermal_status"], a["thermal_status"]],
                "ap_temp_c": [b["ap_temp_c"], a["ap_temp_c"]],
                "skin_temp_c": [b["skin_temp_c"], a["skin_temp_c"]],
                "battery_temp_c": [b["battery_temp_c"], a["battery_temp_c"]],
                "battery_level_pct": [b["battery_level_pct"], a["battery_level_pct"]],
                "usb_powered": b["usb_powered"],
                "mem_available_mb_before": round(b["mem_available_kb"] / 1024),
            })
    return rows


def median_of(turns, key):
    values = [t[key] for t in turns if t.get(key) is not None]
    return statistics.median(values) if values else None


def cold(run):
    """A load with nothing in the runtime's cache dir (emptied on purpose, or never filled)."""
    return run.get("cacheCleared") or run.get("cacheBytesBefore") == 0


def load_split(runs, load_ms):
    return {
        "load_ms_cold": summary([load_ms(r) for r in runs if cold(r)]),
        "load_ms_warm": summary([load_ms(r) for r in runs if not cold(r)]),
    }


def load(runs):
    ok = [r for r in runs if r.get("load")]
    return {
        "runs_ok": len(ok),
        "errors": [r["error"].splitlines()[0] for r in runs if r.get("error")],
        "load_ms": summary([r["load"]["loadMs"] for r in ok]),
        **load_split(ok, lambda r: r["load"]["loadMs"]),
        "first_turn_ms": summary([r["load"]["firstTurn"]["totalMs"] for r in ok]),
        "cache_bytes_before": [r.get("cacheBytesBefore") for r in runs],
        "memory": memory(ok),
    }


def decode(runs):
    ok = [r for r in runs if r.get("decode")]
    res = [r["decode"] for r in ok]
    out = {
        "runs_ok": len(ok),
        "errors": [r["error"].splitlines()[0] for r in runs if r.get("error")],
        "turn_errors": [e.splitlines()[0] for r in res for e in r["errors"]],
        "load_ms": summary([r["loadMs"] for r in res]),
    }
    for label in ("fresh", "forked"):
        turns = [r[label] for r in res if r[label]["totalMs"] > 0]
        out[f"{label}_ttft_ms"] = summary([t["ttftMs"] for t in turns])
        out[f"{label}_decode_tokens"] = summary([t["runtimeDecodeTokens"] or t["chunks"] for t in turns])
        out[f"{label}_decode_tokens_per_s_wall"] = summary([t["decodeTokensPerSecond"] for t in turns])
        out[f"{label}_decode_tokens_per_s_runtime"] = summary([t["runtimeDecodeTokensPerSecond"] for t in turns])
    out["memory"] = memory(ok)
    return out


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
        **load_split(ok, lambda r: r["llm"]["loadMs"]),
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
    # A drain number only means something off the cable: on USB or AC the fuel gauge mostly shows
    # charging (the charge counter rises), whatever `dumpsys battery unplug` tells the system.
    charging = [
        row["charge_counter_delta_mah"] < 0
        or bool(r.get("host", {}).get("before", {}).get("usb_powered"))
        or bool(r.get("host", {}).get("before", {}).get("ac_powered"))
        for r, row in zip(ok, rows)
    ]
    out = {
        "runs_ok": len(ok),
        "errors": [r["error"].splitlines()[0] for r in runs if r.get("error")],
        "charging_during_run": charging,
        "drain_valid": bool(rows) and not any(charging),
        "per_run": rows,
    }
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


def first_line(text):
    return text.splitlines()[0] if text else text


def engine(runs):
    """The engine checks (#72, #77): each check's outcome per run, timings summarised across runs."""
    ok = [r for r in runs if r.get("engine")]
    res = [r["engine"] for r in ok]
    out = {
        "runs_ok": len(ok),
        "errors": [first_line(r["error"]) for r in runs if r.get("error")],
        "check_errors": [first_line(e) for r in res for e in r["errors"]],
    }
    choices = [r["choice"] for r in res if r.get("choice")]
    if choices:
        out["choice"] = {
            "backend_per_run": [c["choice"]["backend"] for c in choices],
            "attempts_per_run": [c["choice"]["attempts"] for c in choices],
            "load_ms": summary([c["loadMs"] for c in choices]),
        }
    fallback = {}
    for case in (c for r in res for c in r.get("fallback") or []):
        row = fallback.setdefault(case["name"], {
            "gpu_model_file": case["gpuModelFile"], "fell_back_to_cpu": [], "gpu_attempt": [],
            "gpu_remembered_as_failed": [], "store_after": [], "second_load_gpu_attempt": [], "load_ms": [],
            "errors": [],
        })
        row["fell_back_to_cpu"].append(case["fellBackToCpu"])
        row["gpu_attempt"].append(case["gpuAttempt"])
        row["gpu_remembered_as_failed"].append(case["gpuRememberedAsFailed"])
        row["store_after"].append(case["storeAfter"])
        second = case.get("secondLoad") or {}
        row["second_load_gpu_attempt"].append(next((a for a in second.get("attempts", []) if a["backend"] == "gpu"), None))
        row["load_ms"].append(case["loadMs"])
        if case.get("error"):
            row["errors"].append(case["error"])
    for row in fallback.values():
        row["load_ms"] = summary(row["load_ms"])
    if fallback:
        out["fallback"] = fallback
    cancel = {}
    for check in (c for r in res for c in r.get("cancel") or []):
        row = cancel.setdefault(check["backend"], {"load_ms": [], "per_n": {}, "fork_cancel": [], "unload_after_cancel": [],
                                                   "unload_during_turn": [], "errors": []})
        row["load_ms"].append(check["loadMs"])
        for s in check["summaries"]:
            n = row["per_n"].setdefault(str(s["afterChunks"]), {"run_medians_ms": [], "max_ms": [], "reps": 0,
                                                               "not_confirmed": 0, "follow_up_failed": 0,
                                                               "later_follow_ups_failed": 0,
                                                               "fork_after_cancel_failed": 0, "reps_with_errors": 0})
            if s["cancelToEndMs"]:
                n["run_medians_ms"].append(s["cancelToEndMs"]["median"])
                n["max_ms"].append(s["cancelToEndMs"]["max"])
            for key, src in (("reps", "reps"), ("not_confirmed", "notConfirmed"),
                             ("follow_up_failed", "followUpFailed"),
                             ("later_follow_ups_failed", "laterFollowUpsFailed"),
                             ("fork_after_cancel_failed", "forkAfterCancelFailed"),
                             ("reps_with_errors", "repsWithErrors")):
                n[key] += s.get(src, 0)
        row["rep_errors"] = sorted({first_line(e) for rep in check["reps"] for e in rep["errors"]})
        row["fork_cancel"].append(check.get("forkCancel"))
        row["unload_after_cancel"].append(check.get("unloadAfterCancel"))
        row["unload_during_turn"].append(check.get("unloadDuringTurn"))
        row["errors"] += check["errors"]
    for row in cancel.values():
        row["load_ms"] = summary(row["load_ms"])
        for n in row["per_n"].values():
            n["cancel_to_end_ms"] = summary(n.pop("run_medians_ms"))
            n["max_ms"] = max(n["max_ms"], default=None)
    if cancel:
        out["cancel"] = cancel
    tokens = {}
    for check in (c for r in res for c in r.get("tokens") or []):
        row = tokens.setdefault(check["backend"], {"cases": {}, "fork_starts_at_parent_count": [],
                                                   "parent_unchanged_by_fork": [], "errors": []})
        for case in check["cases"]:
            c = row["cases"].setdefault(case["label"], {"matches": [], "difference": [], "before_after_expected": []})
            c["matches"].append(case["matches"])
            c["difference"].append(case["difference"])
            c["before_after_expected"].append([case["before"], case["after"], case["expectedAfter"]])
        row["fork_starts_at_parent_count"].append(check["forkStartsAtParentCount"])
        row["parent_unchanged_by_fork"].append(check["parentUnchangedByFork"])
        row["errors"] += check["errors"]
    if tokens:
        out["tokens"] = tokens
    mtp = {}
    for case in (c for r in res for c in r.get("mtp") or []):
        row = mtp.setdefault(case["name"], {"backend": [], "speculative_decoding": [], "errors": [],
                                            "decode_tokens_per_s_wall": [], "decode_tokens_per_s_runtime": []})
        row["backend"].append((case.get("choice") or {}).get("backend"))
        row["speculative_decoding"].append((case.get("choice") or {}).get("speculativeDecoding"))
        row["errors"] += case["errors"]
        decode = next((t for t in case["turns"] if t["label"] == "decode" and t["totalMs"] > 0), None)
        row["decode_tokens_per_s_wall"].append(decode["decodeTokensPerSecond"] if decode else None)
        row["decode_tokens_per_s_runtime"].append(decode["runtimeDecodeTokensPerSecond"] if decode else None)
    for row in mtp.values():
        for key in ("decode_tokens_per_s_wall", "decode_tokens_per_s_runtime"):
            row[key] = summary(row[key])
    if mtp:
        out["mtp"] = mtp
    arm = [r["crashArm"] for r in res if r.get("crashArm")]
    verify = [r["crashVerify"] for r in res if r.get("crashVerify")]
    if arm or verify:
        out["crash_marker"] = {"arm": arm, "verify": verify}
    out["memory"] = memory([r for r in ok if r.get("memory")])
    return out


DEFAULT_MODELS = {
    "load": "gemma-4-E2B-it.litertlm",
    "decode": "gemma-4-E2B-it.litertlm",
    "llm": "gemma-4-E2B-it.litertlm",
    "battery": "gemma-4-E2B-it.litertlm",
    "embed": "embeddinggemma-2-text-270m.litertlm",
    "engine": "gemma-4-E2B-it.litertlm",
}


def runs_without_result(directory):
    """Runs that left only the host's record: the app crashed, timed out or was stopped."""
    missing = []
    for path in sorted(glob.glob(os.path.join(directory, "*-run[0-9]*.host.json"))):
        if not os.path.exists(path[: -len(".host.json")] + ".json"):
            with open(path) as f:
                host = json.load(f)
            missing.append({"run": os.path.basename(path)[: -len(".host.json")], "status": host["status"],
                            "host_peak_total_pss_mb": round(host["host_peak_total_pss_kb"] / 1024),
                            "min_mem_available_mb": round(host.get("min_mem_available_kb", 0) / 1024)})
    return missing


def main():
    directory = sys.argv[1]
    runs = load_runs(directory)
    first = next(iter(runs.values()))[0]
    out = {"device": first["device"], "runtime": first["runtime"], "results": {}}
    for (suite, backend, _, spec), group in sorted(runs.items()):
        handler = {"load": load, "decode": decode, "llm": llm, "battery": battery, "embed": embed,
                   "engine": engine}[suite]
        # The engine suite picks its backends per check; the file's backend is only a label.
        key = suite if suite == "engine" else f"{suite}-{backend}"
        if group[0]["model"].replace("-gpu.", ".") != DEFAULT_MODELS.get(suite):
            key += "-" + group[0]["model"].removesuffix(".litertlm")
        if spec != "default":
            key += f"-spec-{spec}"
        out["results"][key] = {"model": group[0]["model"], "model_bytes": group[0]["modelBytes"],
                               "speculative_decoding": spec, "model_info": group[0].get("modelInfo"),
                               **handler(group), "device_state": device_state(group)}
    out["runs_without_result"] = runs_without_result(directory)
    with open(os.path.join(directory, "summary.json"), "w") as f:
        json.dump(out, f, indent=2, ensure_ascii=False)
        f.write("\n")
    print(json.dumps(out["results"], indent=2, ensure_ascii=False)[:6000])


if __name__ == "__main__":
    main()
