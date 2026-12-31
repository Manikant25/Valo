"""Kind accuracy of the model's extraction answers, as the model gave them and as the app reads them.

Only messages the app sends to the model count: the templates read the rest, whatever the model
would say. The app reads each model answer through its pipeline (`LlmExtractionReader`, which settles the
kind from the message's words: `ModelKinds`). This re-reads saved answers from a
`session_extraction` run through tools-cli (`extract` with `answer`), so only the app's reading
changes between before and after, never the model's replies.

    ./gradlew :tools-cli:installDist
    python -m evals.spikes.model_kinds evals/reports/s5/extraction-sessions/2026-12-31-gemma4-e2b-session5.jsonl
"""

from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from pathlib import Path

from evals.generator.io import read_jsonl
from evals.harness.tools_cli import ToolsCli
from evals.spikes import extraction


def model_kind(raw: str | None) -> str | None:
    obj = extraction.extract_json_object(raw or "")
    return obj.get("kind") if isinstance(obj, dict) and obj.get("is_txn") else None


def kinds(records: list[dict], items: dict[str, dict], cli: ToolsCli) -> list[dict]:
    """One row per true transaction the app sends to the model (no template reads it) and the model said
    was one: truth, the model's kind, and the app's reading of it."""
    rows = []
    for r in records:
        item = items[r["id"]]
        said = model_kind(r.get("raw"))
        if not item["truth"]["is_txn"] or said is None:
            continue
        read = cli.extract(item["text"], item["sender"], item["received_at"], channel=item["channel"],
                           answer=r["raw"])
        if not read.get("model_asked"):
            continue  # a template reads it in the app: the model's kind never matters
        app = (read.get("extraction") or {}).get("kind")
        rows.append({"id": r["id"], "split": item["split"], "truth": item["truth"]["kind"], "model": said,
                     "app": app or said, "read": app is not None})
    return rows


def report(rows: list[dict], n_txn: int) -> dict:
    def acc(key: str, sub: list[dict]) -> float | None:
        return round(sum(1 for r in sub if r[key] == r["truth"]) / len(sub), 4) if sub else None

    out = {"transactions": n_txn, "sent_to_model_and_said_txn": len(rows),
           "model_kind_right": acc("model", rows), "app_kind_right": acc("app", rows)}
    for split in ("seen", "heldout"):
        sub = [r for r in rows if r["split"] == split]
        out[split] = {"n": len(sub), "model": acc("model", sub), "app": acc("app", sub)}
    out["changed"] = Counter(f"{r['model']} -> {r['app']} (truth {r['truth']})"
                             for r in rows if r["model"] != r["app"]).most_common()
    out["still_wrong"] = Counter(f"{r['truth']} -> {r['app']}" for r in rows if r["app"] != r["truth"]).most_common()
    return out


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("runs", nargs="+", type=Path, help="session_extraction .jsonl files")
    a = p.parse_args(argv)
    items = {i["id"]: i for i in extraction.load_items()}
    n_txn = sum(1 for i in items.values() if i["truth"]["is_txn"])
    results = {}
    with ToolsCli() as cli:
        for run in a.runs:
            results[run.stem] = report(kinds(read_jsonl(run), items, cli), n_txn)
    json.dump(results, sys.stdout, indent=2)
    print()
    return 0


if __name__ == "__main__":
    sys.exit(main())
