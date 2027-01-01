"""Shared checks for rendered messages and their ground truth."""

from __future__ import annotations

import re
from datetime import date
from pathlib import Path

from evals.generator.catalogue import OPTIONAL_SEGMENT, TRUTH_FIELDS, Format, placeholders
from evals.generator.dates import format_date
from evals.generator.money import format_amount, parse_amounts
from evals.generator.render import LedgerView
from evals.generator.world import REAL_NAME_DENYLIST

EVALS_DIR = Path(__file__).resolve().parent.parent
FIXTURES = EVALS_DIR / "fixtures"
FIXTURES_V1 = FIXTURES / "v1"
PERSONAS = ("salaried", "freelancer", "student", "family")
# Generator v1 adds the traveller (euros and dollars on a rupee card) and the investor (money moved
# to an own account Valo doesn't read, and into funds: #294); neither has a v0 fixture.
V1_PERSONAS = PERSONAS + ("traveller", "investor")

_DENY = re.compile(r"\b(" + "|".join(re.escape(n) for n in REAL_NAME_DENYLIST) + r")\b", re.IGNORECASE)


def real_names_in(text: str) -> list[str]:
    return _DENY.findall(text)


def required_placeholders(fmt: Format) -> set[str]:
    return set(placeholders(OPTIONAL_SEGMENT.sub("", fmt.template)))


def check_truth(msg: dict, fmt: Format, view: LedgerView) -> None:
    """Assert the message's ground truth matches its rendered text and its ledger entry."""
    t = msg["truth"]
    text = msg["text"]
    where = f"{msg.get('id')} [{fmt.id}] {text!r}"
    fx = view.txns[msg["ledger_ids"][0]].get("fx") if t["is_txn"] else None
    assert list(t) == list(TRUTH_FIELDS) + (["currency"] if fx and "currency" in fmt.fields else []), where
    assert msg["class"] == fmt.cls, where
    if not t["is_txn"]:
        assert not fmt.is_txn, where
        assert all(t[k] is None for k in TRUTH_FIELDS if k != "is_txn"), where
        assert msg["ledger_ids"] == [], where
        return
    assert fmt.is_txn, where
    assert len(msg["ledger_ids"]) == 1, where
    e = view.txns[msg["ledger_ids"][0]]
    inst = view.inst[e["instrument_id"]]
    if "currency" in t:
        # a spend abroad: the text prints what was spent, in its currency; the ledger has the rupee bill
        assert (t["currency"], t["amount"]) == (fx["currency"], fx["amount_minor"]), where
        assert f"{t['currency']} {format_amount(t['amount'], fmt.style('amount', '2dp'))}" in text, where
        assert (t["kind"], t["direction"]) == (e["kind"], e["direction"]), where
    else:
        assert (t["kind"], t["direction"], t["amount"]) == (e["kind"], e["direction"], e["amount_paise"]), where
    assert isinstance(t["amount"], int) and t["amount"] > 0, where

    style = fmt.style("amount", "2dp")
    assert format_amount(t["amount"], style) in text, where
    assert t["amount"] in parse_amounts(text), where

    required = {f for f in required_placeholders(fmt)}
    carried = set(fmt.fields)
    for field in ("account_last4", "merchant", "ref_no", "balance", "date"):
        if field not in carried:
            assert t[field] is None, f"{where}: {field} not carried by the format"

    if "account" in required or "card" in required:
        assert t["account_last4"] is not None, where
    if t["account_last4"] is not None:
        via = view.inst.get(e["via_instrument_id"]) if e["via_instrument_id"] else None
        assert t["account_last4"] in {inst["last4"], via["last4"] if via else None}, where
        assert re.fullmatch(r"\d{4}", t["account_last4"]), where
        assert t["account_last4"] in text, where

    if "merchant" in required:
        assert t["merchant"] is not None, where
    if t["merchant"] is not None:
        assert t["merchant"] in text, where

    if "ref_no" in required:
        assert t["ref_no"] == e["ref_no"] and t["ref_no"] is not None, where
    if t["ref_no"] is not None:
        assert t["ref_no"] in text, where

    if "balance" in required:
        assert t["balance"] is not None, where
    if t["balance"] is not None:
        assert isinstance(t["balance"], int), where
        assert format_amount(t["balance"], style) in text, where
        assert t["balance"] in parse_amounts(text), where
        if inst["type"] == "CREDIT_CARD":
            assert fmt.balance_semantics == "available_limit", where
            assert t["balance"] == inst["credit_limit_paise"] - e["balance_after_paise"], where
        else:
            assert fmt.balance_semantics == "available_balance", where
            assert t["balance"] == e["balance_after_paise"], where

    if "date" in required:
        assert t["date"] is not None, where
    if t["date"] is not None:
        assert t["date"] == e["at"][:10], where
        assert format_date(date.fromisoformat(t["date"]), fmt.style("date")) in text, where
