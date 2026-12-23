"""The retrieval ablation (PLAN §S5): the question set with fixed, retrieved or no few-shot
examples, with and without the money snapshot, on one llama-server.

    ./gradlew :tools-cli:installDist
    python -m evals.harness.ablation --model gemma4-e2b                  # the four default configs
    python -m evals.harness.ablation --configs retrieved+snapshot,none+no-snapshot --per-category 3

Each config runs every question through the app's tool loop (tools-cli `ask`), as run_evals does,
and is scored the same way: tool accuracy, argument accuracy, grounding, time to first token,
prefill tokens and tool calls per question. `retrieved` is word overlap over the few-shot bank (the
desktop has no EmbeddingGemma); `fixed` is the three basic examples. The configs run one after
another on the same server, so their speeds compare.

Writes evals/reports/s5/<date>-<model>-ablation[-<label>]: `.summary.json` (per config metrics and
category breakdown), `.jsonl` (one line per question per config) and a local `.md`.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
from contextlib import ExitStack
from datetime import date

from evals.generator.io import read_jsonl
from evals.harness import run_evals, scoring
from evals.harness.tools_cli import ToolsCli
from evals.spikes.server import MODELS, server_version

DEFAULT_CONFIGS = ("retrieved+snapshot", "fixed+snapshot", "none+snapshot", "retrieved+no-snapshot")
EXAMPLES = ("retrieved", "fixed", "none")

# What the table shows, in order; the rest is in the summary.
COLUMNS = ("tool_selection", "argument_accuracy", "grounding_first_try", "unbacked_answers", "covers_must_cover",
           "covers_in_text", "ttft_p50_ms", "first_prefill_tokens_mean", "tool_calls_per_question", "answer_p50_ms")


def parse_config(config: str) -> tuple[str, bool]:
    """`retrieved+snapshot` -> ("retrieved", True); `none+no-snapshot` -> ("none", False)."""
    examples, _, snapshot = config.partition("+")
    if examples not in EXAMPLES or snapshot not in ("snapshot", "no-snapshot"):
        raise ValueError(f"bad config {config!r}: <retrieved|fixed|none>+<snapshot|no-snapshot>")
    return examples, snapshot == "snapshot"


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    configs = [c.strip() for c in args.configs.split(",") if c.strip()]
    for c in configs:
        parse_config(c)
    questions = run_evals.subset(read_jsonl(run_evals.SETS / "questions.jsonl"), args.per_category)
    stem = f"{args.date}-{args.model}-ablation" + (f"-{args.label}" if args.label else "")
    run_evals.REPORTS.mkdir(parents=True, exist_ok=True)
    results: dict[str, dict] = {}
    details: list[dict] = []
    started = time.monotonic()
    with ExitStack() as stack:
        llm_url = args.llm_url or run_evals.start_server(stack, args.model)
        cli = stack.enter_context(ToolsCli(env={**os.environ, "VALO_LLM_URL": llm_url}))
        for config in configs:
            examples, snapshot = parse_config(config)
            print(f"== {config}", file=sys.stderr)
            t0 = time.monotonic()
            rows: list[dict] = []
            section = run_evals.assistant(cli, questions, rows,
                                          argparse.Namespace(examples=examples, no_snapshot=not snapshot))
            section["seconds"] = round(time.monotonic() - t0)
            results[config] = section
            details += [{"config": config, **row} for row in rows]
    meta = {
        "date": args.date, "model": args.model, "label": args.label, "questions": len(questions),
        "asked": sum(q["category"] not in run_evals.GATED for q in questions), "per_category": args.per_category,
        "configs": configs, "llama_server": server_version(), "commit": run_evals.git_commit(),
        "seconds": round(time.monotonic() - started),
    }
    summary = {"meta": meta, "configs": {c: {"metrics": s["metrics"], "breakdown": s["breakdown"],
                                             "misses": s["misses"], "seconds": s["seconds"]}
                                         for c, s in results.items()}}
    if "retrieved+snapshot" in results and len(results) > 1:
        summary["vs_retrieved_snapshot"] = compare(summary["configs"])
    report = render(meta, summary["configs"])
    (run_evals.REPORTS / f"{stem}.md").write_text(report, encoding="utf-8")
    (run_evals.REPORTS / f"{stem}.summary.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    with open(run_evals.REPORTS / f"{stem}.jsonl", "w", encoding="utf-8") as fh:
        for row in details:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")
    print(report)
    print(f"\nwrote {run_evals.REPORTS / (stem + '.md')}")
    return 0


def parse_args(argv: list[str] | None) -> argparse.Namespace:
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--model", default="gemma4-e2b", choices=sorted(MODELS))
    p.add_argument("--llm-url", help="use a running llama-server instead of starting one")
    p.add_argument("--configs", default=",".join(DEFAULT_CONFIGS),
                   help="comma-separated <retrieved|fixed|none>+<snapshot|no-snapshot>")
    p.add_argument("--per-category", type=int, help="the first N questions of each category (a subset run)")
    p.add_argument("--label")
    p.add_argument("--date", default=date.today().isoformat())
    return p.parse_args(argv)


def render(meta: dict, configs: dict[str, dict]) -> str:
    lines = [f"# Retrieval ablation: {meta['date']}, {meta['model']}", ""]
    lines += [f"- {k.replace('_', ' ')}: {v}" for k, v in meta.items() if v is not None]
    lines += ["", "| Config | " + " | ".join(c.replace("_", " ") for c in COLUMNS) + " | seconds |",
              "|---" * (len(COLUMNS) + 2) + "|"]
    for config, section in configs.items():
        m = section["metrics"]
        lines.append(f"| {config} | " + " | ".join(run_evals.fmt(m.get(c), c) for c in COLUMNS)
                     + f" | {section['seconds']} |")
    categories = sorted({cat for s in configs.values() for cat in s["breakdown"].get("by category", {})})
    if categories:
        lines += ["", "**Tool selection by category**", "",
                  "| Category | " + " | ".join(configs) + " |", "|---" * (len(configs) + 1) + "|"]
        for cat in categories:
            cells = [run_evals.fmt(s["breakdown"]["by category"].get(cat, {}).get("tool_selection"), "tool_selection")
                     for s in configs.values()]
            lines.append(f"| {cat} | " + " | ".join(cells) + " |")
    lines += ["", "Speed is this desktop's (llama-server), not the phone's. Time to first token is the first "
              "model turn's prefill; prefill tokens exclude the cached system prompt."]
    return "\n".join(lines) + "\n"


def compare(configs: dict[str, dict], base: str = "retrieved+snapshot") -> dict[str, dict]:
    """Each config's change against `base` on the headline metrics (rates in points, the rest as is)."""
    out = {}
    ref = configs[base]["metrics"]
    for config, section in configs.items():
        if config == base:
            continue
        m = section["metrics"]
        out[config] = {k: (None if m.get(k) is None or ref.get(k) is None else
                           round((m[k] - ref[k]) * (100 if k in scoring.RATES else 1), 1)) for k in COLUMNS}
    return out


if __name__ == "__main__":
    sys.exit(main())
