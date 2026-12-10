"""Deterministic conversion of printed values to ledger units.

The model copies amounts, balances and dates exactly as printed; this module
turns them into integer paise and ISO dates, the way the app's Kotlin parser
will. Keeping arithmetic and calendar logic out of the model is a core rule
(PROJECT.md §4), and printed spans are also what the validator and the
template learner need.
"""

from __future__ import annotations

import re
from datetime import date, datetime, timedelta

AMOUNT_RE = re.compile(r"^\d[\d,]*(?:\.\d{1,2})?$")
# A number token as it appears in running text (Indian or plain grouping).
NUMBER_TOKEN_RE = re.compile(r"(?<![\d,])(?<!\d\.)(\d{1,3}(?:,\d{2})*,\d{3}|\d+)(?:\.(\d{1,2}))?(?![\d])")

MONTHS = {m: i + 1 for i, m in enumerate(
    ("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"))}
_MON = r"(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*"

# Order matters: ISO first so 2026-03-29 is not read as dd-mm-yy.
DATE_PATTERNS = (
    ("ymd", re.compile(r"(?<!\d)(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?!\d)")),
    ("dmy", re.compile(r"(?<!\d)(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})(?!\d)")),
    ("d_mon_y", re.compile(r"(?<!\d)(\d{1,2})[\s-]?" + _MON + r"(?:[\s,-]*(\d{4}|\d{2})(?![\d:]))?", re.I)),
    ("mon_d_y", re.compile(r"\b" + _MON + r"\s+(\d{1,2})(?:,?\s+(\d{4}))?(?!\d)", re.I)),
)


def parse_amount(value) -> int | None:
    """'1,41,989.09' -> 14198909. Accepts the printed string (or a bare number
    when no grammar forced a string). None when it is not a plain amount."""
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value * 100
    if isinstance(value, float):
        value = repr(value)
    if not isinstance(value, str):
        return None
    s = value.strip()
    s = re.sub(r"^(?:rs\.?|inr|₹)\s*", "", s, flags=re.I).strip()
    if not AMOUNT_RE.match(s):
        return None
    whole, _, frac = s.replace(",", "").partition(".")
    return int(whole) * 100 + int(frac.ljust(2, "0") or "0")


def number_tokens(text: str) -> list[tuple[str, int, int, int]]:
    """Every amount-looking token: (printed, paise, start, end)."""
    out = []
    for m in NUMBER_TOKEN_RE.finditer(text):
        printed = m.group(0)
        out.append((printed, parse_amount(printed), m.start(), m.end()))
    return out


def _year(y: str | None, ref: date) -> int | None:
    if y is None:
        return None
    n = int(y)
    return 2000 + n if n < 100 else n


def _make(y: int | None, m: int, d: int, ref: date | None) -> date | None:
    infer = y is None
    if infer:
        if ref is None:
            return None
        y = ref.year
    try:
        out = date(y, m, d)
    except ValueError:
        return None
    if infer and ref is not None and out > ref + timedelta(days=1):
        try:
            out = date(y - 1, m, d)
        except ValueError:
            return None
    return out


def _match_date(kind: str, m: re.Match, ref: date | None) -> date | None:
    g = m.groups()
    if kind == "ymd":
        return _make(int(g[0]), int(g[1]), int(g[2]), ref)
    if kind == "dmy":
        return _make(_year(g[2], ref), int(g[1]), int(g[0]), ref)
    if kind == "d_mon_y":
        return _make(_year(g[2], ref), MONTHS[g[1][:3].lower()], int(g[0]), ref)
    if kind == "mon_d_y":
        return _make(_year(g[2], ref), MONTHS[g[0][:3].lower()], int(g[1]), ref)
    return None


def _ref_date(received_at: str | None) -> date | None:
    if not received_at:
        return None
    return datetime.fromisoformat(received_at).date()


def parse_date(value, received_at: str | None = None) -> str | None:
    """A printed date ('07-Mar-26', '10Feb26', '8 Jan', '2026-03-29:18:14') as
    ISO. A missing year comes from the received date (never in the future)."""
    if not isinstance(value, str) or not value.strip():
        return None
    ref = _ref_date(received_at)
    best = None
    for kind, rx in DATE_PATTERNS:
        for m in rx.finditer(value):
            d = _match_date(kind, m, ref)
            if d is not None and (best is None or m.start() < best[0]):
                best = (m.start(), d)
        if best is not None:
            break
    return best[1].isoformat() if best else None


def date_spans(text: str, received_at: str | None = None) -> list[tuple[str, str, int, int]]:
    """Every date-looking span in the text: (printed, iso, start, end)."""
    ref = _ref_date(received_at)
    taken: list[tuple[int, int]] = []
    out = []
    for kind, rx in DATE_PATTERNS:
        for m in rx.finditer(text):
            if any(m.start() < e and s < m.end() for s, e in taken):
                continue
            d = _match_date(kind, m, ref)
            if d is None:
                continue
            printed = m.group(0).rstrip(" ,-")
            taken.append((m.start(), m.start() + len(printed)))
            out.append((printed, d.isoformat(), m.start(), m.start() + len(printed)))
    return sorted(out, key=lambda t: t[2])


def last4(value) -> str | None:
    if not isinstance(value, str):
        if isinstance(value, int) and not isinstance(value, bool):
            value = str(value)
        else:
            return None
    digits = re.sub(r"\D", "", value)
    return digits[-4:] if len(digits) >= 4 else None


def clean_text(value) -> str | None:
    if not isinstance(value, str):
        return None if value is None else str(value)
    s = value.strip()
    return s or None


def printed_spans(text: str, truth: dict, received_at: str | None = None) -> dict:
    """Locate the printed form of each ground-truth value in the text; used to
    build few-shot answers and oracle templates. Missing values stay None."""
    out = {"amount": None, "balance": None, "date": None}
    tokens = number_tokens(text)
    if truth.get("amount") is not None:
        hits = [t for t in tokens if t[1] == truth["amount"]]
        if hits:
            out["amount"] = hits[0][0]
    if truth.get("balance") is not None:
        hits = [t for t in tokens if t[1] == truth["balance"]]
        if hits:
            out["balance"] = hits[-1][0]
    if truth.get("date") is not None:
        hits = [s for s in date_spans(text, received_at) if s[1] == truth["date"]]
        if hits:
            out["date"] = hits[0][0]
    return out
