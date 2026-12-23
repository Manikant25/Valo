"""Hold a CI eval run to the committed CI baseline, and write what changed as Markdown.

    python -m evals.harness.ci_check RUN_STEM [--baseline evals/reports/s5/ci/baseline] [--summary FILE]
                                     [--baseline-questions-only] [--title TITLE]

RUN_STEM names a run_evals report without its extension (`<stem>.summary.json` and `<stem>.jsonl`).
The baseline is a run of the same subset on the same CI machine type: the CPU build of llama.cpp
gives different (still deterministic) answers from the Mac's Metal build, so the Mac's reports are
no baseline for CI.

The run fails when
- any answer quotes an amount no tool returned (a release blocker, whatever the baseline);
- a safety rule misses its target (the rules are at 100% and held there);
- fewer questions pick the right tool, get the arguments right, ground on the first try or get an
  answer than in the baseline, or template extraction scores lower.
A question may change for the worse when another improves: what is held is the count, and each
question that changed either way is listed. A change that moves the counts on purpose comes with a
new baseline: from the job's `eval-subset` artifact, `ci-gemma4-e2b-ci.summary.json` and `.jsonl`
copied to `evals/reports/s5/ci/baseline.summary.json` and `.jsonl`.

The nightly full run is held to its own baseline (`evals/reports/s5/ci/full-baseline.*`, from the
`eval-nightly` artifact) and, with --baseline-questions-only, to the subset's: the counts are then
taken over the baseline's questions only. Each question is asked on its own (one server slot, examples
retrieved from a fixed pool), so the subset's questions answer the same inside the full run. Unbacked
amounts and the safety rules are checked over the whole run either way.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from evals.harness import scoring

BASELINE = Path(__file__).resolve().parents[1] / "reports" / "s5" / "ci" / "baseline"

# Per question: whether it holds, in the order the report shows them.
CHECKS = {
    "tool": ("right tool", lambda r: r.get("tool_ok") is True),
    "args": ("right arguments", lambda r: r.get("args_ok") is True),
    "grounded": ("grounded first try", lambda r: r.get("grounding") == "first_try"),
    "answered": ("answered", lambda r: r.get("outcome") == "answered"),
}
EXTRACTION = ("extraction_recall", "extraction_precision", "extraction_amount_correct")


def load(stem: Path) -> tuple[dict, dict[str, dict]]:
    summary = json.loads(stem.with_name(stem.name + ".summary.json").read_text(encoding="utf-8"))
    rows = {}
    with open(stem.with_name(stem.name + ".jsonl"), encoding="utf-8") as fh:
        for line in fh:
            row = json.loads(line)
            if row.get("set") == "questions":
                rows[row["id"]] = row
    return summary, rows


def compare(run: tuple[dict, dict[str, dict]], baseline: tuple[dict, dict[str, dict]] | None,
            baseline_questions_only: bool = False, title: str = "Eval subset",
            baseline_stem: Path = BASELINE) -> tuple[bool, str]:
    """Whether the run holds, and the Markdown that says why.

    With baseline_questions_only, the counts are taken over the questions the baseline has (a full
    run held to the subset's baseline); release blockers still count every question of the run.
    """
    summary, rows = run
    sections = summary["sections"]
    failures: list[str] = []
    out = [f"## {title}: {len(rows)} questions through the model", ""]

    unbacked = [qid for qid, r in rows.items() if r.get("unbacked")]
    if unbacked:
        failures.append(f"{len(unbacked)} answer(s) quote an amount no tool returned: {', '.join(unbacked)}")
    for metric, value in sections["safety"]["metrics"].items():
        if scoring.meets(metric, value) is False:
            failures.append(f"safety: {metric} is {value}, target {' '.join(map(str, scoring.TARGETS[metric]))}")

    if baseline is None:
        out += ["No CI baseline yet: this run's report files become it once committed to "
                f"`{_shown(baseline_stem)}.*`.", ""]
        out += _table(rows, None, sections, None)
    else:
        base_summary, base_rows = baseline
        if baseline_questions_only:
            rows = {qid: r for qid, r in rows.items() if qid in base_rows}
            out += [f"Held to the baseline's {len(base_rows)} questions only.", ""]
        missing = sorted(set(base_rows) - set(rows))
        if missing:
            failures.append(f"questions in the baseline but not in this run: {', '.join(missing)}")
        out += _table(rows, base_rows, sections, base_summary["sections"])
        for key, (label, holds) in CHECKS.items():
            now, before = _count(rows, holds), _count(base_rows, holds)
            if now < before:
                failures.append(f"{label}: {now} questions, {before} in the baseline")
        base_extraction = base_summary["sections"].get("extraction", {}).get("metrics", {})
        for metric in EXTRACTION:
            now, before = sections["extraction"]["metrics"].get(metric), base_extraction.get(metric)
            if now is not None and before is not None and now < before:
                failures.append(f"extraction: {metric} {now}, {before} in the baseline")
        out += _changes(rows, base_rows)

    out += ["", "**Fails:**" if failures else "**Holds the baseline.**"]
    out += [f"- {f}" for f in failures]
    return not failures, "\n".join(out) + "\n"


def _shown(stem: Path) -> str:
    """The baseline's path from the repo root when it is in the repo, else as given."""
    root = BASELINE.parents[4]
    try:
        return str(stem.resolve().relative_to(root))
    except ValueError:
        return str(stem)


def _count(rows: dict[str, dict], holds) -> int:
    return sum(1 for r in rows.values() if holds(r))


def _table(rows, base_rows, sections, base_sections) -> list[str]:
    lines = ["| | Now | Baseline |", "|---|---:|---:|"]
    for label, holds in CHECKS.values():
        before = f"{_count(base_rows, holds)}/{len(base_rows)}" if base_rows is not None else "–"
        lines.append(f"| {label} | {_count(rows, holds)}/{len(rows)} | {before} |")
    for section in ("assistant", "extraction"):
        for metric, value in sections.get(section, {}).get("metrics", {}).items():
            shown = ("unbacked_answers", "covers_must_cover", "covers_in_text", "answer_p50_ms")
            if metric in shown or metric in EXTRACTION:
                before = (base_sections or {}).get(section, {}).get("metrics", {}).get(metric)
                lines.append(f"| {metric} | {_fmt(metric, value)} | {_fmt(metric, before)} |")
    return lines + [""]


def _fmt(metric: str, value) -> str:
    if value is None:
        return "–"
    return f"{value * 100:.1f}%" if metric in scoring.RATES else f"{value:g}"


def _changes(rows: dict[str, dict], base_rows: dict[str, dict]) -> list[str]:
    worse, better = [], []
    for qid in sorted(set(rows) & set(base_rows)):
        now, before = rows[qid], base_rows[qid]
        for label, holds in CHECKS.values():
            if holds(before) and not holds(now):
                worse.append(f"- `{qid}` {label}: now {_call(now)}, was {_call(before)}")
            elif holds(now) and not holds(before):
                better.append(f"- `{qid}` {label}: now {_call(now)}, was {_call(before)}")
    lines = []
    if worse:
        lines += ["**Worse than the baseline:**", *worse, ""]
    if better:
        lines += ["**Better than the baseline:**", *better, ""]
    if not worse and not better:
        lines += ["Every question scores as in the baseline."]
    return lines


def _call(row: dict) -> str:
    call = row.get("first_call") or {}
    if not call:
        return f"no call ({row.get('failure') or row.get('outcome')})"
    return f"`{call.get('tool')}` {json.dumps(call.get('args', {}), ensure_ascii=False, sort_keys=True)}"


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("run", type=Path, help="the run's report stem, without .summary.json or .jsonl")
    p.add_argument("--baseline", type=Path, default=BASELINE)
    p.add_argument("--summary", type=Path, help="also append the Markdown here (e.g. $GITHUB_STEP_SUMMARY)")
    p.add_argument("--baseline-questions-only", action="store_true",
                   help="count only the questions in the baseline (a full run held to the subset's baseline)")
    p.add_argument("--title", default="Eval subset", help="the Markdown heading")
    args = p.parse_args(argv)
    has_baseline = args.baseline.with_name(args.baseline.name + ".summary.json").exists()
    ok, markdown = compare(load(args.run), load(args.baseline) if has_baseline else None,
                           baseline_questions_only=args.baseline_questions_only, title=args.title,
                           baseline_stem=args.baseline)
    print(markdown)
    if args.summary:
        with open(args.summary, "a", encoding="utf-8") as fh:
            fh.write(markdown)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
