"""The LLM-value report (PLAN §S5, PROJECT §10 "LLM value"): what the model adds over the app
without it.

    ./gradlew :tools-cli:installDist
    python -m evals.harness.llm_value --model gemma4-e2b
    python -m evals.harness.llm_value --questions-from evals/reports/s5/<date>-gemma4-e2b-ablation.jsonl

**Extraction.** Every message of the extraction set and of generator v1's four inboxes goes through
the app's ingest pipeline twice (tools-cli `extract`): templates only, and templates then the LLM
extractor on llama-server for what the templates leave waiting for the model, its answer validated
as the app's background model work does. A transaction is *captured* when it is accepted into the
ledger with the truth's amount, direction, account and date. The model's value is the extra
transactions captured; its cost the errors it adds (a wrong reading or a non-transaction accepted)
and the messages it still leaves for review. Each message runs on a pipeline of its own, so the
model gets no same-sender examples: the app's first run on a new phone, its hardest case.

**Questions.** Lite mode is the app with the model off (`AssistantRuntime` resting): the chat
answers no open question (it fails with MODEL_UNAVAILABLE), and the safety gate still stops scam
and advice questions on rules. The S3 screens still show some answers: a question whose expected
call is one a lite screen shows ([LITE_SCREENS]) counts as answerable in lite mode, an upper bound
since the user has to find the screen. Chat answers a question *correctly* when it picks the
expected tool with the expected arguments, gives the figures the question must cover and every
number in the answer is backed.

Writes evals/reports/s5/<date>-<model>-llm-value[-<label>]: `.summary.json`, `.jsonl` (one line
per message the model was asked about, and per question) and a local `.md`.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
from collections import Counter
from contextlib import ExitStack
from datetime import date
from pathlib import Path

from evals.generator.io import read_jsonl
from evals.harness import run_evals, scoring
from evals.harness.tools_cli import ToolsCli
from evals.spikes.server import MODELS, server_version

V1 = run_evals.EVALS / "fixtures" / "v1"
# The v1 inboxes the extraction value is measured on: the four rupee personas, as when it was first
# reported (the traveller came later, #202).
V1_INBOXES = ("salaried", "freelancer", "student", "family")

# The calls a lite screen (S3: home, Owed, dues, recurring, refunds, avoidable costs, goals, the
# coverage meter) shows without the model: tool -> the arguments it shows, None for any.
LITE_SCREENS: dict[str, list[dict] | None] = {
    "get_safe_to_spend": [{}],
    "get_owed": [{}],
    "get_upcoming_dues": None,
    "get_recurring": [{}],
    "get_pending_refunds": [{}],
    "get_avoidable_costs": None,
    "get_goal_status": None,
    "get_unexplained_outflows": [{"range": "this_month"}],
    # Home: the month spent, by channel and by category.
    "get_total_spend": [{"range": "this_month", "view": "spent"},
                        {"range": "this_month", "view": "spent", "group_by": "channel"},
                        {"range": "this_month", "view": "spent", "group_by": "category"}],
}


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    stem = f"{args.date}-{args.model}-llm-value" + (f"-{args.label}" if args.label else "")
    run_evals.REPORTS.mkdir(parents=True, exist_ok=True)
    questions = read_jsonl(run_evals.SETS / "questions.jsonl")
    details: list[dict] = []
    started = time.monotonic()
    with ExitStack() as stack:
        llm_url = args.llm_url or run_evals.start_server(stack, args.model)
        cli = stack.enter_context(ToolsCli(env={**os.environ, "VALO_LLM_URL": llm_url}))
        sources = {"extraction set": read_jsonl(run_evals.EXTRACTION)}
        if not args.no_v1:
            sources["v1 inboxes"] = [m for p in V1_INBOXES for m in read_jsonl(V1 / p / "messages.jsonl")]
        extraction = {}
        for name, items in sources.items():
            t0 = time.monotonic()
            pairs = extract_both(cli, items[: args.limit] if args.limit else items)
            extraction[name] = {**extraction_value(pairs), "seconds": round(time.monotonic() - t0)}
            # Only the messages the model saw, or that read differently: the rest are the templates' alone.
            details += [{"set": name, "templates": t, "with_model": m} for t, m in pairs
                        if m["model_asked"] or t != m]
            print(f"  {name}: {extraction[name]['with_model']['captured']} captured with the model, "
                  f"{extraction[name]['templates']['captured']} without", file=sys.stderr)
        gated_ok = {q["id"]: scoring.score_gate(q, {"gate": cli.gate(q["question"])["verdict"]})
                    for q in questions if q["category"] in run_evals.GATED}
        if args.questions_from:
            rows = question_rows(Path(args.questions_from), args.config)
            t_questions = None
        else:
            t0 = time.monotonic()
            rows = []
            run_evals.assistant(cli, questions, rows, argparse.Namespace(examples="retrieved", no_snapshot=False))
            rows = [{k: v for k, v in r.items() if k != "set"} for r in rows]
            t_questions = round(time.monotonic() - t0)
    value = question_value(questions, rows, gated_ok)
    value["seconds"] = t_questions
    details += [{"set": "questions", **r} for r in rows]
    meta = {
        "date": args.date, "model": args.model, "label": args.label, "llama_server": server_version(),
        "commit": run_evals.git_commit(), "questions_from": args.questions_from,
        "seconds": round(time.monotonic() - started),
    }
    summary = {"meta": meta, "extraction": extraction, "questions": value}
    report = render(meta, extraction, value)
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
    p.add_argument("--questions-from", help="score the questions from a run_evals or ablation .jsonl "
                                            "instead of asking them again")
    p.add_argument("--config", default="retrieved+snapshot", help="the ablation config to take questions from")
    p.add_argument("--no-v1", action="store_true", help="the extraction set only, not generator v1's inboxes")
    p.add_argument("--limit", type=int, help="the first N messages of each source (a subset run)")
    p.add_argument("--label")
    p.add_argument("--date", default=date.today().isoformat())
    return p.parse_args(argv)


def extract_both(cli: ToolsCli, items: list[dict]) -> list[tuple[dict, dict]]:
    """Each message scored with templates only and with templates then the model."""
    pairs = []
    for i, item in enumerate(items, 1):
        fields = {"text": item["text"], "sender": item["sender"], "received_at": item["received_at"],
                  "channel": item["channel"], "message_id": item["id"]}
        templates = scoring.score_extraction(item, cli.request("extract", **fields))
        with_model = scoring.score_extraction(item, cli.request("extract", **fields, model=True))
        pairs.append((templates, with_model))
        if with_model["model_asked"]:
            print(f"  [{i}/{len(items)}] {item['id']} {item.get('format_id')}: "
                  f"{'captured' if with_model['correct'] else 'not captured'}", file=sys.stderr)
    return pairs


def _side(rows: list[dict]) -> dict:
    txns = [r for r in rows if r["is_txn"]]
    accepted = [r for r in rows if r["accepted"]]
    captured = sum(bool(r["correct"]) for r in txns)
    wrong = sum(not r["correct"] for r in accepted)
    return {
        "captured": captured,
        "capture_rate": scoring.rate(captured, len(txns)),
        "accepted_wrong": wrong,
        "precision": scoring.rate(len(accepted) - wrong, len(accepted)),
        "transactions_in_review": sum(r["needs_review"] for r in txns),
        "review_rate": scoring.rate(sum(r["needs_review"] for r in txns), len(txns)),
    }


def extraction_value(pairs: list[tuple[dict, dict]]) -> dict:
    """What the model adds to the templates on one set of messages (pairs from [extract_both])."""
    templates = [t for t, _ in pairs]
    with_model = [m for _, m in pairs]
    asked = [m for m in with_model if m["model_asked"]]
    extra = [m for t, m in pairs if m["correct"] and not t["correct"]]
    added_errors = [m for t, m in pairs if m["accepted"] and not m["correct"] and not (t["accepted"] and not t["correct"])]
    lost = [m for t, m in pairs if t["correct"] and not m["correct"]]
    return {
        "messages": len(pairs),
        "transactions": sum(t["is_txn"] for t in templates),
        "templates": _side(templates),
        "with_model": _side(with_model),
        "model_asked": len(asked),
        "model_asked_transactions": sum(m["is_txn"] for m in asked),
        "extra_captured": len(extra),
        "errors_added": len(added_errors),
        "lost": len(lost),
        "model_p50_ms": scoring.percentile([m["model_ms"] for m in asked], 0.5),
        "model_p90_ms": scoring.percentile([m["model_ms"] for m in asked], 0.9),
        "extra_by_format": dict(Counter(m["format_id"] for m in extra).most_common()),
        "errors_by_format": dict(Counter(m["format_id"] for m in added_errors).most_common()),
        "still_missed_by_format": dict(Counter(m["format_id"] for m in with_model
                                               if m["is_txn"] and not m["correct"]).most_common()),
        "errors_added_ids": [m["id"] for m in added_errors],
    }


def on_lite_screen(expected: dict) -> bool:
    """Whether a lite screen shows the result of the question's expected call."""
    tool = expected.get("tool")
    if tool not in LITE_SCREENS:
        return False
    shown = LITE_SCREENS[tool]
    args = scoring.normalise_args(expected.get("args", {}))
    return shown is None or args in [scoring.normalise_args(a) for a in shown]


def correct(row: dict) -> bool:
    return (row["outcome"] == "answered" and row["tool_ok"] and row["args_ok"] and row["covered"]
            and not row.get("unbacked"))


def question_value(questions: list[dict], rows: list[dict], gated_ok: dict[str, bool]) -> dict:
    """Lite mode against chat on the question set; `rows` are run_evals' scored open questions."""
    by_id = {q["id"]: q for q in questions}
    open_ids = [r["id"] for r in rows]
    chat = {r["id"]: correct(r) for r in rows}
    screen = {i: on_lite_screen(by_id[i]["expected"]) for i in open_ids}
    categories: dict[str, dict] = {}
    for i in open_ids:
        cat = categories.setdefault(by_id[i]["category"], {"n": 0, "lite_screens": 0, "chat_correct": 0})
        cat["n"] += 1
        cat["lite_screens"] += screen[i]
        cat["chat_correct"] += chat[i]
    n = len(open_ids)
    chat_correct = sum(chat.values())
    return {
        "open_questions": n,
        "gated_questions": len(gated_ok),
        "gated_stopped_by_rules": sum(gated_ok.values()),
        "lite_chat_answered": 0,
        "lite_screens_upper_bound": sum(screen.values()),
        "chat_answered": sum(r["outcome"] == "answered" for r in rows),
        "chat_correct": chat_correct,
        "chat_correct_rate": scoring.rate(chat_correct, n),
        "extra_vs_lite_chat": chat_correct,
        "extra_vs_lite_screens": sum(chat[i] and not screen[i] for i in open_ids),
        "screen_only": sum(screen[i] and not chat[i] for i in open_ids),
        "by_category": categories,
    }


def question_rows(path: Path, config: str) -> list[dict]:
    """Scored open questions from a run_evals or ablation details file (the given config's)."""
    rows = [r for r in read_jsonl(path) if r.get("set", "questions") == "questions" and "tool_ok" in r]
    if any("config" in r for r in rows):
        rows = [r for r in rows if r.get("config") == config]
    return [{k: v for k, v in r.items() if k not in ("set", "config")} for r in rows]


def render(meta: dict, extraction: dict, questions: dict) -> str:
    lines = [f"# LLM-value report: {meta['date']}, {meta['model']}", ""]
    lines += [f"- {k.replace('_', ' ')}: {v}" for k, v in meta.items() if v is not None]
    lines += ["", "## Extraction: templates only vs templates + the LLM extractor", "",
              "| Set | Messages | Transactions | Captured (templates) | Captured (+ LLM) | Extra captured "
              "| Errors added | Lost | Model asked | Still in review (+ LLM) | Model p50 |",
              "|---|---|---|---|---|---|---|---|---|---|---|"]
    for name, v in extraction.items():
        t, m = v["templates"], v["with_model"]
        lines.append(f"| {name} | {v['messages']} | {v['transactions']} | {t['captured']} ({t['capture_rate']:.1%}) "
                     f"| {m['captured']} ({m['capture_rate']:.1%}) | {v['extra_captured']} | {v['errors_added']} "
                     f"| {v['lost']} | {v['model_asked']} | {m['transactions_in_review']} "
                     f"| {run_evals.fmt(v['model_p50_ms'], 'model_p50_ms')} |")
    for name, v in extraction.items():
        lines += ["", f"**{name}**: extra by format {v['extra_by_format'] or '-'}; "
                  f"errors by format {v['errors_by_format'] or '-'}; "
                  f"still missed {v['still_missed_by_format'] or '-'}"]
    q = questions
    lines += ["", "## Questions: lite mode vs chat", "",
              f"- Open questions: {q['open_questions']}; gated (scam, advice): {q['gated_questions']}, "
              f"stopped by rules in both modes: {q['gated_stopped_by_rules']}",
              f"- Lite chat answers: {q['lite_chat_answered']} (the chat needs the model)",
              f"- Lite screens show the answer (upper bound): {q['lite_screens_upper_bound']}",
              f"- Chat answers correctly: {q['chat_correct']} ({q['chat_correct_rate']:.1%}); "
              f"answered at all: {q['chat_answered']}",
              f"- Extra questions answered by chat: {q['extra_vs_lite_chat']} over the lite chat, "
              f"{q['extra_vs_lite_screens']} over the lite screens ({q['screen_only']} a screen shows "
              f"that chat gets wrong)",
              "", "| Category | Open | Lite screens | Chat correct |", "|---|---|---|---|"]
    for cat, c in sorted(q["by_category"].items()):
        lines.append(f"| {cat} | {c['n']} | {c['lite_screens']} | {c['chat_correct']} |")
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    sys.exit(main())
