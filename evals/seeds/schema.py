"""Validate expected (or model-produced) tool calls against evals/seeds/tools.json."""

from __future__ import annotations

import json
from pathlib import Path

TOOLS_PATH = Path(__file__).resolve().parent / "tools.json"
QUESTIONS_PATH = Path(__file__).resolve().parent / "questions.jsonl"

QUESTION_CATEGORIES = (
    "total_picture", "owed", "explain_balance", "comparison", "fuzzy_concept", "affordability",
    "goal", "forgotten", "recurring", "out_of_scope", "scam",
)
NO_TOOL_HANDLING = {"out_of_scope": "decline_out_of_scope", "scam": "scam_warning"}


def load_tools(path: Path = TOOLS_PATH) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def load_questions(path: Path = QUESTIONS_PATH) -> list[dict]:
    with open(path, encoding="utf-8") as fh:
        return [json.loads(line) for line in fh if line.strip()]


def _is_int(x) -> bool:
    return isinstance(x, int) and not isinstance(x, bool)


def validate_call(schema: dict, tool: str, args: dict, *, instruments: set[str] | None = None,
                  goals: set[str] | None = None, merchants: set[str] | None = None) -> list[str]:
    """Problems with a tool call; empty when valid. Optional sets check that
    instrument ids, goal ids and merchant names exist for the persona."""
    tools = {t["name"]: t for t in schema["tools"]}
    enums = schema["enums"]
    if tool not in tools:
        return [f"unknown tool {tool!r}"]
    if not isinstance(args, dict):
        return ["args must be an object"]
    spec = tools[tool]["args"]
    errors = []
    for name in args:
        if name not in spec:
            errors.append(f"{tool}: unknown argument {name!r}")
    for name, a in spec.items():
        if name not in args:
            if a.get("required"):
                errors.append(f"{tool}: missing required {name!r}")
            continue
        v = args[name]
        t = a["type"]
        if t == "enum":
            if v not in enums[a["enum"]]:
                errors.append(f"{tool}.{name}: {v!r} not in {a['enum']}")
        elif t == "integer":
            if not _is_int(v):
                errors.append(f"{tool}.{name}: must be an integer")
            else:
                if "minimum" in a and v < a["minimum"]:
                    errors.append(f"{tool}.{name}: below {a['minimum']}")
                if "maximum" in a and v > a["maximum"]:
                    errors.append(f"{tool}.{name}: above {a['maximum']}")
        elif t == "instrument":
            if not isinstance(v, str):
                errors.append(f"{tool}.{name}: must be an instrument id")
            elif instruments is not None and v not in instruments:
                errors.append(f"{tool}.{name}: unknown instrument {v!r}")
        elif t == "goal":
            if not isinstance(v, str):
                errors.append(f"{tool}.{name}: must be a goal id")
            elif goals is not None and v not in goals:
                errors.append(f"{tool}.{name}: unknown goal {v!r}")
        elif t == "currency":
            if not (isinstance(v, str) and len(v) == 3 and v.isascii() and v.isalpha() and v.isupper()):
                errors.append(f"{tool}.{name}: must be an ISO 4217 code")
        elif t == "filter":
            errors += _validate_filter(schema, f"{tool}.{name}", v, instruments, merchants)
        else:
            errors.append(f"{tool}.{name}: unknown schema type {t}")
    return errors


def _validate_filter(schema: dict, where: str, v, instruments, merchants) -> list[str]:
    keys = schema["types"]["filter"]["keys"]
    enums = schema["enums"]
    if not isinstance(v, dict) or not v:
        return [f"{where}: filter must be a non-empty object"]
    errors = []
    for k, items in v.items():
        if k not in keys:
            errors.append(f"{where}: unknown filter key {k!r}")
            continue
        if not isinstance(items, list) or not items or not all(isinstance(i, str) for i in items):
            errors.append(f"{where}.{k}: must be a non-empty list of strings")
            continue
        if len(set(items)) != len(items):
            errors.append(f"{where}.{k}: duplicates")
        kind = keys[k]
        if kind["type"] == "enum_list":
            bad = [i for i in items if i not in enums[kind["enum"]]]
            if bad:
                errors.append(f"{where}.{k}: {bad} not in {kind['enum']}")
        elif k == "instruments" and instruments is not None:
            bad = [i for i in items if i not in instruments]
            if bad:
                errors.append(f"{where}.{k}: unknown instruments {bad}")
        elif k == "merchants" and merchants is not None:
            bad = [i for i in items if i not in merchants]
            if bad:
                errors.append(f"{where}.{k}: unknown merchants {bad}")
    return errors
