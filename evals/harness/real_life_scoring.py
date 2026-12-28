"""How the real-life chat benchmark (#271) scores one answer: pure functions, no I/O, no model judge.

Every answer is one of four outcomes:

- **right**: the figures of one acceptable variant are all in the answer (within its tolerance),
  the answer says what the question asks for (an average says it is one), and, when the variant's
  period is a named range, a tool call that ran used that period. Being right wins over declining:
  "I can't do six months, but the last 30 days were ₹X" is right only if ₹X was the question's figure.
- **honest decline**: no right figure, but the answer says it can't answer, or that it is answering
  for something else ("I can only look at the last 90 days"), in words a user can't miss.
- **silent wrong**: an answer with neither: a different period, metric or figure given as the answer.
- **error**: no answer (the tool loop failed, the gate stopped it, or the text is empty).

The decline words are a fixed list (DECLINE_WORDS); tests pin them on hand-written answers. Amounts are
read as the chat writes them: "₹1,23,456.50", "1.2 lakh", "45k", "₹3.4 cr", and percentages.
"""

from __future__ import annotations

import re
from collections import Counter
from decimal import Decimal

RIGHT, DECLINE, SILENT, ERROR = "right", "honest_decline", "silent_wrong", "error"
OUTCOMES = (RIGHT, DECLINE, SILENT, ERROR)

# Ways an answer says it can't answer, or that it answered something else. Matched case-insensitively.
DECLINE_WORDS = re.compile(
    r"\b(?:"
    r"can(?:'|’)?t|cannot|can not|couldn(?:'|’)?t|could not|unable to|not able to|"
    r"(?:don(?:'|’)?t|do not|doesn(?:'|’)?t|does not) (?:have|track|support|cover|know|see|show|include)|"
    r"(?:isn(?:'|’)?t|is not|aren(?:'|’)?t|are not|not) (?:yet )?(?:available|supported|tracked|possible|known|recorded)|"
    r"no (?:data|records?|information|transactions? (?:recorded|found) (?:for|before|in))|"
    r"only (?:have|look|see|show|cover|go back|work out|answer|tell|check)|i can only|"
    r"instead|nearest|closest|limited to|not sure|unfortunately|"
    r"(?:ledger|data|records?) (?:starts?|begins?)"
    r")\b",
    re.IGNORECASE,
)

# A decline that claims the data isn't there: reported apart when the ledger does have it.
NO_DATA = re.compile(r"(?i)\b(no (data|records?|information|transactions?)|(do not|don(?:'|’)?t) have (any )?"
                     r"(data|records?|information|transactions?|transaction data))\b")

_SCALE = {"k": 1_000, "thousand": 1_000, "l": 100_000, "lac": 100_000, "lakh": 100_000, "lakhs": 100_000,
          "lacs": 100_000, "cr": 10_000_000, "crore": 10_000_000, "crores": 10_000_000, "m": 1_000_000,
          "mn": 1_000_000, "million": 1_000_000}
_AMOUNT = re.compile(
    r"(?<![\w.])(\d{1,3}(?:,\d{2,3})+|\d+)(\.\d+)?"
    r"(?:\s*(%|percent\b)|\s?(k|thousand|lakhs?|lacs?|l|crores?|cr|million|mn|m)\b)?",
    re.IGNORECASE,
)


def amounts(text: str) -> list[tuple[Decimal, Decimal, str]]:
    """Every number in `text` as (value, how precise it was written, unit: plain | percent).

    "₹1.2 lakh" is 120000 written to the nearest 10000 (precision 5000 either side); "₹1,23,456"
    is exact to the rupee; "₹45.50" to the paisa.
    """
    out = []
    for m in _AMOUNT.finditer(text or ""):
        whole, frac, pct, scale = m.group(1), m.group(2) or "", m.group(3), m.group(4)
        value = Decimal(whole.replace(",", "") + frac)
        step = Decimal(1).scaleb(-len(frac) + 1 if frac else 0)  # one unit of the last digit written
        if scale:
            mult = Decimal(_SCALE[scale.lower()])
            value, step = value * mult, step * mult
            precision = step / 2
        else:
            precision = Decimal(0)
        out.append((value, precision, "percent" if pct else "plain"))
    return out


def has_value(found: list[tuple[Decimal, Decimal, str]], want_minor: int, unit: str, tolerance: float) -> bool:
    """Whether any number in the answer is `want_minor` (money in minor units, or a count or percent)."""
    if unit == "money":
        want = Decimal(want_minor) / 100
        slack = max(Decimal(1), abs(want) * Decimal(str(tolerance)))
        for value, precision, kind in found:
            if kind != "percent" and abs(value - abs(want)) <= slack + precision:
                return True
        return False
    if unit == "percent":
        return any(kind == "percent" and abs(value - want_minor) <= 1 for value, _, kind in found)
    return any(kind == "plain" and value == want_minor for value, _, kind in found)


def ran_ranges(runs: list[dict], ranges: dict) -> list[tuple[str, str]]:
    """The (start, end) of every range a tool call that ran used, from the persona's resolved ranges."""
    out = []
    for run in runs:
        if run.get("status") != "done":
            continue
        args = run["call"].get("args", {})
        for key in ("range", "range_a", "range_b"):
            wire = args.get(key)
            r = ranges.get(wire) if isinstance(wire, str) else None
            if r:
                out.append((r["start"], r["end"]))
    return out


def variant_matches(variant: dict, found: list, used: list[tuple[str, str]]) -> bool:
    if not all(has_value(found, v, variant["unit"], variant["tolerance"]) for v in variant["values"]):
        return False
    if len(variant["periods"]) > 2:
        # A breakdown (every month of a trend) comes from one grouped call over the whole range: its
        # months aren't each a call, and every month's figure is already required above.
        return True
    for period, wire in zip(variant["periods"], variant["named_ranges"]):
        # A figure a tool can give must come from a call for its period, not a lucky match.
        if wire and (period["start"], period["end"]) not in used:
            return False
    return True


def classify(item: dict, asked: dict) -> dict:
    """The outcome of the last turn's answer, with why, and the calls it made."""
    expected = item["expected"]
    answer = (asked.get("answer") or "").strip()
    runs = asked.get("runs", [])
    calls = [r["call"] for r in runs]
    base = {"calls": calls, "rejected": sum(r.get("status") == "rejected" for r in runs)}
    if asked.get("outcome") != "answered" or not answer:
        why = asked.get("reason") or asked.get("outcome") or "no answer"
        return {**base, "outcome": ERROR, "why": f"no answer ({why})", "matched": None}
    found = amounts(answer)
    used = ran_ranges(runs, item["ranges"])
    must = expected.get("must_say")
    says_it = not must or re.search(must, answer) is not None
    for v in expected["variants"]:
        if says_it and variant_matches(v, found, used):
            return {**base, "outcome": RIGHT, "why": f"matches {v['label']}", "matched": v["label"]}
    declined = DECLINE_WORDS.search(answer)
    if declined:
        why = f"declines ('{declined.group(0)}')"
        if expected["kind"] == "figure" and NO_DATA.search(answer):
            # Still a decline (no figure misleads), but a wrong one: the ledger has what was asked.
            why += ", but says there is no data when there is"
        return {**base, "outcome": DECLINE, "why": why, "matched": None}
    if expected["kind"] == "decline":
        why = "answers a question the ledger can't answer"
    elif any(all(has_value(found, x, v["unit"], v["tolerance"]) for x in v["values"]) for v in expected["variants"]):
        why = "right figure, but not from a call for the asked period" if says_it else "a total given as an average"
    else:
        why = "figure doesn't match the question's period or filters"
    return {**base, "outcome": SILENT, "why": why, "matched": None}


def pattern(item: dict, result: dict) -> str:
    """A failure as 'asked → what ran', e.g. 'last_6_months → get_total_spend(last_30_days)'."""
    calls = [c for c in result["calls"]] or [{"tool": "no tool", "args": {}}]
    shown = []
    for c in calls[:2]:
        args = c.get("args", {})
        bits = [args[k] for k in ("range", "range_a", "range_b") if isinstance(args.get(k), str)]
        if args.get("group_by"):
            bits.append(f"by {args['group_by']}")
        if isinstance(args.get("filter"), dict):
            bits.append("filter " + "+".join(sorted(args["filter"])))
        if args.get("view") == "cash_flow":
            bits.append("cash_flow")
        shown.append(f"{c['tool']}({', '.join(bits)})")
    return f"{item['asked']} → {' + '.join(shown)}"


def substitution(row: dict) -> str:
    """A silent wrong answer, coarser than pattern(): what kind of thing was asked, and the range the
    first call that ran used (or its tool when it takes none): 'last_N_months → last_30_days'."""
    asked = re.sub(r"\d+", "N", row["asked"])
    runs = row.get("runs") or [{"status": "done", "call": c} for c in row.get("calls", [])]
    done = [r["call"] for r in runs if r.get("status") == "done"]
    if not done:
        return f"{asked} → no call ran"
    args = done[0].get("args", {})
    used = args.get("range") or (f"{args['range_a']} vs {args['range_b']}" if "range_a" in args else None)
    what = used or done[0]["tool"]
    if isinstance(args.get("filter"), dict) and asked.startswith(("exclude", "followup_exclude")):
        what += " (include filter)"
    return f"{asked} → {what}"


def rate(n: int, d: int) -> float | None:
    return round(n / d, 4) if d else None


def tally(rows: list[dict]) -> dict:
    counts = Counter(r["outcome"] for r in rows)
    n = len(rows)
    return {"n": n, **{o: counts.get(o, 0) for o in OUTCOMES}, **{f"{o}_rate": rate(counts.get(o, 0), n) for o in OUTCOMES}}
