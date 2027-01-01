"""Turn a persona ledger into the inbox it would produce (generator v1).

v1 renders 35 financial formats: the 10 seen formats plus 25 held-out
formats for the special cases (ATM, NACH EMI, fees, interest, reversals,
card refunds, card EMIs, bill payments, UPI Lite, wallets, BNPL, mandates,
balance info and collect requests). The 10 held-out formats that are only
layout variants of seen formats, and the held-out noise, stay reserved:
they never appear in any fixture, so a model trained on fixtures can still
be tested on layouts it has never seen.

Each issuer sends one layout per kind of event: the most specific format
that fits, unless the issuer is listed in GENERIC_LAYOUTS. Coverage is
deliberately incomplete, as on a real phone:

* a few bank and card SMS never arrive (the entry is only on the statement);
* UPI Lite and wallet spends often have no SMS, and some have no
  notification either (gaps the app must show as unexplained);
* cash never produces a message.

The foreign-currency formats (catalogue split v1: a card spend abroad and its
markup) render only for the traveller's foreign entries. A card whose
statement the user never imports (`statements: False`) has every SMS arrive:
the app has no other source for it.

An entry whose ledger `notify` is set has its app notification arrive (true) or not (false) whatever
the draw: the investor's own transfers by UPI, so one prints their UPI ID with their name and
another the ID alone (#294).
"""

from __future__ import annotations

import random
from datetime import date, timedelta

from .catalogue import LEDGER_CHANNELS, TXN_KINDS, Catalogue, Format
from .dates import parse_iso
from .noise import build_noise
from .render import LedgerView, NotRenderable, compatible, render_cycle, render_entry, render_mandate
from .world import PEOPLE

# Held-out formats promoted into the v1 fixtures. Every other held-out format
# stays reserved (never in any fixture).
PROMOTED_HELDOUT = (
    "bank_salary_neft_credit", "bank_imps_debit", "bank_atm_withdrawal", "bank_nach_emi_debit",
    "bank_debit_card_pos", "bank_fee_debit", "bank_interest_credit", "bank_reversal_credit",
    "bank_netbanking_payment", "card_upi_spend", "card_payment_received_b", "card_refund_b", "card_emi_billed",
    "card_due_reminder", "upi_app_received_notif", "upi_lite_topup_notif", "upi_lite_spend_sms",
    "wallet_debit_sms", "wallet_topup_notif", "bnpl_repayment_sms", "bnpl_bill_due", "mandate_created",
    "mandate_executed_notif", "bank_balance_info", "upi_collect_request",
)

# Issuers that confirm several kinds of event with one generic layout
# instead of a dedicated one.
GENERIC_LAYOUTS = {
    "kestrel": {"card_credit_a"},
    "tidewell": {"bank_debit_generic_a"},
}

# per-mille chance that the SMS for an entry arrives, by instrument type
SMS_RATE = {"BANK_ACCOUNT": 980, "CREDIT_CARD": 980, "BNPL": 1000, "UPI_LITE": 300, "WALLET": 700}
NOTIFY_WITH_SMS = 400      # the payment also has an SMS (duplicate across sources)
NOTIFY_WITHOUT_SMS = 850   # the notification is the only trace
COLLECT_REQUEST_RATE = 300  # per-mille of UPI payments to people preceded by a collect request
BALANCE_INFO_RATE = 500     # per-mille per bank account per month


def v1_formats(catalogue: Catalogue) -> list[Format]:
    seen = catalogue.select(split="seen")
    promoted = [catalogue.by_id(fid) for fid in PROMOTED_HELDOUT]
    return seen + promoted + catalogue.select(split="v1")


def reserved_formats(catalogue: Catalogue) -> list[Format]:
    used = {f.id for f in v1_formats(catalogue)}
    return [f for f in catalogue.formats if f.id not in used]


def _breadth(f: Format) -> tuple[int, int, int]:
    """How general a format is: kinds first, then channels, then instrument types (smaller is more specific)."""
    at = f.applies_to
    return len(at.get("kinds") or TXN_KINDS), len(at.get("channels") or LEDGER_CHANNELS), len(at["instrument_types"])


def _renderable(f: Format, e: dict, view: LedgerView) -> bool:
    if not compatible(f, e, view):
        return False
    try:
        render_entry(f, e, view, random.Random(0))
    except NotRenderable:
        return False
    return True


def choose(formats: list[Format], e: dict, view: LedgerView) -> Format | None:
    """The layout the entry's issuer uses for this kind of event."""
    cands = sorted((f for f in formats if _renderable(f, e, view)), key=lambda f: (_breadth(f), f.id))
    if not cands:
        return None
    inst = view.inst[e["instrument_id"]]
    generic = GENERIC_LAYOUTS.get(inst["issuer"] or "", set())
    for f in cands:
        if f.id in generic:
            return f
    return cands[0]


def build_messages_v1(ledger: dict, catalogue: Catalogue, seed: int, *, noise: bool = True) -> list[dict]:
    view = LedgerView(ledger)
    rng = random.Random(f"valo-messages-v1:{seed}:{ledger['persona']}")
    fmts = [f for f in v1_formats(catalogue) if not f.is_noise]
    txn = [f for f in fmts if f.source == "txn"]
    sms_formats = [f for f in txn if f.channel == "sms"]
    notif_formats = [f for f in txn if f.channel == "notification"]
    by_id = {f.id: f for f in fmts}
    start = date.fromisoformat(ledger["start_date"])
    end = start + timedelta(days=ledger["days"])
    out: list[dict] = []

    for e in ledger["transactions"]:
        inst = view.inst[e["instrument_id"]]
        sms = choose(sms_formats, e, view)
        notif = choose(notif_formats, e, view)
        sms_roll, notif_roll = rng.randrange(1000), rng.randrange(1000)
        always = inst.get("statements") is False
        sent_sms = sms is not None and (always or sms_roll < SMS_RATE.get(inst["type"], 0))
        if sent_sms:
            out.append(render_entry(sms, e, view, rng))
        notify = e.get("notify")  # set on a few entries only (the investor's own transfers, #294)
        if notif is not None and (notif_roll < (NOTIFY_WITH_SMS if sent_sms else NOTIFY_WITHOUT_SMS)
                                  if notify is None else notify):
            out.append(render_entry(notif, e, view, rng))
        collect = by_id["upi_collect_request"]
        if e["merchant_key"] in PEOPLE and compatible(collect, e, view) and rng.randrange(1000) < COLLECT_REQUEST_RATE:
            ask = parse_iso(e["at"]) - timedelta(minutes=rng.randint(2, 40))
            out.append(render_entry(collect, e, view, rng, at=ask))

    # statement-generated messages: card statements and due reminders, BNPL bills
    for c in ledger["cycles"]:
        typ = view.inst[c["instrument_id"]]["type"]
        names = ("card_statement_a", "card_due_reminder") if typ == "CREDIT_CARD" else ("bnpl_bill_due",)
        for fid in names:
            msg = render_cycle(by_id[fid], c, view, rng)
            if parse_iso(msg["received_at"]).date() < end:
                out.append(msg)

    # mandates: registration (when it happened in the window) and pre-debit notices
    for m in ledger["mandates"]:
        created = date.fromisoformat(m["created_on"])
        if start <= created < end:
            out.append(render_mandate(by_id["mandate_created"], m, view, rng))
    for e in ledger["transactions"]:
        m = view.mandates.get(e["mandate_id"]) if e["mandate_id"] else None
        if m and m["pre_debit_notice"]:
            msg = render_mandate(by_id["mandate_predebit_a"], m, view, rng, entry=e)
            if start <= parse_iso(msg["received_at"]).date() < end:
                out.append(msg)

    # balance enquiries: the balance after the last entry of a month on a bank account
    last_of_month: dict[tuple[str, str], dict] = {}
    for e in ledger["transactions"]:
        if view.inst[e["instrument_id"]]["type"] == "BANK_ACCOUNT":
            last_of_month[(e["instrument_id"], e["at"][:7])] = e
    for key in sorted(last_of_month):
        if rng.randrange(1000) < BALANCE_INFO_RATE:
            out.append(render_entry(by_id["bank_balance_info"], last_of_month[key], view, rng))

    if noise:
        out.extend(build_noise(ledger, view, catalogue, seed))

    out.sort(key=lambda m: (m["received_at"], m["format_id"], m["text"]))
    prefix = ledger["persona"][:3]
    for n, m in enumerate(out, start=1):
        m["id"] = f"{prefix}-m{n:05d}"
        m["persona"] = ledger["persona"]
    return [{k: m[k] for k in ("id", "persona", "received_at", "channel", "sender", "format_id", "class", "text",
                                "ledger_ids", "related_ids", "truth")} for m in out]
