"""CLI.

v0: python -m evals.generator --seed 42 --days 90 --out evals/fixtures [--extraction-set]
v1: python -m evals.generator --v1 --seed 42 --days 365 --out evals/fixtures/v1
"""

from __future__ import annotations

import argparse
import json
from datetime import date
from pathlib import Path

from .build import DEFAULT_DAYS, DEFAULT_SEED, DEFAULT_START, DEFAULT_V1_DAYS, write_fixtures, write_fixtures_v1
from .personas import PERSONAS
from .personas_v1 import PERSONAS_V1

EVALS_DIR = Path(__file__).resolve().parent.parent


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(prog="python -m evals.generator", description="Synthetic money generator (Valo evals).")
    ap.add_argument("--v1", action="store_true", help="generator v1: 12 months, every special case, statements and totals")
    ap.add_argument("--seed", type=int, default=DEFAULT_SEED)
    ap.add_argument("--days", type=int, help=f"default: {DEFAULT_DAYS} (v0) or {DEFAULT_V1_DAYS} (v1)")
    ap.add_argument("--start", type=date.fromisoformat, default=DEFAULT_START, help="first day, YYYY-MM-DD (fixed; never the clock)")
    ap.add_argument("--out", type=Path, help="default: evals/fixtures (v0) or evals/fixtures/v1 (v1)")
    ap.add_argument("--persona", action="append", choices=sorted(set(PERSONAS) | set(PERSONAS_V1)),
                    help="repeatable; default: every persona of the version (v1 adds the traveller)")
    ap.add_argument("--no-noise", action="store_true", help="skip OTPs, promos and scams")
    ap.add_argument("--extraction-set", action="store_true", help="v0 only: also write the seen/held-out extraction eval set")
    ap.add_argument("--extraction-out", type=Path, help="default: <out>/extraction")
    ap.add_argument("--n-seen", type=int, default=200)
    ap.add_argument("--n-heldout", type=int, default=100)
    ap.add_argument("--fewshot-per-format", type=int, default=3)
    args = ap.parse_args(argv)

    if args.v1:
        if args.extraction_set or args.extraction_out:
            ap.error("the extraction set is built from v0 only (it must stay fixed for S1)")
        out = args.out or EVALS_DIR / "fixtures" / "v1"
        man = write_fixtures_v1(out, seed=args.seed, days=args.days or DEFAULT_V1_DAYS, start=args.start,
                                personas=args.persona, noise=not args.no_noise)
        summary = {k: {"transactions": v["transactions"], "messages": v["messages"], "statements": v["statements"]}
                   for k, v in man["personas"].items()}
        print(json.dumps({"out": str(out), "personas": summary}))
        return 0

    out = args.out or EVALS_DIR / "fixtures"
    extraction_out = None
    if args.extraction_set or args.extraction_out:
        extraction_out = args.extraction_out or out / "extraction"
    man = write_fixtures(out, seed=args.seed, days=args.days or DEFAULT_DAYS, start=args.start, personas=args.persona,
                         noise=not args.no_noise, extraction_out=extraction_out, n_seen=args.n_seen,
                         n_heldout=args.n_heldout, fewshot_per_format=args.fewshot_per_format)
    summary = {k: {"transactions": v["transactions"], "messages": v["messages"]} for k, v in man["personas"].items()}
    print(json.dumps({"out": str(out), "personas": summary, "extraction": man.get("extraction", {}).get("by_split")}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
