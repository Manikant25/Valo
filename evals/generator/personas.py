"""The four synthetic personas (PROJECT.md §10).

Amounts are whole rupees here for readability (`*_rs`); the simulator converts
them to integer paise. Rates are expected events per day in per-mille
(250 = one every four days on average). `via` lists (instrument id, ledger
channel, weight) choices for how a spend is paid.

Day indices in `failed` are 0-based offsets from the start date; a reversal
whose delay runs past the window stays pending at the end (on purpose).
"""

from __future__ import annotations

SALARIED = {
    "key": "salaried",
    "holder": "Arjun Mehta",
    "city": "BLR",
    "upi_app": "paykite",
    "description": "Salaried, two bank accounts, two credit cards (one RuPay on UPI), UPI Lite for small spends, owns a car.",
    "instruments": [
        {"id": "sal-zen-sav", "type": "BANK_ACCOUNT", "issuer": "zenora", "label": "Zenora Salary", "opening_rs": 96500},
        {"id": "sal-zen-dc", "type": "DEBIT_CARD", "issuer": "zenora", "label": "Zenora Debit Card", "funded_by": "sal-zen-sav"},
        {"id": "sal-kst-sav", "type": "BANK_ACCOUNT", "issuer": "kestrel", "label": "Kestrel Savings", "opening_rs": 132400,
         "sms_charges": True},
        {"id": "sal-kst-cc", "type": "CREDIT_CARD", "issuer": "kestrel", "label": "Kestrel Credit Card",
         "limit_rs": 250000, "opening_outstanding_paise": 1864035, "statement_day": 18, "due_offset_days": 20,
         "pay": {"rule": "full", "from": "sal-zen-sav", "channel": "netbanking", "lead_days": 2}},
        {"id": "sal-amb-cc", "type": "CREDIT_CARD", "issuer": "amberline", "label": "Amberline RuPay Credit Card",
         "rupay": True, "limit_rs": 100000, "opening_outstanding_paise": 621000, "statement_day": 5, "due_offset_days": 18,
         "pay": {"rule": "full", "from": "sal-zen-sav", "channel": "upi", "lead_days": 1}},
        {"id": "sal-lite", "type": "UPI_LITE", "issuer": "paykite", "label": "UPI Lite", "funded_by": "sal-zen-sav",
         "opening_paise": 64000, "topup_rs": 1000},
        {"id": "sal-cash", "type": "CASH", "issuer": None, "label": "Cash", "opening_rs": 1200},
    ],
    "income": [
        {"type": "monthly", "day": "last", "amount_rs": 118500, "party": "acme", "to": "sal-zen-sav", "channel": "neft", "hour": 11},
    ],
    "transfers": [
        {"day": 2, "amount_rs": 35000, "from": "sal-zen-sav", "to": "sal-kst-sav", "channel": "imps", "note": "monthly saving for goals"},
    ],
    "fixed": [
        {"day": 5, "amount_rs": 24000, "from": "sal-zen-sav", "channel": "upi", "party": "ravi_kumar", "category": "rent"},
        {"day": 9, "amount_rs": (1100, 2400), "paise": True, "from": "sal-zen-sav", "channel": "upi", "party": "city_power"},
        {"every_days": 28, "first_index": 6, "amount_rs": 719, "from": "sal-kst-cc", "channel": "card", "party": "mobitel"},
        {"day": 24, "amount_rs": 4800, "from": "sal-kst-cc", "channel": "card", "party": "autocare", "months": [2]},
    ],
    "mandates": [
        {"party": "streamly", "amount_rs": 649, "day": 12, "instrument": "sal-kst-cc", "notice": True},
        {"party": "tunebox", "amount_rs": 119, "day": 20, "instrument": "sal-zen-sav", "notice": True},
    ],
    "spend": [
        {"party": "bhookh_express", "rate": 300, "amt": (180, 750), "hours": (12, 23),
         "via": [("sal-kst-cc", "card", 4), ("sal-zen-sav", "upi", 3), ("sal-amb-cc", "upi", 2)]},
        {"party": "tiffin_trail", "rate": 90, "amt": (140, 320), "hours": (12, 15),
         "via": [("sal-zen-sav", "upi", 1), ("sal-amb-cc", "upi", 1)]},
        {"party": "quickbasket", "rate": 180, "amt": (300, 2600), "paise": True, "hours": (9, 21),
         "via": [("sal-kst-cc", "card", 3), ("sal-zen-sav", "upi", 2)]},
        {"party": "cafe_monsoon", "rate": 90, "amt": (220, 1400), "hours": (18, 23),
         "via": [("sal-kst-cc", "card", 2), ("sal-amb-cc", "upi", 2)]},
        {"party": "udupi_tiffin", "rate": 380, "amt": (40, 260), "hours": (8, 11),
         "via": [("sal-lite", "upi_lite", 5), ("sal-zen-sav", "upi", 1)]},
        {"party": "rideroo", "rate": 330, "amt": (90, 460), "hours": (8, 22),
         "via": [("sal-amb-cc", "upi", 3), ("sal-lite", "upi_lite", 2), ("sal-zen-sav", "upi", 1)]},
        {"party": "bazaarly", "rate": 80, "amt": (499, 6999), "hours": (10, 23),
         "via": [("sal-kst-cc", "card", 4), ("sal-zen-sav", "upi", 1)]},
        {"party": "reeltime", "rate": 45, "amt": (300, 900), "hours": (17, 22),
         "via": [("sal-kst-cc", "card", 1), ("sal-amb-cc", "upi", 1)]},
        {"party": "careplus", "rate": 40, "amt": (120, 1800), "paise": True, "hours": (9, 21),
         "via": [("sal-zen-sav", "debit_card", 1), ("sal-zen-sav", "upi", 1)]},
        {"party": "highway_fuels", "rate": 140, "amt": (1500, 3000), "paise": True, "hours": (7, 21),
         "via": [("sal-zen-sav", "debit_card", 2), ("sal-kst-cc", "card", 1)]},
        {"party": "tollway_fastag", "rate": 60, "amt": (500, 1000), "step": 500, "hours": (7, 22),
         "via": [("sal-zen-sav", "upi", 1)]},
        {"party": "daily_mandi", "rate": 150, "amt": (60, 300), "hours": (7, 20), "via": [("sal-cash", "cash", 1)]},
    ],
    "atm": [{"day": 14, "amount_rs": 3000, "from": "sal-zen-sav", "to": "sal-cash"}],
    "failed": [(22, 3), (86, 6)],
    "refund_rate": 300,
    "goals": [
        {"id": "goa_trip", "name": "Goa trip", "target_rs": 60000, "target_date": "2026-06-30", "tracking": "VIRTUAL_ENVELOPE"},
        {"id": "emergency_fund", "name": "Emergency fund", "target_rs": 300000, "target_date": "2026-12-31", "tracking": "SAVINGS_ACCOUNT"},
    ],
}

FREELANCER = {
    "key": "freelancer",
    "holder": "Priya Nair",
    "city": "PUN",
    "upi_app": "tapsy",
    "description": "Freelance designer with irregular client payments (after 10% TDS), a tax-pot savings account and one credit card.",
    "instruments": [
        {"id": "fre-tdw-sav", "type": "BANK_ACCOUNT", "issuer": "tidewell", "label": "Tidewell Savings", "opening_rs": 86300},
        {"id": "fre-tdw-dc", "type": "DEBIT_CARD", "issuer": "tidewell", "label": "Tidewell Debit Card", "funded_by": "fre-tdw-sav"},
        {"id": "fre-zen-sav", "type": "BANK_ACCOUNT", "issuer": "zenora", "label": "Zenora Tax Pot", "opening_rs": 210000,
         "sms_charges": True},
        {"id": "fre-kst-cc", "type": "CREDIT_CARD", "issuer": "kestrel", "label": "Kestrel Credit Card",
         "limit_rs": 150000, "opening_outstanding_paise": 987040, "statement_day": 10, "due_offset_days": 20,
         "pay": {"rule": "full", "from": "fre-tdw-sav", "channel": "upi", "lead_days": 4}},
        {"id": "fre-cash", "type": "CASH", "issuer": None, "label": "Cash", "opening_rs": 800},
    ],
    "income": [
        {"type": "irregular", "to": "fre-tdw-sav", "per_month": (1, 3), "gross_rs": (18000, 95000), "tds_pct": 10,
         "clients": [("bluepeak", "neft"), ("orchid_labs", "imps"), ("northwind", "upi")],
         "sweep": {"to": "fre-zen-sav", "pct": 20, "min_rs": 40000, "channel": "upi"}},
    ],
    "transfers": [],
    "fixed": [
        {"day": 3, "amount_rs": 16500, "from": "fre-tdw-sav", "channel": "imps", "party": "kiran_rao", "category": "rent"},
        {"day": 11, "amount_rs": (700, 1500), "paise": True, "from": "fre-tdw-sav", "channel": "upi", "party": "city_power"},
        {"every_days": 28, "first_index": 12, "amount_rs": 349, "from": "fre-tdw-sav", "channel": "upi", "party": "mobitel"},
    ],
    "mandates": [
        {"party": "netnova", "amount_rs": 1178, "day": 7, "instrument": "fre-tdw-sav", "notice": True},
        {"party": "clouddesk", "amount_rs": 1650, "day": 15, "instrument": "fre-kst-cc", "notice": True,
         "price_changes": [{"from": "2026-03-01", "amount_rs": 1850}]},
        {"party": "skillnest", "amount_rs": 399, "day": 10, "instrument": "fre-tdw-sav", "notice": True,
         "created_on": "2026-02-08"},
    ],
    "spend": [
        {"party": "cafe_monsoon", "rate": 350, "amt": (120, 650), "hours": (9, 19),
         "via": [("fre-tdw-sav", "upi", 3), ("fre-kst-cc", "card", 1)]},
        {"party": "bhookh_express", "rate": 250, "amt": (160, 620), "hours": (12, 23),
         "via": [("fre-kst-cc", "card", 2), ("fre-tdw-sav", "upi", 2)]},
        {"party": "quickbasket", "rate": 150, "amt": (250, 2200), "paise": True, "hours": (9, 21),
         "via": [("fre-kst-cc", "card", 2), ("fre-tdw-sav", "upi", 1)]},
        {"party": "annapurna_kirana", "rate": 120, "amt": (60, 700), "hours": (8, 21), "via": [("fre-tdw-sav", "upi", 1)]},
        {"party": "rideroo", "rate": 200, "amt": (110, 520), "hours": (8, 23), "via": [("fre-tdw-sav", "upi", 1)]},
        {"party": "trendora", "rate": 60, "amt": (699, 4999), "hours": (10, 23),
         "via": [("fre-kst-cc", "card", 3), ("fre-tdw-sav", "upi", 1)]},
        {"party": "careplus", "rate": 40, "amt": (150, 1500), "paise": True, "hours": (9, 21),
         "via": [("fre-tdw-sav", "debit_card", 1), ("fre-tdw-sav", "upi", 1)]},
        {"party": "neha_verma", "rate": 50, "amt": (200, 1500), "step": 50, "hours": (12, 23),
         "via": [("fre-tdw-sav", "upi", 1)], "category": "family_p2p"},
        {"party": "daily_mandi", "rate": 90, "amt": (40, 250), "hours": (7, 20), "via": [("fre-cash", "cash", 1)]},
    ],
    "atm": [{"day": 20, "amount_rs": 2000, "from": "fre-tdw-sav", "to": "fre-cash"}],
    "failed": [(15, 2), (61, 4)],
    "refund_rate": 250,
    "goals": [
        {"id": "laptop", "name": "New laptop", "target_rs": 140000, "target_date": "2026-09-30", "tracking": "VIRTUAL_ENVELOPE"},
    ],
}

STUDENT = {
    "key": "student",
    "holder": "Rohan Sharma",
    "city": "DEL",
    "upi_app": "paykite",
    "description": "College student: pocket money and tutoring income, UPI Lite for many small spends, a metro wallet, no credit card.",
    "instruments": [
        {"id": "stu-amb-sav", "type": "BANK_ACCOUNT", "issuer": "amberline", "label": "Amberline Savings", "opening_rs": 7850},
        {"id": "stu-amb-dc", "type": "DEBIT_CARD", "issuer": "amberline", "label": "Amberline Debit Card", "funded_by": "stu-amb-sav"},
        {"id": "stu-lite", "type": "UPI_LITE", "issuer": "paykite", "label": "UPI Lite", "funded_by": "stu-amb-sav",
         "opening_paise": 18000, "topup_rs": 500},
        {"id": "stu-wlt", "type": "WALLET", "issuer": "pocketly", "label": "Pocketly Wallet", "funded_by": "stu-amb-sav",
         "opening_paise": 22000, "topup_rs": 300},
    ],
    "income": [
        {"type": "monthly", "day": 1, "amount_rs": 9000, "party": "sunita_sharma", "to": "stu-amb-sav", "channel": "upi", "hour": 9},
        {"type": "monthly", "day": 15, "amount_rs": 3000, "party": "meera_kapoor", "to": "stu-amb-sav", "channel": "upi", "hour": 18},
        {"type": "random", "rate": 30, "amount_rs": (300, 2000), "step": 100, "parties": ["anil_sharma"], "to": "stu-amb-sav", "channel": "upi"},
    ],
    "transfers": [],
    "fixed": [
        {"day": 4, "amount_rs": 3200, "from": "stu-amb-sav", "channel": "upi", "party": "hostel_mess"},
        {"every_days": 28, "first_index": 9, "amount_rs": 299, "from": "stu-amb-sav", "channel": "upi", "party": "mobitel"},
    ],
    "mandates": [
        {"party": "tunebox", "amount_rs": 59, "day": 25, "instrument": "stu-amb-sav", "notice": True},
    ],
    "spend": [
        {"party": "campus_canteen", "rate": 1100, "amt": (20, 140), "hours": (9, 17),
         "via": [("stu-lite", "upi_lite", 6), ("stu-amb-sav", "upi", 1)]},
        {"party": "chai_tapri", "rate": 700, "amt": (15, 45), "step": 5, "hours": (8, 21), "via": [("stu-lite", "upi_lite", 1)]},
        {"party": "city_metro", "rate": 600, "amt": (20, 60), "step": 10, "hours": (8, 21), "via": [("stu-wlt", "wallet", 1)]},
        {"party": "rideroo", "rate": 80, "amt": (70, 260), "hours": (8, 23),
         "via": [("stu-amb-sav", "upi", 1), ("stu-lite", "upi_lite", 1)]},
        {"party": "bhookh_express", "rate": 140, "amt": (120, 360), "hours": (19, 23), "via": [("stu-amb-sav", "upi", 1)]},
        {"party": "trendora", "rate": 25, "amt": (399, 1999), "hours": (10, 23), "via": [("stu-amb-sav", "upi", 1)]},
        {"party": "campus_books", "rate": 40, "amt": (90, 650), "hours": (10, 17),
         "via": [("stu-amb-sav", "upi", 1), ("stu-amb-sav", "debit_card", 1)]},
        {"party": "reeltime", "rate": 35, "amt": (180, 450), "hours": (15, 22), "via": [("stu-amb-sav", "upi", 1)]},
        {"party": "neha_verma", "rate": 60, "amt": (100, 600), "step": 10, "hours": (12, 23),
         "via": [("stu-amb-sav", "upi", 1)], "category": "family_p2p"},
        {"party": "aditya_singh", "rate": 50, "amt": (80, 400), "step": 10, "hours": (12, 23),
         "via": [("stu-amb-sav", "upi", 1)], "category": "family_p2p"},
    ],
    "atm": [],
    "failed": [(33, 1), (88, 5)],
    "refund_rate": 300,
    "goals": [
        {"id": "phone", "name": "New phone", "target_rs": 18000, "target_date": "2026-08-31", "tracking": "VIRTUAL_ENVELOPE"},
    ],
}

FAMILY = {
    "key": "family",
    "holder": "Deepak Joshi",
    "city": "JPR",
    "upi_app": "tapsy",
    "description": "Family of four: salary account, household account, home loan EMI over NACH, card EMI, BNPL for groceries, cash for daily needs, AutoPay bills.",
    "instruments": [
        {"id": "fam-kst-sav", "type": "BANK_ACCOUNT", "issuer": "kestrel", "label": "Kestrel Salary", "opening_rs": 64300},
        {"id": "fam-kst-dc", "type": "DEBIT_CARD", "issuer": "kestrel", "label": "Kestrel Debit Card", "funded_by": "fam-kst-sav"},
        {"id": "fam-tdw-sav", "type": "BANK_ACCOUNT", "issuer": "tidewell", "label": "Tidewell Household", "opening_rs": 38900,
         "sms_charges": True},
        {"id": "fam-amb-cc", "type": "CREDIT_CARD", "issuer": "amberline", "label": "Amberline Credit Card",
         "limit_rs": 120000, "opening_outstanding_paise": 3148060, "statement_day": 22, "due_offset_days": 18,
         "pay": {"rule": "partial_first", "extra_rs": 5000, "from": "fam-kst-sav", "channel": "netbanking", "lead_days": 1}},
        {"id": "fam-ll", "type": "BNPL", "issuer": "laterlane", "label": "LaterLane Pay Later",
         "limit_rs": 10000, "opening_outstanding_paise": 124000, "bill_days": [1, 16], "due_offset_days": 5,
         "pay": {"rule": "full", "from": "fam-kst-sav", "channel": "upi", "lead_days": 0}},
        {"id": "fam-cash", "type": "CASH", "issuer": None, "label": "Cash", "opening_rs": 6500},
    ],
    "income": [
        {"type": "monthly", "day": 1, "amount_rs": 92000, "party": "sahyog", "to": "fam-kst-sav", "channel": "neft", "hour": 10},
    ],
    "transfers": [
        {"day": 2, "amount_rs": 25000, "from": "fam-kst-sav", "to": "fam-tdw-sav", "channel": "neft", "note": "household budget"},
    ],
    "fixed": [
        {"day": 1, "amount_rs": 2100, "from": "fam-tdw-sav", "channel": "upi", "party": "imran_shaikh", "category": "groceries"},
        {"day": 1, "amount_rs": 4000, "from": "fam-cash", "channel": "cash", "party": "lakshmi_iyer", "category": "family_p2p"},
        {"day": 12, "amount_rs": (1400, 3200), "paise": True, "from": "fam-tdw-sav", "channel": "upi", "party": "city_power"},
        {"day": 10, "amount_rs": 18000, "from": "fam-tdw-sav", "channel": "netbanking", "party": "little_oaks", "months": [1]},
        {"day": 17, "amount_rs": 1105, "from": "fam-tdw-sav", "channel": "upi", "party": "gas_agency", "months": [1, 3]},
        {"day": 8, "amount_rs": 4860, "from": "fam-amb-cc", "channel": "card", "party": "railyatra", "months": [2]},
    ],
    "card_emis": [
        {"day": 10, "amount_rs": 2450, "card": "fam-amb-cc", "party": "trendora", "first_installment": 4, "of": 12},
    ],
    "mandates": [
        {"party": "greenleaf_loan", "amount_rs": 21350, "day": 5, "instrument": "fam-kst-sav", "kind": "EMI", "channel": "nach",
         "notice": False},
        {"party": "netnova", "amount_rs": 999, "day": 7, "instrument": "fam-tdw-sav", "notice": True},
        {"party": "streamly", "amount_rs": 199, "day": 14, "instrument": "fam-amb-cc", "notice": True},
    ],
    "spend": [
        {"party": "quickbasket", "rate": 250, "amt": (400, 2800), "paise": True, "hours": (9, 21),
         "via": [("fam-ll", "bnpl", 3), ("fam-amb-cc", "card", 2), ("fam-tdw-sav", "upi", 2)]},
        {"party": "annapurna_kirana", "rate": 300, "amt": (80, 900), "hours": (8, 21),
         "via": [("fam-tdw-sav", "upi", 3), ("fam-ll", "bnpl", 1)]},
        {"party": "daily_mandi", "rate": 500, "amt": (60, 320), "hours": (7, 20),
         "via": [("fam-cash", "cash", 3), ("fam-tdw-sav", "upi", 1)]},
        {"party": "sunrise_petro", "rate": 120, "amt": (800, 2500), "paise": True, "hours": (7, 21),
         "via": [("fam-kst-sav", "debit_card", 2), ("fam-amb-cc", "card", 1)]},
        {"party": "careplus", "rate": 80, "amt": (90, 2200), "paise": True, "hours": (9, 21),
         "via": [("fam-tdw-sav", "upi", 1), ("fam-cash", "cash", 1)]},
        {"party": "udupi_tiffin", "rate": 60, "amt": (300, 1200), "hours": (12, 22),
         "via": [("fam-amb-cc", "card", 1), ("fam-tdw-sav", "upi", 1)]},
        {"party": "bazaarly", "rate": 70, "amt": (299, 5999), "hours": (10, 23),
         "via": [("fam-amb-cc", "card", 2), ("fam-ll", "bnpl", 1)]},
        {"party": "bhookh_express", "rate": 90, "amt": (250, 900), "hours": (19, 23),
         "via": [("fam-tdw-sav", "upi", 1), ("fam-amb-cc", "card", 1)]},
        {"party": "reeltime", "rate": 25, "amt": (600, 1600), "hours": (15, 22), "via": [("fam-amb-cc", "card", 1)]},
    ],
    "atm": [
        {"day": 3, "amount_rs": 5000, "from": "fam-kst-sav", "to": "fam-cash"},
        {"day": 18, "amount_rs": 5000, "from": "fam-kst-sav", "to": "fam-cash"},
    ],
    "failed": [(40, 2), (87, 5)],
    "refund_rate": 300,
    "goals": [
        {"id": "home_repairs", "name": "Home repairs", "target_rs": 80000, "target_date": "2026-10-31", "tracking": "SAVINGS_ACCOUNT"},
    ],
}

PERSONAS = {p["key"]: p for p in (SALARIED, FREELANCER, STUDENT, FAMILY)}
