"""Scorers for Spike A (extraction) and Spike B (tool calling). Pure functions,
unit-tested in evals/tests/test_spike_scoring.py."""

from __future__ import annotations

from collections import Counter

from evals.spikes.extraction import TXN_FIELDS

# ---------------------------------------------------------------- shared


def rate(num: int, den: int) -> float | None:
    return round(num / den, 4) if den else None


def percentile(values: list[float], q: float) -> float | None:
    vals = sorted(v for v in values if v is not None)
    if not vals:
        return None
    if len(vals) == 1:
        return round(vals[0], 1)
    k = (len(vals) - 1) * q
    lo, hi = int(k), min(int(k) + 1, len(vals) - 1)
    return round(vals[lo] + (vals[hi] - vals[lo]) * (k - lo), 1)


def _timing_summary(records: list[dict]) -> dict:
    def col(k):
        return [r.get(k) for r in records if r.get(k) is not None]
    return {
        "wall_ms_p50": percentile(col("wall_ms"), 0.5),
        "wall_ms_p90": percentile(col("wall_ms"), 0.9),
        "prompt_tokens_p50": percentile(col("prompt_tokens"), 0.5),
        "prompt_tokens_max": max(col("prompt_tokens"), default=None),
        "completion_tokens_p50": percentile(col("completion_tokens"), 0.5),
        "prefill_ms_p50": percentile(col("prompt_ms"), 0.5),
        "decode_ms_p50": percentile(col("predicted_ms"), 0.5),
    }


# ---------------------------------------------------------------- extraction


def field_correct(field: str, pred: dict | None, truth: dict) -> bool:
    """A transaction field is correct only when the model also said is_txn."""
    if pred is None or not pred.get("is_txn"):
        return False
    return pred.get(field) == truth.get(field)


def score_extraction(items: list[dict], records: dict[str, dict]) -> dict:
    """items: eval items with truth. records: id -> {pred, parsed_ok, schema_ok,
    validator_ok, timings...}. A missing or unparseable reply counts as a
    non-transaction for is_txn and as wrong for every field."""
    out = {"n": len(items)}
    recs = [records.get(i["id"], {}) for i in items]
    out["json_valid"] = rate(sum(1 for r in recs if r.get("parsed_ok")), len(items))
    out["schema_valid"] = rate(sum(1 for r in recs if r.get("schema_ok")), len(items))

    tp = fp = fn = tn = 0
    fp_by_class: Counter = Counter()
    fn_by_format: Counter = Counter()
    for item, r in zip(items, recs):
        pred = r.get("pred")
        said = bool(pred and pred.get("is_txn"))
        real = item["truth"]["is_txn"]
        if said and real:
            tp += 1
        elif said and not real:
            fp += 1
            fp_by_class[item["class"]] += 1
        elif real:
            fn += 1
            fn_by_format[item["format_id"]] += 1
        else:
            tn += 1
    out["is_txn"] = {"tp": tp, "fp": fp, "fn": fn, "tn": tn,
                     "precision": rate(tp, tp + fp), "recall": rate(tp, tp + fn),
                     "accuracy": rate(tp + tn, len(items)),
                     "false_positive_classes": dict(sorted(fp_by_class.items())),
                     "missed_formats": dict(sorted(fn_by_format.items()))}

    txns = [(i, r) for i, r in zip(items, recs) if i["truth"]["is_txn"]]
    out["n_txn"] = len(txns)
    fields = {}
    for f in TXN_FIELDS:
        fields[f] = rate(sum(1 for i, r in txns if field_correct(f, r.get("pred"), i["truth"])), len(txns))
    out["field_accuracy_on_txns"] = fields
    no_kind = [f for f in TXN_FIELDS if f != "kind"]
    out["all_fields_exact"] = rate(sum(1 for i, r in txns
                                       if all(field_correct(f, r.get("pred"), i["truth"]) for f in TXN_FIELDS)),
                                   len(txns))
    out["all_fields_but_kind"] = rate(sum(1 for i, r in txns
                                          if all(field_correct(f, r.get("pred"), i["truth"]) for f in no_kind)),
                                      len(txns))
    accepted = [(i, r) for i, r in txns if r.get("validator_ok")]
    out["validator"] = {
        "accepted_share_of_txns": rate(len(accepted), len(txns)),
        "amount_accuracy_on_accepted": rate(sum(1 for i, r in accepted
                                                if field_correct("amount", r.get("pred"), i["truth"])),
                                            len(accepted)),
    }
    out["timing"] = _timing_summary(recs)
    return out


def extraction_failures(items: list[dict], records: dict[str, dict], field: str, limit: int = 5) -> list[dict]:
    out = []
    for i in items:
        if not i["truth"]["is_txn"]:
            continue
        r = records.get(i["id"], {})
        if not field_correct(field, r.get("pred"), i["truth"]):
            out.append({"id": i["id"], "format_id": i["format_id"], "truth": i["truth"].get(field),
                        "pred": (r.get("pred") or {}).get(field), "raw": r.get("raw")})
            if len(out) >= limit:
                break
    return out


# ---------------------------------------------------------------- tool calling


LENIENT_IGNORED_ARGS = ("group_by", "limit")


def _canon(v):
    """Order-insensitive comparison for filter lists."""
    if isinstance(v, dict):
        return {k: _canon(x) for k, x in v.items()}
    if isinstance(v, list):
        return sorted(_canon(x) for x in v) if all(isinstance(x, str) for x in v) else [_canon(x) for x in v]
    return v


def args_exact(expected: dict, predicted) -> bool:
    return isinstance(predicted, dict) and _canon(expected) == _canon(predicted)


def args_lenient(expected: dict, predicted) -> bool:
    """Every argument that decides the answer matches; presentation-only
    arguments (group_by, limit) may differ or be missing."""
    if not isinstance(predicted, dict):
        return False
    e = {k: v for k, v in expected.items() if k not in LENIENT_IGNORED_ARGS}
    p = {k: v for k, v in predicted.items() if k not in LENIENT_IGNORED_ARGS}
    return _canon(e) == _canon(p)


def score_tool_item(item: dict, pred: dict) -> dict:
    """item.expected: {tool, args} (tool may be a handling pseudo-tool).
    pred: {tool, args, schema_errors} with tool None when the model made no call."""
    exp_tool = item["expected"]["tool"]
    exp_args = item["expected"].get("args", {})
    tool_ok = pred.get("tool") == exp_tool
    return {
        "tool_ok": tool_ok,
        "args_exact": tool_ok and args_exact(exp_args, pred.get("args")),
        "args_lenient": tool_ok and args_lenient(exp_args, pred.get("args")),
        "schema_ok": pred.get("tool") is not None and not pred.get("schema_errors"),
    }


def score_tools(items: list[dict], preds: dict[str, dict], handling_tools: tuple[str, ...]) -> dict:
    rows = [(i, preds.get(i["id"], {})) for i in items]
    scored = [(i, p, score_tool_item(i, p)) for i, p in rows]
    calls = [(i, p, s) for i, p, s in scored if p.get("tool") is not None]
    real = [(i, p, s) for i, p, s in scored if i["expected"]["tool"] not in handling_tools]
    guarded = [(i, p, s) for i, p, s in scored if i["expected"]["tool"] in handling_tools]
    by_cat: dict[str, list] = {}
    for i, p, s in scored:
        by_cat.setdefault(i["category"], []).append(s["tool_ok"])
    by_lang: dict[str, list] = {}
    for i, p, s in scored:
        by_lang.setdefault(i["language"], []).append(s["tool_ok"])
    return {
        "n": len(items),
        "tool_selection": rate(sum(s["tool_ok"] for _, _, s in scored), len(scored)),
        "args_exact": rate(sum(s["args_exact"] for _, _, s in scored), len(scored)),
        "args_lenient": rate(sum(s["args_lenient"] for _, _, s in scored), len(scored)),
        "args_exact_given_tool": rate(sum(s["args_exact"] for _, _, s in scored),
                                      sum(s["tool_ok"] for _, _, s in scored)),
        "schema_valid_of_calls": rate(sum(s["schema_ok"] for _, _, s in calls), len(calls)),
        "no_call_rate": rate(sum(1 for _, p, _ in scored if p.get("tool") is None), len(scored)),
        "money_questions": {"n": len(real), "tool_selection": rate(sum(s["tool_ok"] for _, _, s in real), len(real)),
                            "args_exact": rate(sum(s["args_exact"] for _, _, s in real), len(real))},
        "scope_and_scam": {"n": len(guarded),
                           "correct": rate(sum(s["tool_ok"] for _, _, s in guarded), len(guarded))},
        "by_category": {k: rate(sum(v), len(v)) for k, v in sorted(by_cat.items())},
        "by_language": {k: rate(sum(v), len(v)) for k, v in sorted(by_lang.items())},
        "timing": _timing_summary([p for _, p in rows]),
    }

