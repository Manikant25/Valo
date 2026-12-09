"""Integer-paise money formatting. No floats anywhere in the money path."""

from __future__ import annotations

import re

# Number styles a format can use for amounts. The currency marker (Rs., INR, ₹)
# is part of the template text, not of the style.
AMOUNT_STYLES = (
    "2dp",              # 1234.50
    "grouped_2dp",      # 1,234.50   (Indian grouping: 1,23,456.50)
    "grouped_compact",  # 1,234      (1,234.50 when there are paise)
    "compact",          # 1234       (1234.50 when there are paise)
    "short",            # 1234.5 / 1234.0 (trailing zero of the paise trimmed)
)


def rupees(paise: int) -> int:
    return paise // 100


def indian_group(n: int) -> str:
    """12345678 -> '1,23,45,678'."""
    if n < 0:
        raise ValueError("negative amounts are rendered by the template, not the number")
    s = str(n)
    if len(s) <= 3:
        return s
    head, tail = s[:-3], s[-3:]
    parts = []
    while len(head) > 2:
        parts.insert(0, head[-2:])
        head = head[:-2]
    if head:
        parts.insert(0, head)
    return ",".join(parts) + "," + tail


def format_amount(paise: int, style: str) -> str:
    if not isinstance(paise, int) or isinstance(paise, bool):
        raise TypeError(f"amount must be int paise, got {type(paise).__name__}")
    if paise < 0:
        raise ValueError("amount must be non-negative")
    whole, frac = divmod(paise, 100)
    if style == "2dp":
        return f"{whole}.{frac:02d}"
    if style == "grouped_2dp":
        return f"{indian_group(whole)}.{frac:02d}"
    if style == "grouped_compact":
        return indian_group(whole) if frac == 0 else f"{indian_group(whole)}.{frac:02d}"
    if style == "compact":
        return str(whole) if frac == 0 else f"{whole}.{frac:02d}"
    if style == "short":
        digits = f"{frac:02d}".rstrip("0") or "0"
        return f"{whole}.{digits}"
    raise ValueError(f"unknown amount style {style!r}")


def parse_amounts(text: str) -> list[int]:
    """Every number-looking token in `text`, as paise. Used by tests to check
    the ground truth independently of the formatter."""
    out = []
    for m in re.finditer(r"(?<![\d,])(\d{1,3}(?:,\d{2})*,\d{3}|\d+)(?:\.(\d{1,2}))?(?!\d)", text):
        whole = int(m.group(1).replace(",", ""))
        frac = m.group(2) or "0"
        frac = int(frac.ljust(2, "0"))
        out.append(whole * 100 + frac)
    return out
