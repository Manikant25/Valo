"""The four personas for generator v1: the v0 personas over a full year.

Each v1 persona is its v0 persona plus what a year adds: failed payments
spread over twelve months, card EMI conversions and annual card fees for
every card holder, mandates registered during the year (so the
registration message is in the inbox), seasonal bills, and SMS charges on
at least one account per persona. The student also gets a little cash
from an ATM so every persona has unexplained cash spends.

v0 personas are left untouched so the v0 fixtures and the S1 extraction
set stay byte-identical.
"""

from __future__ import annotations

import copy

from .personas import FAMILY, FREELANCER, SALARIED, STUDENT


def _derive(base: dict) -> dict:
    return copy.deepcopy(base)


def _instrument(p: dict, inst_id: str) -> dict:
    return next(i for i in p["instruments"] if i["id"] == inst_id)


def _spend(p: dict, party: str) -> dict:
    return next(r for r in p["spend"] if r["party"] == party)


def _salaried() -> dict:
    p = _derive(SALARIED)
    # (day index, days until the reversal); the last one is still pending on 31 Dec
    p["failed"] = [(22, 3), (86, 6), (147, 2), (205, 4), (268, 3), (331, 5), (362, 6)]
    p["card_emis"] = [
        {"day": 3, "amount_rs": 4165, "card": "sal-kst-cc", "party": "bazaarly", "first_installment": 1, "of": 6,
         "from_month": "2026-06"},
    ]
    p["card_fees"] = [
        {"card": "sal-kst-cc", "month": 4, "day": 18, "amount_paise": 70800, "merchant": "Annual Fee incl GST"},
    ]
    p["atm"] = [{"day": 14, "amount_rs": 1000, "from": "sal-zen-sav", "to": "sal-cash"}]
    p["mandates"].append({"party": "skillnest", "amount_rs": 399, "day": 12, "instrument": "sal-zen-sav", "notice": True,
                          "created_on": "2026-05-10"})
    p["fixed"] += [
        {"day": 24, "amount_rs": 5200, "from": "sal-kst-cc", "channel": "card", "party": "autocare", "months": [8]},
        {"day": 20, "amount_rs": 18450, "from": "sal-kst-cc", "channel": "card", "party": "railyatra", "months": [10]},
        {"day": 15, "amount_rs": 3600, "from": "sal-zen-sav", "channel": "netbanking", "party": "netnova", "months": [7]},
    ]
    return p


def _freelancer() -> dict:
    p = _derive(FREELANCER)
    p["failed"] = [(15, 2), (61, 4), (118, 3), (190, 2), (256, 5), (318, 3)]
    p["card_emis"] = [
        {"day": 12, "amount_rs": 3990, "card": "fre-kst-cc", "party": "bazaarly", "first_installment": 1, "of": 3,
         "from_month": "2026-08"},
    ]
    p["card_fees"] = [
        {"card": "fre-kst-cc", "month": 6, "day": 10, "amount_paise": 47200, "merchant": "Annual Fee incl GST"},
    ]
    p["atm"] = [{"day": 20, "amount_rs": 500, "from": "fre-tdw-sav", "to": "fre-cash"}]
    p["fixed"] += [
        {"day": 18, "amount_rs": 6400, "from": "fre-kst-cc", "channel": "card", "party": "railyatra", "months": [5, 11]},
    ]
    return p


def _student() -> dict:
    p = _derive(STUDENT)
    p["instruments"].append({"id": "stu-cash", "type": "CASH", "issuer": None, "label": "Cash", "opening_rs": 300})
    _instrument(p, "stu-amb-sav")["sms_charges"] = True
    _spend(p, "chai_tapri")["via"] = [("stu-lite", "upi_lite", 3), ("stu-cash", "cash", 1)]
    p["spend"].append({"party": "daily_mandi", "rate": 60, "amt": (20, 120), "step": 10, "hours": (8, 20),
                       "via": [("stu-cash", "cash", 1)]})
    p["atm"] = [{"day": 6, "amount_rs": 500, "from": "stu-amb-sav", "to": "stu-cash"}]
    _spend(p, "trendora")["rate"] = 45
    p["refund_rate"] = 400
    p["failed"] = [(33, 1), (88, 5), (140, 2), (201, 3), (275, 2), (344, 4)]
    p["mandates"].append({"party": "streamly", "amount_rs": 149, "day": 5, "instrument": "stu-amb-sav", "notice": True,
                          "created_on": "2026-07-03"})
    p["fixed"] += [
        {"day": 8, "amount_rs": 1850, "from": "stu-amb-sav", "channel": "upi", "party": "campus_books", "months": [7, 8]},
    ]
    return p


def _family() -> dict:
    p = _derive(FAMILY)
    p["failed"] = [(40, 2), (87, 5), (129, 3), (196, 2), (247, 4), (309, 3)]
    p["card_emis"].append({"day": 10, "amount_rs": 3325, "card": "fam-amb-cc", "party": "bazaarly", "first_installment": 1,
                           "of": 9, "from_month": "2026-10"})
    p["card_fees"] = [
        {"card": "fam-amb-cc", "month": 9, "day": 22, "amount_paise": 59000, "merchant": "Annual Fee incl GST"},
    ]
    p["atm"] = [{"day": 3, "amount_rs": 5000, "from": "fam-kst-sav", "to": "fam-cash"},
                {"day": 18, "amount_rs": 2500, "from": "fam-kst-sav", "to": "fam-cash"}]
    p["mandates"].append({"party": "tunebox", "amount_rs": 99, "day": 21, "instrument": "fam-tdw-sav", "notice": True,
                          "created_on": "2026-04-12"})
    for rule in p["fixed"]:
        if rule["party"] == "little_oaks":
            rule["months"] = [1, 4, 7, 10]
        elif rule["party"] == "gas_agency":
            rule["months"] = [1, 3, 5, 7, 9, 11]
    p["fixed"] += [
        {"day": 25, "amount_rs": 12600, "from": "fam-amb-cc", "channel": "card", "party": "railyatra", "months": [5, 10]},
    ]
    return p


PERSONAS_V1 = {p["key"]: p for p in (_salaried(), _freelancer(), _student(), _family())}
