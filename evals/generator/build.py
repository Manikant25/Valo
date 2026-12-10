"""Generate persona fixtures.

v0: 90 days in the 10 seen formats, plus the S1 extraction set.
v1: 12 months with every special case, 35 formats, monthly statements and
the three-view monthly totals.
"""

from __future__ import annotations

from collections import Counter
from datetime import date
from pathlib import Path

from . import extraction, special_cases
from .catalogue import Catalogue, load
from .io import write_document, write_jsonl, write_text
from .ledger import simulate
from .messages import build_messages
from .messages_v1 import build_messages_v1, reserved_formats, v1_formats
from .personas import PERSONAS
from .personas_v1 import PERSONAS_V1
from .statements import build_statements
from .views import capture_sources, monthly_totals

GENERATOR_VERSION = "0.1.0"
DEFAULT_SEED = 42
DEFAULT_DAYS = 90
DEFAULT_START = date(2026, 1, 1)


def generate(*, seed: int = DEFAULT_SEED, days: int = DEFAULT_DAYS, start: date = DEFAULT_START,
             personas: list[str] | None = None, catalogue: Catalogue | None = None,
             noise: bool = True) -> tuple[dict[str, dict], dict[str, list[dict]]]:
    catalogue = catalogue or load()
    keys = personas or list(PERSONAS)
    ledgers = {k: simulate(PERSONAS[k], seed, start, days) for k in keys}
    messages = {k: build_messages(ledgers[k], catalogue, seed, noise=noise) for k in keys}
    return ledgers, messages


def manifest(ledgers: dict, messages: dict, catalogue: Catalogue, seed: int, days: int, start: date) -> dict:
    per = {}
    for k in ledgers:
        msgs = messages[k]
        per[k] = {
            "transactions": len(ledgers[k]["transactions"]),
            "transactions_with_message": len({i for m in msgs for i in m["ledger_ids"]}),
            "messages": len(msgs),
            "by_class": dict(sorted(Counter(m["class"] for m in msgs).items())),
            "by_format": dict(sorted(Counter(m["format_id"] for m in msgs).items())),
        }
    return {
        "generator_version": GENERATOR_VERSION,
        "catalogue_version": catalogue.raw["version"],
        "seed": seed,
        "start_date": start.isoformat(),
        "days": days,
        "seen_formats": [f.id for f in catalogue.select(split="seen")],
        "personas": per,
    }


def write_fixtures(out: Path, *, seed: int = DEFAULT_SEED, days: int = DEFAULT_DAYS, start: date = DEFAULT_START,
                   personas: list[str] | None = None, noise: bool = True, extraction_out: Path | None = None,
                   n_seen: int = 200, n_heldout: int = 100, fewshot_per_format: int = 3) -> dict:
    catalogue = load()
    ledgers, messages = generate(seed=seed, days=days, start=start, personas=personas, catalogue=catalogue, noise=noise)
    for k in ledgers:
        write_document(out / k / "ledger.json", ledgers[k])
        write_jsonl(out / k / "messages.jsonl", messages[k])
    man = manifest(ledgers, messages, catalogue, seed, days, start)
    if extraction_out is not None:
        items, fewshot = extraction.build(ledgers, messages, catalogue, seed, n_seen=n_seen, n_heldout=n_heldout,
                                          fewshot_per_format=fewshot_per_format)
        write_jsonl(extraction_out / "extraction_set.jsonl", items)
        write_jsonl(extraction_out / "fewshot.jsonl", fewshot)
        man["extraction"] = {
            "items": len(items),
            "by_split": dict(sorted(Counter(i["split"] for i in items).items())),
            "fewshot": len(fewshot),
            "heldout_formats": [f.id for f in catalogue.select(split="heldout")],
        }
    write_document(out / "manifest.json", man)
    return man


# ------------------------------------------------------------------ generator v1

GENERATOR_V1_VERSION = "1.0.0"
DEFAULT_V1_DAYS = 365


def generate_v1(*, seed: int = DEFAULT_SEED, days: int = DEFAULT_V1_DAYS, start: date = DEFAULT_START,
                personas: list[str] | None = None, catalogue: Catalogue | None = None, noise: bool = True) -> dict[str, dict]:
    """Per persona: ledger, messages, statements (index + CSV text), capture sources, totals and special-case counts."""
    catalogue = catalogue or load()
    out = {}
    for k in personas or list(PERSONAS_V1):
        ledger = simulate(PERSONAS_V1[k], seed, start, days)
        msgs = build_messages_v1(ledger, catalogue, seed, noise=noise)
        index, files = build_statements(ledger)
        sources = capture_sources(ledger, msgs)
        out[k] = {
            "ledger": ledger,
            "messages": msgs,
            "statements": index,
            "statement_files": files,
            "sources": sources,
            "totals": monthly_totals(ledger, sources),
            "special_cases": special_cases.counts(ledger, msgs, sources),
        }
    return out


def manifest_v1(gen: dict[str, dict], catalogue: Catalogue, seed: int, days: int, start: date) -> dict:
    per = {}
    for k, g in gen.items():
        msgs = g["messages"]
        per[k] = {
            "transactions": len(g["ledger"]["transactions"]),
            "transactions_captured": sum(1 for s in g["sources"].values() if s),
            "messages": len(msgs),
            "statements": len(g["statements"]),
            "by_class": dict(sorted(Counter(m["class"] for m in msgs).items())),
            "by_format": dict(sorted(Counter(m["format_id"] for m in msgs).items())),
            "special_cases": g["special_cases"],
        }
    return {
        "generator_version": GENERATOR_V1_VERSION,
        "catalogue_version": catalogue.raw["version"],
        "seed": seed,
        "start_date": start.isoformat(),
        "days": days,
        "formats": [f.id for f in v1_formats(catalogue)],
        "reserved_formats": [f.id for f in reserved_formats(catalogue)],
        "special_cases": special_cases.SPECIAL_CASES,
        "personas": per,
    }


def write_fixtures_v1(out: Path, *, seed: int = DEFAULT_SEED, days: int = DEFAULT_V1_DAYS, start: date = DEFAULT_START,
                      personas: list[str] | None = None, noise: bool = True) -> dict:
    catalogue = load()
    gen = generate_v1(seed=seed, days=days, start=start, personas=personas, catalogue=catalogue, noise=noise)
    for k, g in gen.items():
        write_document(out / k / "ledger.json", g["ledger"])
        write_jsonl(out / k / "messages.jsonl", g["messages"])
        write_document(out / k / "statements.json", {"persona": k, "statements": g["statements"]})
        for path, text in sorted(g["statement_files"].items()):
            write_text(out / k / path, text)
        write_document(out / k / "totals.json", g["totals"])
    man = manifest_v1(gen, catalogue, seed, days, start)
    write_document(out / "manifest.json", man)
    return man
