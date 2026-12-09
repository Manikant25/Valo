"""Deterministic, diff-friendly JSON writers (UTF-8, LF, one record per line)."""

from __future__ import annotations

import json
from pathlib import Path


def _one_line(x) -> str:
    return json.dumps(x, ensure_ascii=False, separators=(", ", ": "))


def dumps_document(obj: dict) -> str:
    """A JSON object with scalar fields on their own lines and lists of objects
    written one object per line."""
    lines = ["{"]
    items = list(obj.items())
    for i, (k, v) in enumerate(items):
        comma = "," if i < len(items) - 1 else ""
        if isinstance(v, list) and v and all(isinstance(x, dict) for x in v):
            lines.append(f"  {json.dumps(k)}: [")
            for j, x in enumerate(v):
                lines.append("    " + _one_line(x) + ("," if j < len(v) - 1 else ""))
            lines.append("  ]" + comma)
        else:
            lines.append(f"  {json.dumps(k)}: {_one_line(v)}{comma}")
    lines.append("}")
    return "\n".join(lines) + "\n"


def write_text(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(text)


def write_document(path: Path, obj: dict) -> None:
    write_text(path, dumps_document(obj))


def write_jsonl(path: Path, rows: list[dict]) -> None:
    write_text(path, "".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows))


def read_jsonl(path: Path) -> list[dict]:
    with open(path, encoding="utf-8") as fh:
        return [json.loads(line) for line in fh if line.strip()]


def read_json(path: Path) -> dict:
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)
