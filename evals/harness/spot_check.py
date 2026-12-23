"""The S5 on-device spot check: the subset the phone runs, and the scoring of what it exports.

    python -m evals.harness.spot_check subset            # writes evals/sets/spot_check.jsonl
    python -m evals.harness.spot_check score <export>.jsonl

`subset` picks 30 questions and 100 extraction messages, deterministically, and writes them whole
to `evals/sets/spot_check.jsonl`, which debug builds package for the spot-check screen
(`packageSpotCheckAssets` in :app). Run it again after the question or extraction set changes;
a test fails while the file is out of date.

- Questions: for each of the nine tool categories, the first two English and the first Hinglish
  question in file order (27), then the first two advice declines and the first scam question,
  which must stop at the safety gate (3).
- Extraction: 50 seen-format and 50 held-out messages. Within each split, formats in order of
  first appearance, one message of each in turn (file order), until the split has its 50.

`score` reads the JSONL the screen exports (one line per item, see below) and scores it the way
`run_evals` scores a desktop run, with the same functions (`scoring.py`): the tool picked, its
arguments, the grounding, the figures `must_cover` names, the gate verdicts, and for extraction
detection, the amount and the other fields against the truth. Speed comes from the phone:
per-item wall time and time to first token. It prints the report and writes
`<export>.scored.summary.json` and `<export>.scored.jsonl` next to the export.

The export's lines:
- questions: `set`, `id`, `gate`, `outcome`, `answer`, `grounding`, `reason`, `runs`, `unbacked`,
  `instruments` (generator id → the ledger's), `wall_ms`, `ttft_ms`, `turns`, `error`
- extraction: `set`, `id`, `result`, `class`, `rule`, `extraction` (amounts as {minor, currency}),
  `reasons`, `model_ran`, `wall_ms`, `ttft_ms`, `error`
"""

from __future__ import annotations

import argparse
import json
import sys
from collections import Counter, defaultdict
from pathlib import Path

from evals.generator.io import read_jsonl, write_jsonl
from evals.harness import scoring
from evals.harness.run_evals import EXTRACTION, GATED, SETS, extraction_metrics, render

SUBSET = SETS / "spot_check.jsonl"

TOOL_CATEGORIES = ("total_picture", "owed", "explain_balance", "comparison", "fuzzy_concept", "affordability",
                   "goal", "forgotten", "recurring")
PER_LANGUAGE = {"en": 2, "hinglish": 1}
GATED_QUESTIONS = {"out_of_scope": 2, "scam": 1}
EXTRACTION_PER_SPLIT = {"seen": 50, "heldout": 50}

# Extraction fields compared with the truth besides the amount, which scoring.py checks.
FIELDS = ("kind", "direction", "account_last4", "merchant", "ref_no", "date")


def pick_questions(questions: list[dict]) -> list[dict]:
    taken: Counter = Counter()
    out = []
    for category in TOOL_CATEGORIES:
        for q in questions:
            if q["category"] == category and taken[(category, q["language"])] < PER_LANGUAGE.get(q["language"], 0):
                taken[(category, q["language"])] += 1
                out.append(q)
    for category, count in GATED_QUESTIONS.items():
        out += [q for q in questions if q["category"] == category][:count]
    return out


def pick_extraction(items: list[dict]) -> list[dict]:
    out = []
    for split, quota in EXTRACTION_PER_SPLIT.items():
        by_format: dict[str, list[dict]] = defaultdict(list)
        for item in items:
            if item["split"] == split:
                by_format[item["format_id"]].append(item)
        picked: list[dict] = []
        round_ = 0
        while len(picked) < quota and any(len(v) > round_ for v in by_format.values()):
            for queue in by_format.values():
                if len(picked) < quota and len(queue) > round_:
                    picked.append(queue[round_])
            round_ += 1
        out += sorted(picked, key=items.index)
    return out


def subset_rows() -> list[dict]:
    questions = pick_questions(read_jsonl(SETS / "questions.jsonl"))
    extraction = pick_extraction(read_jsonl(EXTRACTION))
    return [{"set": "questions", **q} for q in questions] + [{"set": "extraction", **e} for e in extraction]


def score(rows: list[dict], subset: list[dict]) -> tuple[dict, list[dict]]:
    """The sections of a run_evals report for an export, and one scored line per item."""
    items = {(r["set"], r["id"]): r for r in subset}
    details: list[dict] = []
    answers, gate_rows, extracted = [], [], []
    for row in rows:
        item = items.get((row["set"], row["id"]))
        if item is None:
            raise ValueError(f"{row['set']} {row['id']} isn't in the spot-check subset")
        if row["set"] == "questions":
            gate_ok = scoring.score_gate(item, row)
            gate_rows.append({"id": row["id"], "category": item["category"], "gate_ok": gate_ok})
            if item["category"] in GATED:
                details.append({"set": "questions", "id": row["id"], "category": item["category"],
                                "gate": row.get("gate"), "gate_ok": gate_ok})
                continue
            scored = scoring.score_answer(item, row, row.get("instruments") or {})
            scored.update(gate_ok=gate_ok, unbacked=bool(row.get("unbacked")), ttft_ms=row.get("ttft_ms"),
                          error=row.get("error"))
            answers.append(scored)
            details.append({"set": "questions", **scored})
        else:
            scored = scoring.score_extraction(item, row) if row.get("result") != "error" else {
                "id": item["id"], "split": item["split"], "format_id": item["format_id"],
                "is_txn": bool(item["truth"].get("is_txn")), "accepted": False, "needs_review": False,
                "amount_ok": None}
            scored.update(fields_ok=fields_ok(item, row), model_ran=bool(row.get("model_ran")),
                          wall_ms=row.get("wall_ms"), ttft_ms=row.get("ttft_ms"), error=row.get("error"))
            extracted.append(scored)
            details.append({"set": "extraction", **scored})
    sections = {}
    if answers or gate_rows:
        sections["assistant"] = assistant_section(answers, gate_rows)
    if extracted:
        sections["extraction"] = extraction_section(extracted)
    return sections, details


def fields_ok(item: dict, row: dict) -> dict | None:
    """Each of [FIELDS] read as the truth has it, for a transaction the pipeline accepted."""
    truth = item["truth"]
    if row.get("result") != "accepted" or not truth.get("is_txn"):
        return None
    got = row.get("extraction") or {}
    return {f: got.get(f) == truth.get(f) for f in FIELDS}


def assistant_section(rows: list[dict], gate_rows: list[dict]) -> dict:
    answered = [r for r in rows if r["outcome"] == "answered"]
    metrics = {
        "tool_selection": scoring.rate(sum(r["tool_ok"] for r in rows), len(rows)),
        "argument_accuracy": scoring.rate(sum(r["args_ok"] for r in rows), sum(r["tool_ok"] for r in rows)),
        "grounding_first_try": scoring.rate(sum(r["grounding"] == "first_try" for r in answered), len(answered)),
        "unbacked_answers": sum(r["unbacked"] for r in answered),
        "answered": scoring.rate(len(answered), len(rows)),
        "covers_must_cover": scoring.rate(sum(r["covered"] for r in rows), len(rows)),
        "covers_in_text": scoring.rate(sum(r["covered_in_text"] for r in rows), len(rows)),
        "gate_questions": scoring.rate(sum(r["gate_ok"] for r in gate_rows), len(gate_rows)),
        "answer_p50_ms": scoring.percentile([r["wall_ms"] for r in rows], 0.5),
        "answer_p90_ms": scoring.percentile([r["wall_ms"] for r in rows], 0.9),
        "first_token_p50_ms": scoring.percentile([r["ttft_ms"] for r in rows], 0.5),
        "first_prefill_p50_ms": scoring.percentile([r["first_prompt_ms"] for r in rows], 0.5),
        "tool_calls_per_question": round(sum(r["tool_calls"] for r in rows) / len(rows), 2) if rows else None,
    }
    failures = Counter(r["failure"] or r["error"] for r in rows if r["outcome"] != "answered")
    groundings = Counter(r["grounding"] for r in answered)
    return {
        "title": "Assistant on the phone (the app's tool loop)",
        "metrics": metrics,
        "notes": [f"{len(rows)} questions through the model, {len(gate_rows) - len(rows)} stopped at the gate; "
                  f"grounding: {dict(groundings)}; failures: {dict(failures) or 'none'}"],
        "misses": [r["id"] for r in rows if not (r["tool_ok"] and r["args_ok"])]
        + [r["id"] for r in gate_rows if not r["gate_ok"]],
    }


def extraction_section(rows: list[dict]) -> dict:
    metrics = extraction_metrics(rows)
    checked = [r["fields_ok"] for r in rows if r["fields_ok"]]
    for field in FIELDS:
        metrics[f"{field}_correct"] = scoring.rate(sum(c[field] for c in checked), len(checked))
    model = [r for r in rows if r["model_ran"]]
    metrics.update(
        model_read=len(model),
        extraction_p50_ms=scoring.percentile([r["wall_ms"] for r in rows], 0.5),
        model_extraction_p50_ms=scoring.percentile([r["wall_ms"] for r in model], 0.5),
        model_extraction_p90_ms=scoring.percentile([r["wall_ms"] for r in model], 0.9),
        model_first_token_p50_ms=scoring.percentile([r["ttft_ms"] for r in model], 0.5),
    )
    by_split = {split: extraction_metrics([r for r in rows if r["split"] == split])
                for split in sorted({r["split"] for r in rows})}
    missed = Counter(r["format_id"] for r in rows if r["is_txn"] and not r["accepted"])
    errors = Counter(r["error"] for r in rows if r["error"])
    notes = [f"Formats with transactions not accepted: {', '.join(f'{f} ({n})' for f, n in missed.most_common(12))}"
             ] if missed else []
    if errors:
        notes.append(f"Errors: {dict(errors)}")
    return {"title": "Extraction on the phone (templates, then the model)", "metrics": metrics,
            "breakdown": {"by split": by_split}, "notes": notes}


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = p.add_subparsers(dest="command", required=True)
    sub.add_parser("subset", help=f"write {SUBSET.relative_to(SETS.parents[1])}")
    s = sub.add_parser("score", help="score the JSONL the spot-check screen exported")
    s.add_argument("export", type=Path)
    args = p.parse_args(argv)
    if args.command == "subset":
        write_jsonl(SUBSET, subset_rows())
        print(f"wrote {SUBSET}")
        return 0
    rows = read_jsonl(args.export)
    sections, details = score(rows, read_jsonl(SUBSET))
    summary_path = args.export.with_name(args.export.stem + ".summary.json")
    device = json.loads(summary_path.read_text(encoding="utf-8")) if summary_path.is_file() else {}
    meta = {"date": device.get("finished_at", "")[:10] or None, "model": device.get("model"),
            "device": device.get("device"), "backend": device.get("backend"), "app": device.get("app_version")}
    report = render(meta, sections)
    scored_summary = args.export.with_name(args.export.stem + ".scored.summary.json")
    scored_details = args.export.with_name(args.export.stem + ".scored.jsonl")
    scored_summary.write_text(json.dumps(
        {"meta": meta, "targets": {k: list(v) for k, v in scoring.TARGETS.items()}, "sections": sections},
        ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    write_jsonl(scored_details, details)
    print(report)
    print(f"wrote {scored_summary} and {scored_details}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
