"""The traveller (#202): euros and dollars on a rupee card, with the rules the app converts by.

tools-cli's TravellerTruthTest holds the app's rupee totals to these numbers; this checks the
numbers themselves: every bill is the spend times the day's rate, rounded half to even to the
paisa (as `FxRate.convert` rounds), every markup is 3.5% of the bill plus 18% GST, and every
foreign spend and markup reaches the phone as an SMS.
"""

from __future__ import annotations

from collections import Counter
from datetime import date, timedelta
from fractions import Fraction

from evals.generator.ledger import RATE_SCALE, parse_rate
from evals.generator.personas_v1 import PERSONAS_V1
from evals.generator.world import MERCHANTS

TRAVELLER = PERSONAS_V1["traveller"]


def test_rates_cover_every_day_for_each_currency(v1_ledgers):
    L = v1_ledgers["traveller"]
    days = {(date(2026, 1, 1) + timedelta(days=i)).isoformat() for i in range(L["days"])}
    assert set(L["fx_rates"]) == {"EUR", "USD"}
    for currency, by_day in L["fx_rates"].items():
        assert set(by_day) == days, currency
        assert by_day["2026-01-01"] == TRAVELLER["fx"]["rates"][currency]
        assert all(len(r.split(".")[1]) == 4 for r in by_day.values())
    assert not any("fx_rates" in v1_ledgers[p] for p in v1_ledgers if p != "traveller")


def test_each_bill_is_the_spend_at_the_days_rate_rounded_half_to_even(v1_ledgers):
    L = v1_ledgers["traveller"]
    spends = [e for e in L["transactions"] if e.get("fx")]
    assert Counter(e["fx"]["currency"] for e in spends).keys() == {"EUR", "USD"}
    for e in spends:
        fx = e["fx"]
        assert fx["rate"] == L["fx_rates"][fx["currency"]][e["at"][:10]], e["id"]
        exact = Fraction(fx["amount_minor"] * parse_rate(fx["rate"]), RATE_SCALE)
        assert e["amount_paise"] == round(exact), e["id"]  # round() on a Fraction is half to even
        assert (e["kind"], e["direction"], e["channel"], e["instrument_id"]) == ("PURCHASE", "DEBIT", "card", "tra-kst-cc")
        assert MERCHANTS[e["merchant_key"]]["currency"] == fx["currency"]
    assert len(spends) >= 100


def test_each_foreign_spend_has_one_markup_of_3_5_percent_plus_gst(v1_ledgers):
    L = v1_ledgers["traveller"]
    txns = {e["id"]: e for e in L["transactions"]}
    markups = [e for e in L["transactions"] if e.get("fx_markup_of")]
    assert sorted(m["fx_markup_of"] for m in markups) == sorted(e["id"] for e in txns.values() if e.get("fx"))
    for m in markups:
        bill = txns[m["fx_markup_of"]]["amount_paise"]
        fee = round(Fraction(bill * 35, 1000))
        assert m["amount_paise"] == fee + round(Fraction(fee * 18, 100)), m["id"]
        assert (m["kind"], m["category"], m["at"]) == ("FEE", "fees_interest", txns[m["fx_markup_of"]]["at"])


def test_no_spending_at_home_while_abroad(v1_ledgers):
    L = v1_ledgers["traveller"]
    home = {r["party"] for r in TRAVELLER["spend"]}
    for trip in TRAVELLER["trips"]:
        during = [e for e in L["transactions"] if trip["from"] <= e["at"][:10] <= trip["to"]]
        assert any(e.get("fx") for e in during)
        assert not [e["id"] for e in during if e["merchant_key"] in home and e["kind"] == "PURCHASE"]


def test_foreign_spends_and_markups_each_have_their_sms(v1_ledgers, v1_messages):
    L = v1_ledgers["traveller"]
    by_entry = {}
    for m in v1_messages["traveller"]:
        for tid in m["ledger_ids"]:
            by_entry.setdefault(tid, []).append(m)
    card = [e for e in L["transactions"] if e["instrument_id"] == "tra-kst-cc"]
    assert all(by_entry.get(e["id"]) for e in card), "the travel card has no statement: every entry needs its SMS"
    for e in card:
        formats = [m["format_id"] for m in by_entry[e["id"]]]
        if e.get("fx"):
            assert formats == ["card_spend_fx"], e["id"]
            truth = by_entry[e["id"]][0]["truth"]
            assert (truth["currency"], truth["amount"]) == (e["fx"]["currency"], e["fx"]["amount_minor"])
        elif e.get("fx_markup_of"):
            assert formats == ["card_fx_markup"], e["id"]
            assert "currency" not in by_entry[e["id"]][0]["truth"]
        else:
            assert "card_spend_fx" not in formats and "card_fx_markup" not in formats
    others = [m for p, msgs in v1_messages.items() if p != "traveller" for m in msgs]
    assert not [m for m in others if "currency" in m["truth"] or m["format_id"] in ("card_spend_fx", "card_fx_markup")]
