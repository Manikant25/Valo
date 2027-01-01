"""Load and validate the sender format catalogue (evals/formats/catalogue.json)."""

from __future__ import annotations

import json
import re
import string
from dataclasses import dataclass, field
from pathlib import Path

CATALOGUE_PATH = Path(__file__).resolve().parent.parent / "formats" / "catalogue.json"

# INVESTMENT (#294): money put into a fund, deposit or broker, or paid back out of one. No format
# lists it: a bank prints it as any payment or credit (render.printed_kind).
TXN_KINDS = (
    "PURCHASE", "INCOME", "INTERNAL_TRANSFER", "CARD_BILL_PAYMENT", "TOPUP", "ATM_WITHDRAWAL",
    "REFUND", "REVERSAL", "FEE", "INTEREST", "EMI", "FAILED", "INVESTMENT",
)
DIRECTIONS = ("DEBIT", "CREDIT")
INSTRUMENT_TYPES = ("BANK_ACCOUNT", "DEBIT_CARD", "CREDIT_CARD", "UPI_HANDLE", "UPI_LITE", "WALLET", "BNPL", "CASH")
LEDGER_CHANNELS = (
    "upi", "upi_lite", "card", "debit_card", "neft", "imps", "nach", "autopay", "netbanking",
    "atm", "wallet", "bnpl", "cash", "interest", "charge",
)
CATEGORIES = (
    "bank", "card", "upi_app", "upi_lite", "wallet", "bnpl", "failed_reversal", "statement",
    "mandate", "info", "otp", "promo", "scam",
)
NOISE_CATEGORIES = ("otp", "promo", "scam")
CLASSES = (
    "transaction", "statement", "mandate", "reminder", "balance_info", "collect_request",
    "otp", "promo", "scam",
)
SOURCES = ("txn", "txn_context", "card_cycle", "bnpl_cycle", "mandate", "mandate_notice", "noise")

# placeholder -> truth field it fills (others carry no ground truth)
TRUTH_PLACEHOLDERS = {
    "amount": "amount",
    "balance": "balance",
    "account": "account_last4",
    "card": "account_last4",
    "date": "date",
    "merchant": "merchant",
    "ref_no": "ref_no",
    "currency": "currency",
}
# Every message's truth has these; a foreign-currency format's also has `currency`.
TRUTH_FIELDS = ("is_txn", "kind", "amount", "direction", "account_last4", "merchant", "ref_no", "balance", "date")

# seen: generator v0 and v1; heldout: the S1 extraction set (and v1 for the promoted ones);
# v1: generator v1 only, never the v0 fixtures or the extraction set (so adding one changes neither).
SPLITS = ("seen", "heldout", "v1")

OPTIONAL_SEGMENT = re.compile(r"\[\[(.*?)\]\]", re.S)


def placeholders(template: str) -> list[str]:
    names = []
    for _, name, spec, conv in string.Formatter().parse(template.replace("[[", "").replace("]]", "")):
        if name is None:
            continue
        if spec or conv or not name.isidentifier():
            raise ValueError(f"placeholders must be plain {{name}}: {name!r} in {template!r}")
        names.append(name)
    return names


@dataclass(frozen=True)
class Format:
    id: str
    split: str
    category: str
    channel: str
    sender: str
    cls: str
    is_txn: bool
    source: str
    template: str
    fields: tuple[str, ...]
    styles: dict
    balance_semantics: str | None
    applies_to: dict = field(default_factory=dict)
    notes: str = ""

    @property
    def is_noise(self) -> bool:
        return self.category in NOISE_CATEGORIES

    @property
    def placeholders(self) -> list[str]:
        return placeholders(self.template)

    def style(self, key: str, default: str | None = None) -> str | None:
        return self.styles.get(key, default)


@dataclass(frozen=True)
class Catalogue:
    raw: dict
    formats: tuple[Format, ...]

    def by_id(self, fid: str) -> Format:
        for f in self.formats:
            if f.id == fid:
                return f
        raise KeyError(fid)

    def select(self, *, split: str | None = None, noise: bool | None = None) -> list[Format]:
        out = []
        for f in self.formats:
            if split is not None and f.split != split:
                continue
            if noise is not None and f.is_noise != noise:
                continue
            out.append(f)
        return out


def validate(raw: dict) -> list[str]:
    """Return a list of problems (empty when the catalogue is valid)."""
    errors: list[str] = []
    known = set(raw.get("placeholders", {}))
    style_values = raw.get("styles", {})
    seen_ids = set()
    for i, f in enumerate(raw.get("formats", [])):
        where = f.get("id", f"#{i}")
        for key in ("id", "split", "category", "channel", "sender", "class", "is_txn", "source", "template", "fields", "styles", "notes"):
            if key not in f:
                errors.append(f"{where}: missing {key}")
        if errors and errors[-1].startswith(f"{where}: missing"):
            continue
        if f["id"] in seen_ids:
            errors.append(f"{where}: duplicate id")
        seen_ids.add(f["id"])
        if f["split"] not in SPLITS:
            errors.append(f"{where}: bad split {f['split']}")
        if f["category"] not in CATEGORIES:
            errors.append(f"{where}: bad category {f['category']}")
        if f["channel"] not in ("sms", "notification"):
            errors.append(f"{where}: bad channel {f['channel']}")
        if f["sender"] not in style_values.get("sender", ()):
            errors.append(f"{where}: bad sender style {f['sender']}")
        if f["class"] not in CLASSES:
            errors.append(f"{where}: bad class {f['class']}")
        if f["source"] not in SOURCES:
            errors.append(f"{where}: bad source {f['source']}")
        if f["is_txn"] != (f["class"] == "transaction"):
            errors.append(f"{where}: is_txn must be true exactly for class=transaction")
        try:
            names = placeholders(f["template"])
        except ValueError as e:
            errors.append(f"{where}: {e}")
            continue
        unknown = sorted(set(names) - known)
        if unknown:
            errors.append(f"{where}: unknown placeholders {unknown}")
        carried = sorted({TRUTH_PLACEHOLDERS[n] for n in names if n in TRUTH_PLACEHOLDERS})
        if carried != sorted(f["fields"]):
            errors.append(f"{where}: fields {sorted(f['fields'])} do not match template placeholders {carried}")
        if re.search(r"\d{3,}", f["template"]):
            errors.append(f"{where}: template contains a literal number; use a placeholder")
        for key, value in f["styles"].items():
            if key in ("account", "card", "counter_account"):
                allowed = style_values["account"]
            else:
                allowed = style_values.get(key)
            if allowed is None or value not in allowed:
                errors.append(f"{where}: bad style {key}={value}")
        needs_style = {"amount": "amount", "total_due": "amount", "min_due": "amount", "offer_amount": "amount",
                       "balance": "amount", "outstanding": "amount", "date": "date", "due_date": "date",
                       "time": "time", "account": "account", "card": "card", "merchant": "merchant"}
        for n in names:
            if n in needs_style and needs_style[n] not in f["styles"]:
                errors.append(f"{where}: placeholder {n} needs styles.{needs_style[n]}")
        if f["source"] in ("txn", "txn_context"):
            at = f.get("applies_to") or {}
            if not at.get("instrument_types") or not at.get("directions"):
                errors.append(f"{where}: applies_to needs instrument_types and directions")
            for t in at.get("instrument_types", ()):
                if t not in INSTRUMENT_TYPES:
                    errors.append(f"{where}: bad instrument type {t}")
            for d in at.get("directions", ()):
                if d not in DIRECTIONS:
                    errors.append(f"{where}: bad direction {d}")
            for k in at.get("kinds", ()):
                if k not in TXN_KINDS:
                    errors.append(f"{where}: bad kind {k}")
            for c in at.get("channels", ()):
                if c not in LEDGER_CHANNELS:
                    errors.append(f"{where}: bad ledger channel {c}")
            if not isinstance(at.get("fx", False), bool):
                errors.append(f"{where}: applies_to.fx must be true or false")
            if "currency" in names and not at.get("fx"):
                errors.append(f"{where}: only a foreign-currency format (applies_to.fx) prints {{currency}}")
            if f["source"] == "txn" and not at.get("kinds"):
                errors.append(f"{where}: transaction formats must list kinds")
        if f.get("balance_semantics") not in (None, "available_balance", "available_limit"):
            errors.append(f"{where}: bad balance_semantics")
        if ("balance" in names) != (f.get("balance_semantics") is not None):
            errors.append(f"{where}: balance_semantics must be set exactly when {{balance}} is used")
    return errors


def load(path: Path = CATALOGUE_PATH) -> Catalogue:
    raw = json.loads(path.read_text(encoding="utf-8"))
    errors = validate(raw)
    if errors:
        raise ValueError("invalid catalogue:\n  " + "\n  ".join(errors))
    formats = tuple(
        Format(
            id=f["id"], split=f["split"], category=f["category"], channel=f["channel"], sender=f["sender"],
            cls=f["class"], is_txn=f["is_txn"], source=f["source"], template=f["template"],
            fields=tuple(f["fields"]), styles=dict(f["styles"]), balance_semantics=f.get("balance_semantics"),
            applies_to=dict(f.get("applies_to") or {}), notes=f["notes"],
        )
        for f in raw["formats"]
    )
    return Catalogue(raw=raw, formats=formats)
