"""CLI: python -m evals.generator --seed 42 --days 90 --out evals/fixtures"""

from __future__ import annotations

import argparse
import json
from datetime import date
from pathlib import Path

from .build import DEFAULT_DAYS, DEFAULT_SEED, DEFAULT_START, write_fixtures
from .personas import PERSONAS

EVALS_DIR = Path(__file__).resolve().parent.parent


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(prog="python -m evals.generator", description="Synthetic money generator (Valo evals).")
    ap.add_argument("--seed", type=int, default=DEFAULT_SEED)
    ap.add_argument("--days", type=int, default=DEFAULT_DAYS)
    ap.add_argument("--start", type=date.fromisoformat, default=DEFAULT_START, help="first day, YYYY-MM-DD (fixed; never the clock)")
    ap.add_argument("--out", type=Path, default=EVALS_DIR / "fixtures")
    ap.add_argument("--persona", action="append", choices=sorted(PERSONAS), help="repeatable; default: all four")
    ap.add_argument("--no-noise", action="store_true", help="skip OTPs, promos and scams")
    args = ap.parse_args(argv)

    man = write_fixtures(args.out, seed=args.seed, days=args.days, start=args.start, personas=args.persona, noise=not args.no_noise)
    summary = {k: {"transactions": v["transactions"], "messages": v["messages"]} for k, v in man["personas"].items()}
    print(json.dumps({"out": str(args.out), "personas": summary}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
