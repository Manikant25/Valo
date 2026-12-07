"""Turn a persona ledger into the inbox it would produce (generator v0).

Only `seen` formats are used here, so held-out formats stay unseen by anything
built from the fixtures (few-shot examples, templates, fine-tuning data).

Coverage is deliberately incomplete, as on a real phone: cash, wallet spends,
UPI Lite top-up credits and card interest have no message; some UPI Lite
spends and BNPL purchases have no notification.
"""

from __future__ import annotations

import random
from datetime import date, timedelta

from .catalogue import Catalogue
from .dates import parse_iso
from .noise import build_noise
from .render import LedgerView, compatible, render_cycle, render_entry, render_mandate

# per-mille chance that an app notification is posted for a payment
NOTIFY_WITH_SMS = 400      # the payment also has a bank/card SMS (duplicate across sources)
NOTIFY_WITHOUT_SMS = 850   # the notification is the only trace (UPI Lite, BNPL)


def build_messages(ledger: dict, catalogue: Catalogue, seed: int, *, noise: bool = True) -> list[dict]:
    view = LedgerView(ledger)
    rng = random.Random(f"valo-messages:{seed}:{ledger['persona']}")
    seen = [f for f in catalogue.select(split="seen", noise=False)]
    txn_formats = [f for f in seen if f.source == "txn"]
    sms_formats = [f for f in txn_formats if f.channel == "sms"]
    notif_formats = [f for f in txn_formats if f.channel == "notification"]
    out: list[dict] = []

    for e in ledger["transactions"]:
        sms = next((f for f in sms_formats if compatible(f, e, view)), None)
        if sms is not None:
            out.append(render_entry(sms, e, view, rng))
        notif = next((f for f in notif_formats if compatible(f, e, view)), None)
        if notif is not None and rng.randrange(1000) < (NOTIFY_WITH_SMS if sms else NOTIFY_WITHOUT_SMS):
            out.append(render_entry(notif, e, view, rng))

    start = date.fromisoformat(ledger["start_date"])
    end = start + timedelta(days=ledger["days"])
    for f in seen:
        if f.source == "card_cycle":
            for c in ledger["cycles"]:
                if view.inst[c["instrument_id"]]["type"] == "CREDIT_CARD":
                    out.append(render_cycle(f, c, view, rng))
        elif f.source == "mandate_notice":
            for e in ledger["transactions"]:
                m = view.mandates.get(e["mandate_id"]) if e["mandate_id"] else None
                if m and m["pre_debit_notice"]:
                    msg = render_mandate(f, m, view, rng, entry=e)
                    if start <= parse_iso(msg["received_at"]).date() < end:
                        out.append(msg)

    if noise:
        out.extend(build_noise(ledger, view, catalogue, seed))

    out.sort(key=lambda m: (m["received_at"], m["format_id"], m["text"]))
    prefix = ledger["persona"][:3]
    for n, m in enumerate(out, start=1):
        m["id"] = f"{prefix}-m{n:04d}"
        m["persona"] = ledger["persona"]
    return [{k: m[k] for k in ("id", "persona", "received_at", "channel", "sender", "format_id", "class", "text",
                                "ledger_ids", "related_ids", "truth")} for m in out]
