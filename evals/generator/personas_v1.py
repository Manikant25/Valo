"""The personas for generator v1: the four v0 personas over a full year, and the traveller.

Each v1 persona is its v0 persona plus what a year adds: failed payments
spread over twelve months, card EMI conversions and annual card fees for
every card holder, mandates registered during the year (so the
registration message is in the inbox), seasonal bills, and SMS charges on
at least one account per persona. The student also gets a little cash
from an ATM so every persona has unexplained cash spends.

v0 personas are left untouched so the v0 fixtures and the S1 extraction
set stay byte-identical.

The traveller exists in v1 only. Their home currency is the rupee, but they
spend in euros and dollars: three trips abroad (Lisbon in May, New York in
October, Vienna at Christmas) and two dollar subscriptions, all on a travel
card. A foreign card spend is billed in rupees at the day's reference rate
(`fx.rates`, a daily walk written to the ledger as `fx_rates`), and the card
adds a 3.5% cross-currency markup plus 18% GST as a separate charge with its
own SMS. The travel card's statement is never imported (`statements: False`):
it would print every foreign spend in rupees, which the app can't yet match to
the euro or dollar alert, so the alerts are the app's only source for that
card and every one of them arrives.

The investor exists in v1 only too (#294): money that leaves without being spent. Each month they
move money to their own account at a bank Valo doesn't read (Tidewell: no message from it, so no
credit leg), printed under the names banks print for them ("MR ROHAN IYER", "IYER ROHAN", "R IYER",
"ROHAN K IYER") or, on some UPI months, under their UPI ID alone, which an earlier month printed
with their name. Valo learns the name from their transfers between their two read accounts. They
also put money into two funds: a SIP by UPI AutoPay to Lumen Mutual Fund, one by net banking to
Brightoak MF, two lump sums by UPI ID, then a redemption and a small dividend. A new persona, so
the other five and every eval answer on them stay as they were.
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


TRAVELLER = {
    "key": "traveller",
    "holder": "Kavya Desai",
    "city": "HYD",
    "upi_app": "paykite",
    "description": "Consultant who travels: salary in rupees, a travel credit card used in euros and dollars on "
                   "three trips and for two dollar subscriptions, a rupee card for home, a savings account for trips.",
    "instruments": [
        {"id": "tra-zen-sav", "type": "BANK_ACCOUNT", "issuer": "zenora", "label": "Zenora Salary", "opening_rs": 148200},
        {"id": "tra-zen-dc", "type": "DEBIT_CARD", "issuer": "zenora", "label": "Zenora Debit Card", "funded_by": "tra-zen-sav"},
        {"id": "tra-tdw-sav", "type": "BANK_ACCOUNT", "issuer": "tidewell", "label": "Tidewell Savings", "opening_rs": 215000,
         "sms_charges": True},
        {"id": "tra-kst-cc", "type": "CREDIT_CARD", "issuer": "kestrel", "label": "Kestrel Voyager Credit Card",
         "limit_rs": 450000, "opening_outstanding_paise": 0, "statement_day": 12, "due_offset_days": 20,
         "statements": False,
         "pay": {"rule": "full", "from": "tra-zen-sav", "channel": "netbanking", "lead_days": 3}},
        {"id": "tra-amb-cc", "type": "CREDIT_CARD", "issuer": "amberline", "label": "Amberline Credit Card",
         "limit_rs": 150000, "opening_outstanding_paise": 1187450, "statement_day": 3, "due_offset_days": 18,
         "pay": {"rule": "partial_first", "extra_rs": 4000, "from": "tra-zen-sav", "channel": "upi", "lead_days": 1}},
        {"id": "tra-cash", "type": "CASH", "issuer": None, "label": "Cash", "opening_rs": 2500},
    ],
    "income": [
        {"type": "monthly", "day": "last", "amount_rs": 172000, "party": "polaris_tech", "to": "tra-zen-sav", "channel": "neft",
         "hour": 10},
    ],
    "transfers": [
        {"day": 3, "amount_rs": 30000, "from": "tra-zen-sav", "to": "tra-tdw-sav", "channel": "imps", "note": "travel fund"},
    ],
    "fixed": [
        {"day": 4, "amount_rs": 32000, "from": "tra-zen-sav", "channel": "upi", "party": "farhan_qureshi", "category": "rent"},
        {"day": 10, "amount_rs": (900, 2600), "paise": True, "from": "tra-zen-sav", "channel": "upi", "party": "city_power"},
        {"day": 14, "amount_rs": 1199, "from": "tra-amb-cc", "channel": "card", "party": "netnova"},
        {"every_days": 28, "first_index": 3, "amount_rs": 599, "from": "tra-amb-cc", "channel": "card", "party": "mobitel"},
        # flights booked at home, in rupees, on the travel card
        {"day": 6, "amount_rs": 61850, "from": "tra-kst-cc", "channel": "card", "party": "skyhop", "months": [3]},
        {"day": 2, "amount_rs": 84200, "from": "tra-kst-cc", "channel": "card", "party": "skyhop", "months": [8]},
        {"day": 9, "amount_rs": 57400, "from": "tra-kst-cc", "channel": "card", "party": "skyhop", "months": [11]},
    ],
    "card_emis": [
        {"day": 8, "amount_rs": 3740, "card": "tra-amb-cc", "party": "bazaarly", "first_installment": 1, "of": 6,
         "from_month": "2026-02"},
    ],
    "card_fees": [
        {"card": "tra-amb-cc", "month": 7, "day": 15, "amount_paise": 59000, "merchant": "Annual Fee incl GST"},
    ],
    "mandates": [
        {"party": "streamly", "amount_rs": 499, "day": 11, "instrument": "tra-amb-cc", "notice": True},
        {"party": "skillnest", "amount_rs": 799, "day": 16, "instrument": "tra-zen-sav", "notice": True,
         "created_on": "2026-03-02"},
    ],
    "spend": [
        {"party": "bhookh_express", "rate": 260, "amt": (220, 860), "hours": (12, 23),
         "via": [("tra-amb-cc", "card", 3), ("tra-zen-sav", "upi", 2)]},
        {"party": "quickbasket", "rate": 200, "amt": (350, 2900), "paise": True, "hours": (9, 21),
         "via": [("tra-amb-cc", "card", 2), ("tra-zen-sav", "upi", 2)]},
        {"party": "cafe_monsoon", "rate": 110, "amt": (260, 1600), "hours": (18, 23),
         "via": [("tra-amb-cc", "card", 1), ("tra-zen-sav", "upi", 1)]},
        {"party": "rideroo", "rate": 380, "amt": (110, 520), "hours": (7, 22),
         "via": [("tra-zen-sav", "upi", 3), ("tra-amb-cc", "card", 1)]},
        {"party": "bazaarly", "rate": 70, "amt": (499, 5999), "hours": (10, 23),
         "via": [("tra-amb-cc", "card", 3), ("tra-zen-sav", "upi", 1)]},
        {"party": "trendora", "rate": 45, "amt": (699, 3999), "hours": (10, 23),
         "via": [("tra-amb-cc", "card", 1), ("tra-zen-sav", "upi", 1)]},
        {"party": "reeltime", "rate": 40, "amt": (350, 1100), "hours": (17, 22), "via": [("tra-amb-cc", "card", 1)]},
        {"party": "careplus", "rate": 45, "amt": (150, 1900), "paise": True, "hours": (9, 21),
         "via": [("tra-zen-sav", "debit_card", 1), ("tra-zen-sav", "upi", 1)]},
        {"party": "daily_mandi", "rate": 160, "amt": (60, 280), "hours": (7, 20), "via": [("tra-cash", "cash", 1)]},
    ],
    "atm": [{"day": 15, "amount_rs": 2000, "from": "tra-zen-sav", "to": "tra-cash"}],
    "failed": [(27, 3), (95, 4), (160, 2), (230, 5), (300, 3), (361, 6)],
    "refund_rate": 350,
    "goals": [
        {"id": "japan_trip", "name": "Japan trip", "target_rs": 250000, "target_date": "2027-03-31",
         "tracking": "SAVINGS_ACCOUNT"},
    ],
    # Foreign currencies: reference rates (rupees per unit, four decimals) on the first day, moving
    # by up to `step` ten-thousandths of a rupee a day; the markup every foreign spend on a card
    # in `markup.cards` carries.
    "fx": {
        "rates": {"EUR": "90.4200", "USD": "84.1500"},
        "step": 1200,
        "markup": {"cards": ["tra-kst-cc"], "permille": 35, "gst_pct": 18, "merchant": "Cross Currency Markup incl GST"},
    },
    # Days abroad: spends in the trip's currency on `card` (amounts in minor units: cents), and
    # no spending at home meanwhile.
    "trips": [
        {"from": "2026-05-08", "to": "2026-05-19", "card": "tra-kst-cc",
         "spend": [
             {"party": "cafe_azulejo", "rate": 1600, "amt": (480, 3650), "hours": (8, 23)},
             {"party": "mercado_fresco", "rate": 450, "amt": (690, 4280), "hours": (9, 20)},
             {"party": "tram_vinte", "rate": 900, "amt": (300, 1650), "hours": (8, 22)},
             {"party": "museu_lumen", "rate": 300, "amt": (1200, 2800), "hours": (10, 18)},
             {"party": "loja_atlantica", "rate": 200, "amt": (1990, 12900), "hours": (10, 20)},
         ],
         "fixed": [{"on": "2026-05-19", "party": "hotel_miradouro", "amount_minor": 148560, "hour": 11}]},
        {"from": "2026-10-03", "to": "2026-10-14", "card": "tra-kst-cc",
         "spend": [
             {"party": "liberty_bagels", "rate": 1500, "amt": (650, 3400), "hours": (7, 23)},
             {"party": "corner_fresh", "rate": 400, "amt": (899, 5260), "hours": (9, 21)},
             {"party": "metrocab", "rate": 1100, "amt": (1150, 4890), "hours": (7, 23)},
             {"party": "skyline_deck", "rate": 250, "amt": (3400, 4400), "hours": (10, 21)},
         ],
         "fixed": [{"on": "2026-10-14", "party": "harbor_lights", "amount_minor": 211740, "hour": 10}]},
        {"from": "2026-12-19", "to": "2026-12-27", "card": "tra-kst-cc",
         "spend": [
             {"party": "gasthof_linde", "rate": 1700, "amt": (850, 5400), "hours": (11, 23)},
         ],
         "fixed": [{"on": "2026-12-27", "party": "pension_adler", "amount_minor": 96400, "hour": 10}]},
    ],
    # Dollar subscriptions billed to a card every month.
    "fx_subscriptions": [
        {"party": "pixelforge", "day": 7, "amount_minor": 1499, "card": "tra-kst-cc"},
        {"party": "cloudvault", "day": 21, "amount_minor": 299, "card": "tra-kst-cc"},
    ],
}


INVESTOR = {
    "key": "investor",
    "holder": "Rohan Iyer",
    "city": "PUN",
    "upi_app": "tapsy",
    "description": "Engineer who saves: salary into one account, a monthly move to a second read account, "
                   "a monthly move to their own account at a bank Valo doesn't read, and SIPs into two funds.",
    "instruments": [
        {"id": "inv-kst-sav", "type": "BANK_ACCOUNT", "issuer": "kestrel", "label": "Kestrel Salary", "opening_rs": 140000},
        {"id": "inv-kst-dc", "type": "DEBIT_CARD", "issuer": "kestrel", "label": "Kestrel Debit Card",
         "funded_by": "inv-kst-sav"},
        {"id": "inv-amb-sav", "type": "BANK_ACCOUNT", "issuer": "amberline", "label": "Amberline Savings",
         "opening_rs": 60000, "sms_charges": True},
        {"id": "inv-zen-cc", "type": "CREDIT_CARD", "issuer": "zenora", "label": "Zenora Credit Card",
         "limit_rs": 200000, "opening_outstanding_paise": 0, "statement_day": 15, "due_offset_days": 20,
         "pay": {"rule": "full", "from": "inv-kst-sav", "channel": "netbanking", "lead_days": 2}},
        {"id": "inv-cash", "type": "CASH", "issuer": None, "label": "Cash", "opening_rs": 1500},
    ],
    "income": [
        {"type": "monthly", "day": "last", "amount_rs": 110000, "party": "orchid_labs", "to": "inv-kst-sav",
         "channel": "neft", "hour": 10},
    ],
    # Between two read accounts: both legs arrive, and the pair teaches Valo the holder's name.
    "transfers": [
        {"day": 2, "amount_rs": 15000, "from": "inv-kst-sav", "to": "inv-amb-sav", "channel": "imps", "note": "savings"},
    ],
    # To the holder's own account at Tidewell, which sends Valo nothing. `print`: imps (the name as
    # given), upi (the UPI ID; the app's notification prints the name), upi_id (the UPI ID only).
    "own_elsewhere": {
        "bank": "tidewell", "from": "inv-kst-sav", "vpa": "rohan.iyer@tidewell", "last4": "6604",
        "transfers": [
            {"month": 1, "day": 7, "amount_rs": 20000, "print": "imps", "name": "MR ROHAN IYER"},
            {"month": 2, "day": 7, "amount_rs": 15000, "print": "upi", "name": "Rohan Iyer"},
            {"month": 3, "day": 7, "amount_rs": 12000, "print": "imps", "name": "IYER ROHAN"},
            {"month": 4, "day": 7, "amount_rs": 15000, "print": "upi_id"},
            {"month": 5, "day": 7, "amount_rs": 18000, "print": "imps", "name": "R IYER"},
            {"month": 6, "day": 7, "amount_rs": 15000, "print": "upi", "name": "Rohan K Iyer"},
            {"month": 7, "day": 7, "amount_rs": 20000, "print": "upi_id"},
            {"month": 8, "day": 7, "amount_rs": 16000, "print": "imps", "name": "ROHAN K IYER"},
            {"month": 9, "day": 7, "amount_rs": 15000, "print": "upi_id"},
            {"month": 10, "day": 7, "amount_rs": 25000, "print": "imps", "name": "MR IYER ROHAN"},
            {"month": 11, "day": 7, "amount_rs": 22000, "print": "upi_id"},
            {"month": 12, "day": 7, "amount_rs": 40000, "print": "imps", "name": "R IYER"},
        ],
    },
    "fixed": [
        {"day": 3, "amount_rs": 18000, "from": "inv-kst-sav", "channel": "upi", "party": "ravi_kumar", "category": "rent"},
        # their mother: shares their surname, and is spending
        {"day": 6, "amount_rs": 6000, "from": "inv-kst-sav", "channel": "upi", "party": "lakshmi_iyer",
         "category": "family_p2p"},
        {"day": 11, "amount_rs": (800, 2400), "paise": True, "from": "inv-kst-sav", "channel": "upi", "party": "city_power"},
        {"day": 13, "amount_rs": 899, "from": "inv-zen-cc", "channel": "card", "party": "netnova"},
        {"every_days": 28, "first_index": 5, "amount_rs": 399, "from": "inv-zen-cc", "channel": "card", "party": "mobitel"},
        {"day": 12, "amount_rs": 3000, "from": "inv-amb-sav", "channel": "netbanking", "party": "brightoak_mf",
         "kind": "INVESTMENT"},
    ],
    "mandates": [
        {"party": "lumen_mf", "amount_rs": 5000, "day": 5, "instrument": "inv-kst-sav", "notice": True, "kind": "INVESTMENT"},
        {"party": "tunebox", "amount_rs": 119, "day": 9, "instrument": "inv-zen-cc", "notice": True,
         "created_on": "2026-02-14"},
    ],
    # One-off: two lump sums into Lumen by its UPI ID, a redemption from Brightoak, a dividend from Lumen.
    "events": [
        {"on": "2026-03-20", "hour": 11, "party": "lumen_mf", "instrument": "inv-kst-sav", "kind": "INVESTMENT",
         "direction": "DEBIT", "channel": "upi", "amount_rs": 25000},
        {"on": "2026-06-22", "hour": 12, "party": "lumen_mf_dividend", "instrument": "inv-kst-sav", "kind": "INCOME",
         "direction": "CREDIT", "channel": "neft", "amount_rs": 1240, "paise": 50},
        {"on": "2026-09-14", "hour": 14, "party": "brightoak_mf", "instrument": "inv-amb-sav", "kind": "INVESTMENT",
         "direction": "CREDIT", "channel": "neft", "amount_rs": 30000},
        {"on": "2026-12-09", "hour": 20, "party": "lumen_mf", "instrument": "inv-kst-sav", "kind": "INVESTMENT",
         "direction": "DEBIT", "channel": "upi", "amount_rs": 50000},
    ],
    "card_emis": [
        {"day": 9, "amount_rs": 2990, "card": "inv-zen-cc", "party": "bazaarly", "first_installment": 1, "of": 6,
         "from_month": "2026-04"},
    ],
    "card_fees": [
        {"card": "inv-zen-cc", "month": 8, "day": 20, "amount_paise": 47200, "merchant": "Annual Fee incl GST"},
    ],
    "spend": [
        {"party": "bhookh_express", "rate": 220, "amt": (180, 760), "hours": (12, 23),
         "via": [("inv-zen-cc", "card", 2), ("inv-kst-sav", "upi", 3)]},
        {"party": "quickbasket", "rate": 220, "amt": (300, 2600), "paise": True, "hours": (9, 21),
         "via": [("inv-zen-cc", "card", 2), ("inv-kst-sav", "upi", 2)]},
        {"party": "udupi_tiffin", "rate": 120, "amt": (120, 520), "hours": (7, 22), "via": [("inv-kst-sav", "upi", 1)]},
        {"party": "rideroo", "rate": 300, "amt": (90, 480), "hours": (7, 22),
         "via": [("inv-kst-sav", "upi", 3), ("inv-zen-cc", "card", 1)]},
        {"party": "bazaarly", "rate": 60, "amt": (499, 4999), "hours": (10, 23),
         "via": [("inv-zen-cc", "card", 3), ("inv-kst-sav", "upi", 1)]},
        {"party": "trendora", "rate": 35, "amt": (699, 3499), "hours": (10, 23),
         "via": [("inv-zen-cc", "card", 1), ("inv-kst-sav", "upi", 1)]},
        {"party": "highway_fuels", "rate": 70, "amt": (500, 2500), "hours": (8, 21),
         "via": [("inv-kst-sav", "debit_card", 1), ("inv-zen-cc", "card", 1)]},
        {"party": "careplus", "rate": 40, "amt": (150, 1600), "paise": True, "hours": (9, 21),
         "via": [("inv-kst-sav", "debit_card", 1), ("inv-kst-sav", "upi", 1)]},
        {"party": "daily_mandi", "rate": 140, "amt": (50, 260), "hours": (7, 20), "via": [("inv-cash", "cash", 1)]},
    ],
    "atm": [{"day": 16, "amount_rs": 2000, "from": "inv-kst-sav", "to": "inv-cash"}],
    "failed": [(19, 3), (84, 4), (151, 2), (219, 5), (287, 3), (356, 6)],
    "refund_rate": 350,
}


PERSONAS_V1 = {p["key"]: p for p in (_salaried(), _freelancer(), _student(), _family(), TRAVELLER, INVESTOR)}
