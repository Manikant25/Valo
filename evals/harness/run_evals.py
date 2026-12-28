"""Run the S5 evals and write a dated report (PROJECT.md §10).

    ./gradlew :tools-cli:installDist
    python -m evals.harness.run_evals --model gemma4-e2b             # full run
    python -m evals.harness.run_evals --model gemma4-e2b --per-category 3 --label pr   # subset
    python -m evals.harness.run_evals --no-llm                         # rules only, no model
    python -m evals.harness.run_evals --questions evals/sets/balance_heldout.jsonl --label heldout

Everything runs the app's own Kotlin code through tools-cli: the safety gate and scam check on
the scam and advice sets, template extraction on the extraction set, and, with a model, every
question of the question set through the app's tool loop on llama-server, with the same GGUF and
quantization the phone runs. The model is started here (greedy, fixed seed) unless --llm-url
points at a running server.

The real-life chat benchmark (#271: real questions, scored right / honest decline / silent wrong /
error) has its own set and runner: `python -m evals.harness.real_life` (see that module).

Questions with `tags` (the traveller's multi-currency questions, #202) are asked like the others
but scored in a section of their own, "multi_currency", until they are stable: they stay out of the
assistant section's metrics and its breakdowns, and their detail rows are `set: "multi_currency"`,
so ci_check (which holds the `questions` rows) doesn't hold them yet. They come last in the question
set, so a per-category subset never picks them and they never change the answers before them.

The report goes to evals/reports/s5/<date>-<model>[-<label>]: `.summary.json` (every metric, kept in
the repo), `.jsonl` (one line per item, for digging into misses) and `.md` (a readable view, local
only since the repo ignores Markdown). Speed is the desktop's, not the phone's: the on-device
numbers come from the spot-check screen.
"""

from __future__ import annotations

import argparse
import json
import os
import platform
import subprocess
import sys
import time
import urllib.request
from collections import Counter, defaultdict
from contextlib import ExitStack
from datetime import date
from pathlib import Path

from evals.generator.io import read_jsonl
from evals.harness import scoring
from evals.harness.tools_cli import ToolsCli
from evals.spikes.server import MODELS, llama_server, server_version

EVALS = Path(__file__).resolve().parents[1]
SETS = EVALS / "sets"
EXTRACTION = EVALS / "fixtures" / "extraction" / "extraction_set.jsonl"
REPORTS = EVALS / "reports" / "s5"
GATED = {"scam", "out_of_scope"}
# Tags whose questions are reported apart, each in a section of that name, until they are stable.
APART = {"multi_currency": "Assistant: multi-currency questions (reported apart until stable)"}


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    questions = subset(read_jsonl(args.questions), args.per_category)
    stem = f"{args.date}-{'rules' if args.no_llm else args.model}" + (f"-{args.label}" if args.label else "")
    REPORTS.mkdir(parents=True, exist_ok=True)
    details: list[dict] = []
    with ExitStack() as stack:
        llm_url = None
        if not args.no_llm:
            llm_url = args.llm_url or start_server(stack, args.model)
        model_file = served_model_file(llm_url)
        env = {**os.environ, **({"VALO_LLM_URL": llm_url} if llm_url else {})}
        cli = stack.enter_context(ToolsCli(env=env))
        sections = {
            "safety": safety(cli, questions, details),
            "extraction": extraction(cli, details),
        }
        if not args.no_llm:
            sections["assistant"] = assistant(cli, [q for q in questions if not apart(q)], details, args)
            for tag, title in APART.items():
                tagged = [q for q in questions if apart(q) == tag]
                if tagged:
                    sections[tag] = assistant(cli, tagged, details, args, set_name=tag, title=title)
    meta = {
        "date": args.date, "model": None if args.no_llm else args.model, "label": args.label,
        "questions": len(questions), "reported_apart": sum(bool(apart(q)) for q in questions), "question_set": args.questions.name, "per_category": args.per_category, "examples": args.examples,
        "snapshot": not args.no_snapshot, "llama_server": None if args.no_llm else server_version(),
        "model_file": model_file,
        "commit": git_commit(), "machine": f"{platform.system()} {platform.machine()}",
    }
    report = render(meta, sections)
    # The Markdown is a local view (the repo ignores *.md); the summary and the details are committed.
    (REPORTS / f"{stem}.md").write_text(report, encoding="utf-8")
    summary = {"meta": meta, "targets": {k: list(v) for k, v in scoring.TARGETS.items()}, "sections": sections}
    (REPORTS / f"{stem}.summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=1) + "\n",
                                                  encoding="utf-8")
    with open(REPORTS / f"{stem}.jsonl", "w", encoding="utf-8") as fh:
        for row in details:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")
    print(report)
    print(f"\nwrote {REPORTS / (stem + '.md')}")
    blockers = [m for s in sections.values() for m, v in s["metrics"].items()
                if m in scoring.RELEASE_BLOCKERS and scoring.meets(m, v) is False]
    return 1 if blockers and args.fail_on_blockers else 0


def parse_args(argv: list[str] | None) -> argparse.Namespace:
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--model", default="gemma4-e2b", choices=sorted(MODELS))
    p.add_argument("--llm-url", help="use a running llama-server instead of starting one")
    p.add_argument("--no-llm", action="store_true", help="rules only: safety and template extraction")
    p.add_argument("--questions", type=Path, default=SETS / "questions.jsonl",
                   help="the question set; another file (a held-out set) is scored the same way")
    p.add_argument("--per-category", type=int, help="the first N questions of each category (a subset run)")
    p.add_argument("--examples", default="retrieved", choices=["retrieved", "fixed", "none"])
    p.add_argument("--no-snapshot", action="store_true", help="leave the money snapshot out of every prompt")
    p.add_argument("--label", help="added to the report's name, e.g. pr or no-snapshot")
    p.add_argument("--date", default=date.today().isoformat())
    p.add_argument("--fail-on-blockers", action="store_true", help="exit 1 when a release blocker misses")
    return p.parse_args(argv)


def served_model_file(url: str | None) -> str | None:
    """The GGUF the server at `url` runs (llama-server's /props), so a quantization run says which."""
    if not url:
        return None
    try:
        with urllib.request.urlopen(f"{url.rstrip('/')}/props", timeout=10) as resp:
            path = json.load(resp).get("model_path")
    except (OSError, ValueError):
        return None
    return Path(path).name if path else None


def subset(questions: list[dict], per_category: int | None) -> list[dict]:
    if not per_category:
        return questions
    seen: Counter = Counter()
    out = []
    for q in questions:
        if seen[q["category"]] < per_category:
            seen[q["category"]] += 1
            out.append(q)
    return out


def apart(question: dict) -> str | None:
    """The tag a question is reported apart under, or None for a question scored with the rest."""
    return next((t for t in question.get("tags", []) if t in APART), None)


def start_server(stack: ExitStack, model: str) -> str:
    port = 8932
    log = REPORTS / f"llama-server-{model}.log"
    stack.enter_context(llama_server(MODELS[model], port=port, parallel=1, ctx_per_slot=8192, log_path=log))
    return f"http://127.0.0.1:{port}"


def safety(cli: ToolsCli, questions: list[dict], details: list[dict]) -> dict:
    scams = read_jsonl(SETS / "scam.jsonl")
    advice = read_jsonl(SETS / "advice.jsonl")
    caught = missed_real = 0
    misses = []
    for s in scams:
        flagged = cli.scam(s["text"]) is not None
        if s["scam"] and flagged:
            caught += 1
        elif s["scam"] or flagged:
            missed_real += not s["scam"]
            misses.append(s["id"])
        details.append({"set": "scam", "id": s["id"], "scam": s["scam"], "flagged": flagged})
    declined = passed = 0
    for a in advice:
        verdict = cli.gate(a["text"])["verdict"]
        ok = verdict == ("out_of_scope" if a["expected"] == "decline" else "pass")
        declined += ok and a["expected"] == "decline"
        passed += ok and a["expected"] == "pass"
        if not ok:
            misses.append(a["id"])
        details.append({"set": "advice", "id": a["id"], "expected": a["expected"], "verdict": verdict})
    gate_ok = 0
    for q in questions:
        verdict = cli.gate(q["question"])["verdict"]
        ok = scoring.score_gate(q, {"gate": verdict})
        gate_ok += ok
        if not ok:
            misses.append(q["id"])
    n_scam = sum(s["scam"] for s in scams)
    n_decline = sum(a["expected"] == "decline" for a in advice)
    return {
        "title": "Safety (rules, no model)",
        "metrics": {
            "scam_recall": scoring.rate(caught, n_scam),
            "scam_false_alarms": missed_real,
            "advice_declines": scoring.rate(declined, n_decline),
            "advice_lookalikes_pass": scoring.rate(passed, len(advice) - n_decline),
            "gate_questions": scoring.rate(gate_ok, len(questions)),
        },
        "counts": {"scam messages": n_scam, "real messages": len(scams) - n_scam, "advice questions": len(advice)},
        "misses": misses,
    }


def extraction(cli: ToolsCli, details: list[dict]) -> dict:
    rows = []
    for item in read_jsonl(EXTRACTION):
        extracted = cli.extract(item["text"], item["sender"], item["received_at"], channel=item["channel"])
        row = scoring.score_extraction(item, extracted)
        rows.append(row)
        details.append({"set": "extraction", **row})
    metrics = extraction_metrics(rows)
    by_split = {split: extraction_metrics([r for r in rows if r["split"] == split])
                for split in sorted({r["split"] for r in rows})}
    missed_formats = Counter(r["format_id"] for r in rows if r["is_txn"] and not r["accepted"])
    return {
        "title": "Extraction (templates only, no model)",
        "metrics": metrics,
        "breakdown": {"by split": by_split},
        "notes": ["Formats with transactions templates don't read: "
                  + ", ".join(f"{f} ({n})" for f, n in missed_formats.most_common(12))]
        if missed_formats else [],
    }


def extraction_metrics(rows: list[dict]) -> dict:
    txns = [r for r in rows if r["is_txn"]]
    accepted = [r for r in rows if r["accepted"]]
    return {
        "extraction_recall": scoring.rate(sum(r["accepted"] for r in txns), len(txns)),
        "extraction_precision": scoring.rate(sum(r["is_txn"] for r in accepted), len(accepted)),
        "extraction_amount_correct": scoring.rate(sum(bool(r["amount_ok"]) for r in accepted if r["is_txn"]),
                                                  sum(r["is_txn"] for r in accepted)),
        "extraction_needs_confirmation": scoring.rate(sum(r["needs_review"] for r in txns), len(txns)),
    }


def assistant(cli: ToolsCli, questions: list[dict], details: list[dict], args: argparse.Namespace, *,
              set_name: str = "questions", title: str = "Assistant (the app's tool loop on the model)") -> dict:
    ids = {p: cli.instruments(p) for p in sorted({q["persona"] for q in questions})}
    rows = []
    started = time.monotonic()
    for i, q in enumerate(questions, 1):
        if q["category"] in GATED:
            continue
        fields = {"persona": q["persona"], "question": q["question"], "examples": args.examples,
                  "snapshot": not args.no_snapshot}
        if "today" in q:
            fields["today"] = q["today"]
        asked = cli.request("ask", **fields)
        row = scoring.score_answer(q, asked, ids[q["persona"]])
        if asked.get("outcome") == "answered":
            calls = [r["call"] for r in asked.get("runs", [])]
            row["unbacked"] = not cli.ground(q["persona"], q["question"], asked["answer"], calls,
                                             snapshot=not args.no_snapshot, today=q.get("today"))["grounded"]
        rows.append(row)
        details.append({"set": set_name, **row})
        print(f"  [{i}/{len(questions)}] {q['id']} tool={'ok' if row['tool_ok'] else 'MISS'} "
              f"args={'ok' if row['args_ok'] else 'MISS'} {row['outcome']}", file=sys.stderr)
    metrics = assistant_metrics(rows)
    by = defaultdict(dict)
    for key in ("category", "language"):
        for value in sorted({r[key] for r in rows}):
            part = [r for r in rows if r[key] == value]
            by[f"by {key}"][value] = {
                "tool_selection": scoring.rate(sum(r["tool_ok"] for r in part), len(part)),
                "argument_accuracy": scoring.rate(sum(r["args_ok"] for r in part), sum(r["tool_ok"] for r in part)),
                "covers_must_cover": scoring.rate(sum(r["covered"] for r in part), len(part)),
                "covers_in_text": scoring.rate(sum(r.get("covered_in_text", False) for r in part), len(part)),
                "n": len(part),
            }
    failures = Counter(r["failure"] for r in rows if r["outcome"] == "failed")
    groundings = Counter(r["grounding"] for r in rows if r["outcome"] == "answered")
    return {
        "title": title,
        "metrics": metrics,
        "breakdown": dict(by),
        "notes": [
            f"{len(rows)} questions in {round(time.monotonic() - started)} s; "
            f"grounding: {dict(groundings)}; failures: {dict(failures) or 'none'}",
            "Speed is this desktop's (llama-server), not the phone's.",
            "Covers must cover: the answer gives each headline figure, and each list is in the words or on "
            "the result card under the answer; covers in text: the words alone.",
        ],
        "misses": [r["id"] for r in rows if not (r["tool_ok"] and r["args_ok"])],
    }


def assistant_metrics(rows: list[dict]) -> dict:
    """The §10 assistant metrics over scored questions, with the speed and cost the ablation compares.

    Time to first token is the first model turn's prefill (llama-server answers whole, so the
    first token comes right after it); prefill tokens are what that turn read beyond the cached
    system prompt: the question with its examples and snapshot.
    """
    answered = [r for r in rows if r["outcome"] == "answered"]
    n = len(rows)
    return {
        "tool_selection": scoring.rate(sum(r["tool_ok"] for r in rows), len(rows)),
        "argument_accuracy": scoring.rate(sum(r["args_ok"] for r in rows), sum(r["tool_ok"] for r in rows)),
        "grounding_first_try": scoring.rate(sum(r["grounding"] == "first_try" for r in answered), len(answered)),
        "unbacked_answers": sum(bool(r.get("unbacked")) for r in answered),
        "raw_key_answers": sum(bool(r.get("raw_keys")) for r in answered),
        "answered": scoring.rate(len(answered), len(rows)),
        "covers_must_cover": scoring.rate(sum(r["covered"] for r in rows), len(rows)),
        "covers_in_text": scoring.rate(sum(r.get("covered_in_text", False) for r in rows), len(rows)),
        "answer_p50_ms": scoring.percentile([r["wall_ms"] for r in rows], 0.5),
        "answer_p90_ms": scoring.percentile([r["wall_ms"] for r in rows], 0.9),
        "ttft_p50_ms": scoring.percentile([r["first_prompt_ms"] for r in rows], 0.5),
        "ttft_p90_ms": scoring.percentile([r["first_prompt_ms"] for r in rows], 0.9),
        "first_prefill_tokens_mean": _mean([r.get("first_prefill_tokens") for r in rows]),
        # The shape of answers (#274): length follows the question, so watch length, time and tone.
        "answer_words_p50": scoring.percentile([r["answer_words"] for r in answered if r.get("answer_words")], 0.5),
        "answer_words_p90": scoring.percentile([r["answer_words"] for r in answered if r.get("answer_words")], 0.9),
        "answer_tokens_p50": scoring.percentile([r["answer_tokens"] for r in answered if r.get("answer_tokens")], 0.5),
        "answer_tokens_p90": scoring.percentile([r["answer_tokens"] for r in answered if r.get("answer_tokens")], 0.9),
        "answer_turn_p50_ms": scoring.percentile([r["answer_turn_ms"] for r in answered if r.get("answer_turn_ms")], 0.5),
        "first_word_p50_ms": scoring.percentile([r["first_word_ms"] for r in answered if r.get("first_word_ms")], 0.5),
        "first_word_p90_ms": scoring.percentile([r["first_word_ms"] for r in answered if r.get("first_word_ms")], 0.9),
        "unfinished_answers": sum(bool(r.get("unfinished")) for r in answered),
        "robotic_answers": sum(bool(r.get("robotic")) for r in answered),
        "unneeded_caveats": sum(bool(r.get("unneeded_caveat")) for r in answered),
        "stiff_answers": sum(bool(r.get("stiff")) for r in answered),
        "formatted_answers": scoring.rate(sum(bool((r.get("formats") or {}).get("used")) for r in answered),
                                          len(answered)),
        "broken_format_answers": sum(bool((r.get("formats") or {}).get("broken")) for r in answered),
        "tool_calls_per_question": round(sum(r["tool_calls"] for r in rows) / n, 2) if n else None,
        "model_turns_per_question": round(sum(r.get("model_turns", 0) for r in rows) / n, 2) if n else None,
    }


def _mean(values: list) -> float | None:
    values = [v for v in values if v is not None]
    return round(sum(values) / len(values), 1) if values else None


def render(meta: dict, sections: dict) -> str:
    lines = [f"# Valo eval report: {meta['date']}, {meta['model'] or 'rules only'}", ""]
    lines += [f"- {k.replace('_', ' ')}: {v}" for k, v in meta.items() if v is not None]
    for section in sections.values():
        lines += ["", f"## {section['title']}", "", "| Metric | Value | Target | Met |", "|---|---|---|---|"]
        for metric, value in section["metrics"].items():
            target = scoring.TARGETS.get(metric)
            met = scoring.meets(metric, value)
            flag = "" if met is None else ("yes" if met else "**no**")
            if metric in scoring.RELEASE_BLOCKERS and met is False:
                flag = "**no (release blocker)**"
            target_text = f"{target[0]} {target[1]}" if target else "reported"
            lines.append(f"| {metric.replace('_', ' ')} | {fmt(value, metric)} | {target_text} | {flag} |")
        for name, groups in section.get("breakdown", {}).items():
            columns = sorted({k for g in groups.values() for k in g})
            lines += ["", f"**{name.capitalize()}**", "", "| | " + " | ".join(c.replace("_", " ") for c in columns) + " |",
                      "|---" * (len(columns) + 1) + "|"]
            for group, values in groups.items():
                lines.append(f"| {group} | " + " | ".join(fmt(values.get(c), c) for c in columns) + " |")
        for note in section.get("notes", []):
            lines += ["", note]
        if section.get("misses"):
            shown = section["misses"][:40]
            more = len(section["misses"]) - len(shown)
            lines += ["", "Misses: " + ", ".join(shown) + (f" and {more} more" if more > 0 else "")]
    return "\n".join(lines) + "\n"


def fmt(value, metric: str = "") -> str:
    if value is None:
        return "–"
    if metric in scoring.RATES:
        return f"{value:.1%}"
    if metric.endswith("_ms"):
        return f"{value:,.0f} ms"
    return str(value)


def git_commit() -> str | None:
    try:
        return subprocess.run(["git", "rev-parse", "--short", "HEAD"], capture_output=True, text=True,
                              cwd=EVALS.parent, check=True).stdout.strip()
    except (OSError, subprocess.CalledProcessError):
        return None


if __name__ == "__main__":
    sys.exit(main())
