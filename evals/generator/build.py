"""Generate persona fixtures (and optionally the extraction eval set)."""

from __future__ import annotations

from collections import Counter
from datetime import date
from pathlib import Path

from . import extraction
from .catalogue import Catalogue, load
from .io import write_document, write_jsonl
from .ledger import simulate
from .messages import build_messages
from .personas import PERSONAS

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
