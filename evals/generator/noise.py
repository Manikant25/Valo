"""Non-transaction noise for a persona inbox: OTPs, promos and scams.

Card OTPs are tied to online card purchases and arrive a minute before them,
so they carry the same amount, card and merchant as a real transaction while
being is_txn=false. Scams come from phone numbers and include a fake "credited
by mistake" message that reads like a credit alert.
"""

from __future__ import annotations

import random
from datetime import date, datetime, timedelta

from .catalogue import Catalogue
from .dates import IST
from .render import LedgerView, compatible, render_entry, render_noise
from .world import MERCHANTS

CARD_OTP_RATE = 600   # per-mille of online card purchases preceded by an OTP
LOGIN_OTP_RATE = 70   # per-mille per day
PROMO_RATE = 130      # per-mille per day
SCAMS = 4             # per persona over the window


def build_noise(ledger: dict, view: LedgerView, catalogue: Catalogue, seed: int) -> list[dict]:
    rng = random.Random(f"valo-noise:{seed}:{ledger['persona']}")
    seen_noise = catalogue.select(split="seen", noise=True)
    card_otp = [f for f in seen_noise if f.source == "txn_context" and f.category == "otp"]
    login_otp = [f for f in seen_noise if f.source == "noise" and f.category == "otp"]
    promos = [f for f in seen_noise if f.category == "promo"]
    scams = [f for f in seen_noise if f.category == "scam"]
    out: list[dict] = []

    for e in ledger["transactions"]:
        m = MERCHANTS.get(e["merchant_key"] or "")
        if not (m and m.get("online")) or e["kind"] != "PURCHASE":
            continue
        for f in card_otp:
            if compatible(f, e, view) and rng.randrange(1000) < CARD_OTP_RATE:
                t = datetime.fromisoformat(e["at"]) - timedelta(seconds=rng.randint(25, 110))
                out.append(render_entry(f, e, view, rng, at=t))

    start = date.fromisoformat(ledger["start_date"])

    def when(day: date, h0: int = 8, h1: int = 21) -> datetime:
        return datetime(day.year, day.month, day.day, rng.randint(h0, h1), rng.randint(0, 59), rng.randint(0, 59), tzinfo=IST)

    for d in range(ledger["days"]):
        day = start + timedelta(days=d)
        if login_otp and rng.randrange(1000) < LOGIN_OTP_RATE:
            out.append(render_noise(rng.choice(login_otp), view, rng, when(day)))
        if promos and rng.randrange(1000) < PROMO_RATE:
            out.append(render_noise(rng.choice(promos), view, rng, when(day, 10, 20)))

    for n, d in enumerate(sorted(rng.sample(range(ledger["days"]), SCAMS))):
        out.append(render_noise(scams[n % len(scams)], view, rng, when(start + timedelta(days=d), 9, 22)))
    return out
