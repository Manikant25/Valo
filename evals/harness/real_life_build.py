"""Write evals/sets/real_life.jsonl: the real-life chat benchmark's questions with their expected answers.

    ./gradlew :tools-cli:installDist
    python3 -m evals.harness.real_life_build           # write the set
    python3 -m evals.harness.real_life_build --check   # exit 1 if the set on disk is out of date

The expected figures are worked out from each persona's ledger as tools-cli reads it (its `ledger`
op), on the pinned day real_life_spec.TODAY, so they follow the personas when the generator
changes: rebuild and commit. Before anything is written, the rows are checked against the tools
themselves: for every persona and every named range, the rows' Spent sum must equal
`get_total_spend`'s total, so the sums here follow the Spent view's rules. For a persona whose
totals say what left without being spent (the investor, #294), every month before TODAY's must also
match the generator's truth: Spent, money invested and money moved to own accounts elsewhere.
"""

from __future__ import annotations

import argparse
import json
import sys
from datetime import date
from pathlib import Path

from evals.harness import real_life_truth as T
from evals.harness.real_life_spec import ITEMS, TODAY, ToolTruth
from evals.harness.tools_cli import ToolsCli

SET = Path(__file__).resolve().parents[1] / "sets" / "real_life.jsonl"
FIXTURES_V1 = Path(__file__).resolve().parents[1] / "fixtures" / "v1"


def paise(display: str) -> int:
    sign = -1 if display.lstrip().startswith("-") else 1
    digits = display.replace("₹", "").replace(",", "").replace("-", "").strip()
    whole, _, frac = digits.partition(".")
    return sign * (int(whole) * 100 + int((frac + "00")[:2]))


def check_against_tools(cli: ToolsCli, persona: str, ledger: T.Ledger) -> list[str]:
    """Every named range's Spent total from the rows against get_total_spend's; the mismatches."""
    problems = []
    for wire, r in ledger.ranges.items():
        if r is None:
            continue
        result = cli.call(persona, "get_total_spend", {"range": wire, "view": "spent"}, today=TODAY)["result"]
        ours = T.spent(ledger, ledger.named(wire))
        if paise(result["total"]) != ours:
            problems.append(f"{persona} {wire}: rows {ours} vs tool {result['total']}")
    return problems


def check_against_generator(persona: str, ledger: T.Ledger) -> list[str]:
    """For a persona whose totals.json has `not_spent`: each finished month's rows against the truth."""
    totals = json.loads((FIXTURES_V1 / persona / "totals.json").read_text(encoding="utf-8"))
    problems = []
    for month in totals["months"]:
        if "not_spent" not in month or month["month"] >= TODAY[:7]:
            continue
        first = date.fromisoformat(month["month"] + "-01")
        p = T.Period(first, T.month_end(first), month["month"])
        ours = {"spent": T.spent(ledger, p), "invested": T.kind_total(ledger, p, {"investment"}, "debit"),
                "moved out": T.moved_elsewhere(ledger, p)}
        truth = {"spent": month["spent"]["total_paise"], "invested": month["not_spent"]["invested_paise"],
                 "moved out": month["not_spent"]["moved_out_paise"]}
        problems += [f"{persona} {month['month']} {k}: rows {ours[k]} vs truth {truth[k]}" for k in ours if ours[k] != truth[k]]
    return problems


def build(cli: ToolsCli) -> list[dict]:
    ledgers: dict[str, T.Ledger] = {}
    problems: list[str] = []
    for persona in sorted({i.persona for i in ITEMS}):
        ledgers[persona] = T.Ledger.of(cli.request("ledger", persona=persona, today=TODAY))
        problems += check_against_tools(cli, persona, ledgers[persona])
        problems += check_against_generator(persona, ledgers[persona])
    if problems:
        raise SystemExit("ledger rows disagree with the tools or the truth:\n" + "\n".join(problems))
    out = []
    for item in ITEMS:
        L = ledgers[item.persona]
        expected = item.expect(L, ToolTruth(cli, item.persona))
        for v in expected["variants"]:
            # A zero can't be told from "no figure" in an answer: such a question needs another persona.
            if any(value == 0 for value in v["values"]) and v["unit"] != "percent":
                problems.append(f"{item.id}: {v['label']} is 0")
        out.append({
            "id": item.id, "persona": item.persona, "family": item.family, "supported_today": item.supported,
            "language": "en", "today": TODAY, "turns": item.turns, "asked": item.asked, "expected": expected,
            **({"note": item.note} if item.note else {}), **({"tags": item.tags} if item.tags else {}),
            "ranges": L.ranges,
        })
    if problems:
        raise SystemExit("questions without a usable expected figure:\n" + "\n".join(problems))
    return out


def render(items: list[dict]) -> str:
    return "".join(json.dumps(i, ensure_ascii=False) + "\n" for i in items)


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--check", action="store_true", help="compare with the set on disk instead of writing it")
    p.add_argument("--out", type=Path, default=SET)
    args = p.parse_args(argv)
    with ToolsCli() as cli:
        text = render(build(cli))
    if args.check:
        same = args.out.is_file() and args.out.read_text(encoding="utf-8") == text
        print("up to date" if same else f"{args.out} is out of date: run python3 -m evals.harness.real_life_build")
        return 0 if same else 1
    args.out.write_text(text, encoding="utf-8")
    print(f"wrote {len(text.splitlines())} questions to {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
