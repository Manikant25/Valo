"""Run the real-life chat benchmark (#271) through the app's tool loop and write a dated report.

    ./gradlew :tools-cli:installDist
    python3 -m evals.harness.real_life_build --check        # the set matches the personas
    python3 -m evals.harness.real_life --port 8961          # starts llama-server, runs every question
    python3 -m evals.harness.real_life --llm-url http://127.0.0.1:8961 --label pr
    python3 -m evals.harness.real_life --only rl-time-01,rl-stat-01 --label phone
    python3 -m evals.harness.real_life --rescore evals/reports/s5/<stem>.jsonl   # new scorer or set, same answers

Each question of evals/sets/real_life.jsonl is asked the way the app asks it (tools-cli `ask`: the
gate, the prompt with its snapshot and retrieved examples, the tool loop, grounding), on the
persona's ledger on the set's pinned day. A follow-up's earlier turns are asked first and passed
on as the chat history, as the app does. The last turn's answer is scored by real_life_scoring:
right, honest decline, silent wrong or error.

The report goes to evals/reports/s5/<date>-real-life[-<label>]: `.summary.json` (counts and rates
overall, per family and per supported_today; the failure patterns; latency), `.jsonl` (one line
per question with its answer and calls), `.csv` (the per-question table) and a local `.md` view
(the repo ignores Markdown). Latency is this Mac's llama-server: tool pick is the first model turn
of the scored question, answer is the whole question.
"""

from __future__ import annotations

import argparse
import csv
import json
import os
import platform
import sys
import time
from collections import Counter
from contextlib import ExitStack
from datetime import date
from pathlib import Path

from evals.generator.io import read_jsonl
from evals.harness import answer_shape
from evals.harness import real_life_scoring as S
from evals.harness.run_evals import git_commit, served_model_file
from evals.harness.scoring import percentile
from evals.harness.tools_cli import ToolsCli
from evals.spikes.server import MODELS, llama_server, server_version

EVALS = Path(__file__).resolve().parents[1]
SET = EVALS / "sets" / "real_life.jsonl"
REPORTS = EVALS / "reports" / "s5"
FAMILIES = ("time", "statistics", "money_in", "filters", "comparisons", "accounts_plans", "follow_ups", "controls")


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    items = read_jsonl(args.set)
    if args.only:
        wanted = set(args.only.split(","))
        items = [i for i in items if i["id"] in wanted]
    stem = f"{args.date}-real-life" + (f"-{args.label}" if args.label else "")
    REPORTS.mkdir(parents=True, exist_ok=True)
    if args.rescore:
        return rescore(args.rescore, items)
    started_at = time.strftime("%Y-%m-%d %H:%M:%S")
    started = time.monotonic()
    with ExitStack() as stack:
        url = args.llm_url or start_server(stack, args.model, args.port, stem)
        model_file = served_model_file(url)
        cli = stack.enter_context(ToolsCli(env={**os.environ, "VALO_LLM_URL": url}))
        rows = [run_item(cli, item, i, len(items)) for i, item in enumerate(items, 1)]
    meta = {
        "date": args.date, "label": args.label, "model": args.model, "model_file": model_file,
        "llama_server": server_version(), "set": args.set.name, "questions": len(items),
        "today": items[0]["today"] if items else None, "started": started_at,
        "wall_s": round(time.monotonic() - started), "commit": git_commit(),
        "machine": f"{platform.system()} {platform.machine()}", "load_before": args.load_note,
        "server": "llama-server -np 1 -c 8192 -ngl 99 --jinja --reasoning off --temp 0 --seed 42",
    }
    summary = summarise(meta, items, rows)
    write(stem, summary, items, rows)
    print(render(summary, rows))
    print(f"\nwrote {REPORTS / stem}.{{summary.json,jsonl,csv,md}}")
    return 0


def parse_args(argv: list[str] | None) -> argparse.Namespace:
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--model", default="gemma4-e2b", choices=sorted(MODELS))
    p.add_argument("--llm-url", help="use a running llama-server instead of starting one")
    p.add_argument("--port", type=int, default=8961, help="port for the llama-server this starts")
    p.add_argument("--set", type=Path, default=SET)
    p.add_argument("--only", help="comma-separated question ids")
    p.add_argument("--label", help="added to the report's name")
    p.add_argument("--date", default=date.today().isoformat())
    p.add_argument("--load-note", help="the Mac's load before the run (uptime), for the report")
    p.add_argument("--rescore", type=Path, help="score a report's answers again with the set and scorer as they are")
    return p.parse_args(argv)


def start_server(stack: ExitStack, model: str, port: int, stem: str) -> str:
    log = REPORTS / f"llama-server-{stem}.log"
    stack.enter_context(llama_server(MODELS[model], port=port, parallel=1, ctx_per_slot=8192, log_path=log))
    return f"http://127.0.0.1:{port}"


def run_item(cli: ToolsCli, item: dict, i: int, n: int) -> dict:
    history: list[dict] = []
    earlier = []
    asked: dict = {}
    for turn, question in enumerate(item["turns"]):
        asked = cli.request("ask", persona=item["persona"], question=question, today=item["today"],
                            history=history, examples="retrieved", snapshot=True)
        answer = asked.get("answer") or ""
        if turn < len(item["turns"]) - 1:
            earlier.append({"question": question, "answer": answer, "calls": [r["call"] for r in asked.get("runs", [])],
                            "wall_ms": asked.get("wall_ms")})
        history.append({"question": question, "answer": answer})
    scored = S.classify(item, asked)
    turns = asked.get("turns") or []
    row = {
        "id": item["id"], "persona": item["persona"], "family": item["family"],
        "supported_today": item["supported_today"], "asked": item["asked"], "question": item["turns"][-1],
        "turns": len(item["turns"]), **scored,
        "pattern": S.pattern(item, scored) if scored["outcome"] != S.RIGHT else None,
        "answer": asked.get("answer"), "gate": asked.get("gate"), "grounding": asked.get("grounding"),
        "tool_pick_ms": turns[0].get("wall_ms") if turns else None,
        "answer_ms": asked.get("wall_ms"),
        "thread_ms": (asked.get("wall_ms") or 0) + sum(e["wall_ms"] or 0 for e in earlier),
        "model_turns": len(turns), "earlier_turns": earlier,
        "runs": [{"status": r.get("status"), "call": r["call"]} for r in asked.get("runs", [])],
        "outcome_reason": asked.get("reason"), "ask_outcome": asked.get("outcome"),
        "expected": [v["label"] for v in item["expected"]["variants"]][:3] or [item["expected"]["note"]],
        # Length, time to first word, tone and Markdown of the last answer (#274).
        "shape": answer_shape.shape(asked, item["turns"][-1]),
    }
    print(f"  [{i}/{n}] {item['id']} {row['outcome']}: {row['why']}", file=sys.stderr)
    return row


def summarise(meta: dict, items: list[dict], rows: list[dict]) -> dict:
    by_family = {f: S.tally([r for r in rows if r["family"] == f]) for f in FAMILIES if any(r["family"] == f for r in rows)}
    by_support = {s: S.tally([r for r in rows if r["supported_today"] == s]) for s in ("yes", "partly", "no")
                  if any(r["supported_today"] == s for r in rows)}
    wrong = [r for r in rows if r["outcome"] == S.SILENT]
    patterns = Counter(r["pattern"] for r in wrong)
    examples = {}
    for r in wrong:
        examples.setdefault(r["pattern"], {"id": r["id"], "question": r["question"], "answer": r["answer"]})
    substitutions = Counter(S.substitution(r) for r in wrong)
    sub_examples: dict = {}
    for r in wrong:
        sub_examples.setdefault(S.substitution(r), {"id": r["id"], "question": r["question"], "answer": r["answer"]})
    whys = Counter(r["why"] for r in rows if r["outcome"] != S.RIGHT)
    false_no_data = [r["id"] for r in rows if r["outcome"] == S.DECLINE and "no data when there is" in r["why"]]
    tools_used = Counter(c["tool"] for r in rows for c in r["calls"][:1])
    latency = {
        "tool_pick_p50_ms": percentile([r["tool_pick_ms"] for r in rows if r["tool_pick_ms"]], 0.5),
        "tool_pick_p90_ms": percentile([r["tool_pick_ms"] for r in rows if r["tool_pick_ms"]], 0.9),
        "answer_p50_ms": percentile([r["answer_ms"] for r in rows if r["answer_ms"]], 0.5),
        "answer_p90_ms": percentile([r["answer_ms"] for r in rows if r["answer_ms"]], 0.9),
        "answer_max_ms": max((r["answer_ms"] or 0 for r in rows), default=None),
    }
    return {
        "meta": meta,
        "overall": S.tally(rows),
        "by_family": by_family,
        "by_supported_today": by_support,
        "silent_wrong_substitutions": [{"substitution": k, "count": c, "example": sub_examples[k]}
                                       for k, c in substitutions.most_common()],
        "silent_wrong_patterns": [{"pattern": p, "count": c, "example": examples[p]} for p, c in patterns.most_common()],
        "reasons": dict(whys.most_common()),
        "declines_claiming_no_data": false_no_data,
        "first_tool": dict(tools_used.most_common()),
        "latency": latency,
    }


def rescore(path: Path, items: list[dict]) -> int:
    """Scores a report's stored answers again: for a scorer or set change that needs no new answers."""
    by_id = {i["id"]: i for i in items}
    summary_path = path.with_name(path.name.removesuffix(".jsonl") + ".summary.json")
    meta = json.loads(summary_path.read_text(encoding="utf-8"))["meta"]
    rows = []
    for old in read_jsonl(path):
        item = by_id[old["id"]]
        asked = {"outcome": old["ask_outcome"], "reason": old["outcome_reason"], "answer": old["answer"],
                 "runs": old["runs"]}
        scored = S.classify(item, asked)
        rows.append({**old, **scored, "pattern": S.pattern(item, scored) if scored["outcome"] != S.RIGHT else None,
                     "asked": item["asked"], "expected": [v["label"] for v in item["expected"]["variants"]][:3]
                     or [item["expected"]["note"]]})
    meta = {**meta, "rescored": True}
    write(path.name.removesuffix(".jsonl"), summarise(meta, items, rows), items, rows)
    print(render(summarise(meta, items, rows), rows))
    return 0


CSV_FIELDS = ["id", "persona", "family", "supported_today", "asked", "turns", "question", "outcome", "why",
              "pattern", "answer", "tool_pick_ms", "answer_ms", "thread_ms"]


def write(stem: str, summary: dict, items: list[dict], rows: list[dict]) -> None:
    (REPORTS / f"{stem}.summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1) + "\n",
                                                  encoding="utf-8")
    with open(REPORTS / f"{stem}.jsonl", "w", encoding="utf-8") as fh:
        for r in rows:
            fh.write(json.dumps(r, ensure_ascii=False) + "\n")
    with open(REPORTS / f"{stem}.csv", "w", encoding="utf-8", newline="") as fh:
        w = csv.DictWriter(fh, fieldnames=CSV_FIELDS + ["calls"], extrasaction="ignore", lineterminator="\n")
        w.writeheader()
        for r in rows:
            w.writerow({**r, "calls": json.dumps(r["calls"], ensure_ascii=False)})
    (REPORTS / f"{stem}.md").write_text(render(summary, rows), encoding="utf-8")


def render(summary: dict, rows: list[dict]) -> str:
    def line(name: str, t: dict) -> str:
        return (f"| {name} | {t['n']} | " + " | ".join(f"{t[o]} ({(t[o + '_rate'] or 0):.0%})" for o in S.OUTCOMES)
                + " |")
    m = summary["meta"]
    out = [f"# Real-life chat benchmark: {m['date']}, {m['model']}", ""]
    out += [f"- {k.replace('_', ' ')}: {v}" for k, v in m.items() if v is not None]
    head = ["| | n | right | honest decline | silent wrong | error |", "|---|---|---|---|---|---|"]
    out += ["", "## Overall", "", *head, line("all", summary["overall"])]
    out += ["", "## By family", "", *head, *[line(f, t) for f, t in summary["by_family"].items()]]
    out += ["", "## By supported today", "", *head, *[line(s, t) for s, t in summary["by_supported_today"].items()]]
    out += ["", "## Silent-wrong substitutions (asked → range or tool used)", "", "| n | substitution | example |",
            "|---|---|---|"]
    for p in summary["silent_wrong_substitutions"]:
        ex = p["example"]
        out.append(f"| {p['count']} | {p['substitution']} | {ex['id']}: \"{ex['question']}\" → "
                   f"\"{(ex['answer'] or '').replace(chr(10), ' ')[:140]}\" |")
    out += ["", "## Silent-wrong patterns", "", "| n | pattern | example |", "|---|---|---|"]
    for p in summary["silent_wrong_patterns"]:
        ex = p["example"]
        out.append(f"| {p['count']} | {p['pattern']} | {ex['id']}: \"{ex['question']}\" → "
                   f"\"{(ex['answer'] or '').replace(chr(10), ' ')[:140]}\" |")
    out += ["", "## Latency (this Mac)", ""] + [f"- {k}: {v}" for k, v in summary["latency"].items()]
    out += ["", "## Per question", "", "| id | family | asked | outcome | why | tool pick ms | answer ms |",
            "|---|---|---|---|---|---|---|"]
    for r in rows:
        out.append(f"| {r['id']} | {r['family']} | {r['asked']} | {r['outcome']} | {r['why']} | "
                   f"{r['tool_pick_ms']} | {r['answer_ms']} |")
    return "\n".join(out) + "\n"


if __name__ == "__main__":
    sys.exit(main())
