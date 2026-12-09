"""Template learning prototype (PROJECT.md §8, LearnedTemplate).

One verified extraction of a message becomes a regex for that sender's format:
each extracted value is located in the text and replaced by a typed capture
group, the rest is kept literally (digit runs such as times and helplines are
generalised to \\d+). Later messages from the same sender that fully match are
parsed without the LLM.

`simulate` replays a persona inbox in time order: template hit -> parse; miss ->
extractor (LLM or oracle) -> learn a template if the extraction is verified.
Kind is not a template field (the KindClassifier owns it), so template
precision is over the other seven fields.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field

from evals.spikes.normalise import last4, number_tokens, parse_amount, parse_date

SLOT_FIELDS = ("amount", "balance", "date", "account_last4", "merchant", "ref_no")
CHECK_FIELDS = ("amount", "direction", "account_last4", "merchant", "ref_no", "balance", "date")
_AMOUNT = r"(\d[\d,]*(?:\.\d{1,2})?)"
SLOT_RE = {
    "amount": _AMOUNT,
    "balance": _AMOUNT,
    "account_last4": r"(\d{4})",
    "ref_no": r"([A-Za-z0-9]+)",
    "merchant": r"(.+?)",
    "date": r"(.+?)",
}
_HEADER = re.compile(r"^[A-Z]{2}-([A-Z0-9]{3,10})(?:-[A-Z])?$")


def sender_key(sender: str) -> str:
    """'VM-TIDEBK-T' and 'AD-TIDEBK' share a key; app names and numbers are kept."""
    m = _HEADER.match(sender or "")
    return m.group(1) if m else (sender or "")


@dataclass
class Template:
    sender: str
    pattern: str
    slots: tuple[str, ...]
    direction: str
    source_id: str
    hits: int = 0
    regex: re.Pattern = field(init=False, repr=False)

    def __post_init__(self):
        self.regex = re.compile(self.pattern, re.S)

    def parse(self, text: str, received_at: str | None) -> dict | None:
        m = self.regex.fullmatch(text)
        if not m:
            return None
        out = {"is_txn": True, "kind": None, "direction": self.direction,
               "amount": None, "balance": None, "date": None, "account_last4": None, "merchant": None,
               "ref_no": None}
        for name, value in zip(self.slots, m.groups()):
            if name in ("amount", "balance"):
                out[name] = parse_amount(value)
                if out[name] is None:
                    return None
            elif name == "date":
                out["date"] = parse_date(value, received_at)
                if out["date"] is None:
                    return None
            else:
                out[name] = value
        return out


def _literal(segment: str) -> str:
    return "".join(r"\d+" if part.isdigit() else re.escape(part) for part in re.split(r"(\d+)", segment) if part)


def _span_of(text: str, name: str, value: str, taken: list[tuple[int, int]]) -> tuple[int, int] | None:
    def free(s, e):
        return all(e <= a or s >= b for a, b in taken)
    if name in ("amount", "balance"):
        toks = [t for t in number_tokens(text) if t[0] == value and free(t[2], t[3])]
        if not toks:
            return None
        t = toks[-1] if name == "balance" else toks[0]
        return t[2], t[3]
    if name == "account_last4":
        rx = re.compile(r"(?<!\d)" + re.escape(value) + r"(?!\d)")
    elif name == "ref_no":
        rx = re.compile(r"(?<![A-Za-z0-9])" + re.escape(value) + r"(?![A-Za-z0-9])")
    else:
        rx = re.compile(re.escape(value))
    for m in rx.finditer(text):
        if free(m.start(), m.end()):
            return m.start(), m.end()
    return None


def learn(text: str, sender: str, printed: dict, direction: str | None, source_id: str = "") -> Template | None:
    """printed: the extraction with amount/balance/date as printed strings.
    None when a value cannot be found in the text (nothing safe to learn)."""
    if direction not in ("DEBIT", "CREDIT") or not printed.get("amount"):
        return None
    spans = []
    taken: list[tuple[int, int]] = []
    # Long, specific values first so short ones cannot land inside them.
    for name in ("merchant", "ref_no", "date", "amount", "balance", "account_last4"):
        value = printed.get(name)
        if value is None:
            continue
        value = str(value)
        if name == "account_last4":
            value = last4(value) or ""
            if not value:
                return None
        span = _span_of(text, name, value, taken)
        if span is None:
            return None
        taken.append(span)
        spans.append((span[0], span[1], name))
    spans.sort()
    parts, slots, pos = [], [], 0
    for s, e, name in spans:
        parts.append(_literal(text[pos:s]))
        parts.append(SLOT_RE[name])
        slots.append(name)
        pos = e
    parts.append(_literal(text[pos:]))
    return Template(sender=sender_key(sender), pattern="".join(parts), slots=tuple(slots), direction=direction,
                    source_id=source_id)


def fields_match(parsed: dict, truth: dict) -> bool:
    return all(parsed.get(f) == truth.get(f) for f in CHECK_FIELDS)


def simulate(messages: list[dict], extractor, *, verify: str) -> dict:
    """extractor(message) -> {"printed": raw model object, "pred": normalised} or None.
    verify: "confirmed" (the user confirms the extraction, simulated with the
    ground truth) or "validator" (auto-learn whenever the validator passes).
    """
    templates: dict[str, list[Template]] = {}
    rows = []
    for m in sorted(messages, key=lambda x: x["received_at"]):
        truth = m["truth"]
        key = sender_key(m["sender"])
        hit = None
        for t in templates.get(key, []):
            parsed = t.parse(m["text"], m["received_at"])
            if parsed is not None:
                hit = (t, parsed)
                break
        row = {"id": m["id"], "format_id": m["format_id"], "is_txn": truth["is_txn"]}
        if hit:
            t, parsed = hit
            t.hits += 1
            row.update(path="template", correct=truth["is_txn"] and fields_match(parsed, truth),
                       template_from=t.source_id)
            rows.append(row)
            continue
        row["path"] = "llm"
        out = extractor(m)
        learned = False
        if out and out.get("pred") and out["pred"].get("is_txn") and out.get("validator_ok"):
            ok = verify == "validator" or (truth["is_txn"] and fields_match(out["pred"], truth))
            if ok:
                tpl = learn(m["text"], m["sender"], out["printed"], out["pred"].get("direction"), m["id"])
                if tpl is not None:
                    templates.setdefault(key, []).append(tpl)
                    learned = True
        row["learned"] = learned
        rows.append(row)
    return {"rows": rows, "templates": [t for ts in templates.values() for t in ts]}


def summarise(rows: list[dict], templates: list[Template]) -> dict:
    txn = [r for r in rows if r["is_txn"]]
    hits = [r for r in rows if r["path"] == "template"]
    txn_hits = [r for r in hits if r["is_txn"]]
    by_format: dict[str, dict] = {}
    for r in txn:
        f = by_format.setdefault(r["format_id"], {"txn_messages": 0, "template_hits": 0, "template_correct": 0})
        f["txn_messages"] += 1
        if r["path"] == "template":
            f["template_hits"] += 1
            f["template_correct"] += int(r["correct"])

    def rate(a, b):
        return round(a / b, 4) if b else None
    return {
        "messages": len(rows),
        "txn_messages": len(txn),
        "templates_learned": len(templates),
        "llm_calls": sum(1 for r in rows if r["path"] == "llm"),
        "llm_calls_on_txn_messages": sum(1 for r in txn if r["path"] == "llm"),
        "template_hits": len(hits),
        "coverage_of_txn_messages": rate(len(txn_hits), len(txn)),
        "precision_all_fields_but_kind": rate(sum(r["correct"] for r in hits), len(hits)),
        "non_txn_matched_by_template": sum(1 for r in hits if not r["is_txn"]),
        "by_format": dict(sorted(by_format.items())),
    }
