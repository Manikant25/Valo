"""Valo evals: synthetic test data only. Real financial messages never enter the repo.

Layout
  formats/catalogue.json   sender format catalogue (structure + placeholders, seen/held-out split)
  generator/               seeded generator: personas -> instruments -> ledger -> messages
  fixtures/<persona>/      v0, 90 days: ledger.json (ground truth) and messages.jsonl (inbox with per-message truth)
  fixtures/extraction/     extraction_set.jsonl (200 seen + 100 held-out) and fewshot.jsonl (S1, fixed)
  fixtures/v1/<persona>/   v1, 12 months: ledger.json, messages.jsonl, statements.json + statements/<instrument>/<month>.csv,
                           totals.json (monthly Spent / Cash flow / Owed and unexplained gaps, for G2)
  seeds/                   tools.json (PROJECT.md §7 schema) and questions.jsonl (seed questions)
  tests/                   pytest suite

Usage (from the repo root, Python 3.12+, stdlib only)
  python -m evals.generator --seed 42 --days 90 --out evals/fixtures --extraction-set
  python -m evals.generator --v1 --seed 42 --days 365 --out evals/fixtures/v1
  pip install -r requirements-dev.txt && python -m pytest evals

The committed fixtures must equal a fresh run of the commands above (CI checks it).
"""
