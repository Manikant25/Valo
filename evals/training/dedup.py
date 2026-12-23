"""Keeps training data away from every eval question and message (#42).

Chat questions use the app's leak rule (`PackExampleSelectorTest`: words are `[\\p{L}\\p{N}]+`
lowercased, word Jaccard >= 0.7 with the same call, or the same question), made stricter here:
- the same question (case and spacing ignored), or
- word Jaccard >= 0.7 with any eval text, whatever the call, or
- word Jaccard >= 0.5 with an eval question that expects the same call.

Eval texts: every question in `evals/sets/*.jsonl` and `evals/seeds/questions.jsonl` (the S5 set,
the held-out balance set, the spot-check set, advice and scam sets, the S1 seeds) and the S1 tool
spike set.

Extraction messages share a format with eval messages by design (the seen formats are what the
model must read), so word overlap can't be the rule there. A message leaks when its text is an
eval message's text (digits and spacing kept), or it is the same transaction (same amount, ref
and account). Held-out formats never go into training, so the extraction held-out split stays
unseen.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass
from pathlib import Path

from evals.generator.io import read_jsonl

EVALS = Path(__file__).resolve().parents[1]
NEAR_DUPLICATE = 0.7
SAME_CALL_NEAR = 0.5
_WORD = re.compile(r"[^\W_]+", re.UNICODE)


def words(text: str) -> frozenset[str]:
    return frozenset(_WORD.findall(text.lower()))


def similarity(a: frozenset[str], b: frozenset[str]) -> float:
    return 0.0 if not a or not b else len(a & b) / len(a | b)


def key(text: str) -> str:
    return " ".join(text.lower().split())


def call_key(call: dict | None) -> str | None:
    if not isinstance(call, dict) or not call.get("tool"):
        return None
    return json.dumps({"tool": call["tool"], "args": call.get("args", {})}, sort_keys=True, ensure_ascii=False)


@dataclass(frozen=True)
class EvalText:
    source: str
    id: str
    text: str
    words: frozenset[str]
    call: str | None


def eval_questions(evals: Path = EVALS) -> list[EvalText]:
    """Every question-like text in the eval sets, seeds and spike set."""
    files = sorted((evals / "sets").glob("*.jsonl")) + [evals / "seeds" / "questions.jsonl",
                                                       evals / "spikes" / "data" / "tool_eval_40.jsonl"]
    out = []
    for path in files:
        if not path.is_file():
            continue
        for row in read_jsonl(path):
            text = row.get("question") or (row.get("text") if path.stem in ("advice", "scam") else None)
            if not text:
                continue
            out.append(EvalText(f"{path.parent.name}/{path.name}", str(row.get("id")), text, words(text),
                                call_key(row.get("expected"))))
    return out


def question_leak(question: str, call: dict | None, evals: list[EvalText]) -> EvalText | None:
    """The eval text `question` is too close to, or None."""
    w, k, c = words(question), key(question), call_key(call)
    for e in evals:
        if key(e.text) == k:
            return e
        s = similarity(w, e.words)
        if s >= NEAR_DUPLICATE or (c is not None and c == e.call and s >= SAME_CALL_NEAR):
            return e
    return None


def eval_messages(evals: Path = EVALS) -> list[dict]:
    """Every SMS / notification the extraction evals and the spot check read."""
    rows = read_jsonl(evals / "fixtures" / "extraction" / "extraction_set.jsonl")
    rows += read_jsonl(evals / "fixtures" / "extraction" / "fewshot.jsonl")
    rows += [r for r in read_jsonl(evals / "sets" / "spot_check.jsonl") if r.get("text") and not r.get("question")]
    return rows


def _txn_key(truth: dict | None) -> tuple | None:
    if not truth or not truth.get("is_txn") or not truth.get("ref_no"):
        return None
    return truth.get("amount"), truth.get("ref_no"), truth.get("account_last4")


class MessageIndex:
    def __init__(self, rows: list[dict]):
        self.texts = {key(r["text"]) for r in rows}
        self.txns = {k for r in rows if (k := _txn_key(r.get("truth")))}

    def leak(self, text: str, truth: dict | None) -> bool:
        k = _txn_key(truth)
        return key(text) in self.texts or (k is not None and k in self.txns)
