"""Spent by merchant as of a day (views.spent_by_merchant): the truth a by-merchant tool result is
checked against. Refunds net under the refunded purchase's merchant, and only what the app could
know that day counts (#139)."""

from __future__ import annotations

import calendar
import json
from datetime import date

import pytest

from evals.generator.io import read_jsonl
from evals.generator.views import captured_by, spent_by_merchant
from evals.tests.helpers import FIXTURES_V1, V1_PERSONAS

AFTER_ALL = date(2027, 1, 31)  # every message received, every statement out


def _load(persona: str) -> tuple[dict, list[dict], list[dict]]:
    d = FIXTURES_V1 / persona
    ledger = json.loads((d / "ledger.json").read_text())
    statements = json.loads((d / "statements.json").read_text())["statements"]
    return ledger, read_jsonl(d / "messages.jsonl"), statements


def test_quickbasket_nets_its_refunds():
    """The #139 window: the debits alone come to 7,925.82; two refunds bring it to 4,955.66."""
    ledger, messages, statements = _load("salaried")
    start, end = date(2026, 6, 10), date(2026, 7, 9)
    by_merchant = spent_by_merchant(ledger, messages, statements, start, end, today=end)
    debits = sum(
        e["amount_paise"] for e in ledger["transactions"]
        if e["merchant"] == "QuickBasket" and e["direction"] == "DEBIT"
        and start <= date.fromisoformat(e["at"][:10]) <= end
    )
    assert debits == 792582
    assert by_merchant["QuickBasket"] == 495566


def test_a_statement_closing_today_is_not_out_yet():
    """Family's December LaterLane statement alone reports a QuickBasket purchase (2,245.00) and
    a refund (2,626.69): not known on 31 Dec, known once the statement is out."""
    ledger, messages, statements = _load("family")
    start, end = date(2026, 12, 1), date(2026, 12, 31)
    on_31_dec = spent_by_merchant(ledger, messages, statements, start, end, today=end)
    later = spent_by_merchant(ledger, messages, statements, start, end, today=AFTER_ALL)
    assert on_31_dec["QuickBasket"] == 813382
    assert later["QuickBasket"] == 775213
    assert {"fam-t0780", "fam-t0783"} <= captured_by(messages, statements, AFTER_ALL)
    assert not {"fam-t0780", "fam-t0783"} & captured_by(messages, statements, end)


@pytest.mark.parametrize("persona", V1_PERSONAS)
def test_merchants_add_up_to_the_months_spent(persona):
    """Once everything is out, each month's merchants add up to totals.json's Spent."""
    ledger, messages, statements = _load(persona)
    totals = json.loads((FIXTURES_V1 / persona / "totals.json").read_text())
    for month in totals["months"]:
        first = date.fromisoformat(month["month"] + "-01")
        last = first.replace(day=calendar.monthrange(first.year, first.month)[1])
        by_merchant = spent_by_merchant(ledger, messages, statements, first, last, AFTER_ALL)
        assert sum(by_merchant.values()) == month["spent"]["total_paise"], month["month"]
