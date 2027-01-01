"""Render any catalogue format from a ledger entry, card cycle, mandate or noise
context, together with its per-field ground truth."""

from __future__ import annotations

import random
import re
from datetime import date, datetime, timedelta

from .catalogue import OPTIONAL_SEGMENT, TRUTH_FIELDS, Format, placeholders
from .dates import IST, format_date, format_time, iso, parse_iso
from .money import format_amount
from .world import ISSUERS, MERCHANTS, PEOPLE

SENDER_PREFIXES = ("AD", "AX", "BP", "BZ", "CP", "JD", "JM", "TX", "VK", "VM")
SENDER_SUFFIX = {"header": "", "header_t": "-T", "header_s": "-S", "header_p": "-P"}

MODE_BY_CHANNEL = {
    "upi": "UPI", "upi_lite": "UPI LITE", "neft": "NEFT", "imps": "IMPS", "nach": "NACH",
    "autopay": "UPI-AUTOPAY", "netbanking": "NETBANKING", "atm": "ATM", "debit_card": "POS",
    "card": "CARD", "wallet": "WALLET", "bnpl": "PAYLATER", "cash": "CASH", "interest": "INT.PD",
    "charge": "CHRG",
}


class NotRenderable(Exception):
    pass


def mask(last4: str | None, style: str) -> str | None:
    if last4 is None:
        return None
    if style == "ending":
        return f"ending {last4}"
    if style == "plain":
        return last4
    return f"{style}{last4}"


def merchant_text(name: str | None, vpa: str | None, style: str, city: str) -> str | None:
    if style == "vpa":
        return vpa
    if name is None:
        return None
    if style == "upper":
        return name.upper()
    if style == "upper20":
        return name.upper()[:20].rstrip()
    if style == "name":
        return name
    if style == "descriptor":
        return re.sub(r"[^A-Z0-9]", "", name.upper())[:14] + "*" + city
    raise ValueError(style)


def mode_label(entry: dict) -> str:
    if entry["kind"] == "REVERSAL":
        return "UPI-REV"
    return MODE_BY_CHANNEL[entry["channel"]]


def fill(template: str, values: dict) -> tuple[str, set[str]]:
    """Fill a template. Required placeholders without a value raise NotRenderable;
    [[optional]] segments are dropped when any of their placeholders is missing."""
    used: set[str] = set()
    parts = OPTIONAL_SEGMENT.split(template)
    out = []
    for i, part in enumerate(parts):
        names = placeholders(part)
        ok = all(values.get(n) is not None for n in names)
        if i % 2 == 0:
            if not ok:
                raise NotRenderable([n for n in names if values.get(n) is None])
        elif not ok:
            continue
        used.update(names)
        out.append(part.format_map({n: values[n] for n in names}))
    return "".join(out), used


class LedgerView:
    """Lookups over one persona's ledger."""

    def __init__(self, ledger: dict):
        self.ledger = ledger
        self.persona = ledger["persona"]
        self.city = ledger["profile"]["city"]
        self.inst = {i["id"]: i for i in ledger["instruments"]}
        self.mandates = {m["id"]: m for m in ledger["mandates"]}
        self.txns = {t["id"]: t for t in ledger["transactions"]}
        self.upi_app = ISSUERS[ledger["profile"]["upi_app"]]
        self.banks = sorted({i["issuer"] for i in ledger["instruments"] if i["issuer"] and ISSUERS[i["issuer"]]["kind"] == "bank"})
        self.cards = [i for i in ledger["instruments"] if i["type"] == "CREDIT_CARD"]

    def app_for(self, inst: dict | None) -> dict:
        if inst and inst.get("issuer") and ISSUERS[inst["issuer"]]["kind"] in ("upi_app", "wallet", "bnpl"):
            return ISSUERS[inst["issuer"]]
        return self.upi_app

    def bank_for(self, inst: dict | None) -> dict:
        if inst is None:
            return ISSUERS[self.banks[0]]
        if inst.get("issuer") and ISSUERS[inst["issuer"]]["kind"] == "bank":
            return ISSUERS[inst["issuer"]]
        if inst.get("funded_by"):
            return self.bank_for(self.inst[inst["funded_by"]])
        return ISSUERS[inst["issuer"]] if inst.get("issuer") else ISSUERS[self.banks[0]]


def is_fx(entry: dict) -> bool:
    """A card spend in a foreign currency, or the markup charged on one."""
    return bool(entry.get("fx") or entry.get("fx_markup_of"))


def printed_kind(entry: dict) -> str:
    """The kind a bank's message prints an entry as. Only the user knows two cases (#294): money put
    into an investment, or paid back out of one, and a move to their own account at a bank Valo doesn't
    read (an internal transfer with no credit leg). The bank prints both as any payment or credit."""
    kind, debit = entry["kind"], entry["direction"] == "DEBIT"
    own_elsewhere = kind == "INTERNAL_TRANSFER" and not any(lk["type"] == "TRANSFER_PAIR" for lk in entry["links"])
    if kind == "INVESTMENT" or own_elsewhere:
        return "PURCHASE" if debit else "INCOME"
    return kind


def compatible(fmt: Format, entry: dict, view: LedgerView) -> bool:
    if fmt.source not in ("txn", "txn_context"):
        return False
    at = fmt.applies_to
    if bool(at.get("fx")) != is_fx(entry):
        return False
    inst = view.inst[entry["instrument_id"]]
    if inst["type"] not in at["instrument_types"] or entry["direction"] not in at["directions"]:
        return False
    if at.get("kinds") and printed_kind(entry) not in at["kinds"]:
        return False
    if at.get("channels") and entry["channel"] not in at["channels"]:
        return False
    return True


def sender_for(fmt: Format, rng: random.Random, issuer: dict, app: dict) -> str:
    if fmt.sender == "app":
        return app["name"]
    if fmt.sender == "phone":
        return "+9155" + "".join(str(rng.randrange(10)) for _ in range(8))
    return f"{rng.choice(SENDER_PREFIXES)}-{issuer['code']}{SENDER_SUFFIX[fmt.sender]}"


def base_values(fmt: Format, view: LedgerView, inst: dict | None, rng: random.Random) -> dict:
    bank = view.bank_for(inst)
    app = view.app_for(inst)
    return {
        "bank": bank["name"],
        "bank_short": bank["short"],
        "helpline": bank["helpline"],
        "app": app["name"],
        "acct_word": "Card" if inst and inst["type"] == "CREDIT_CARD" else "A/c",
        "account": mask(inst["last4"], fmt.style("account", "XX")) if inst else None,
        "card": mask(inst["last4"], fmt.style("card", "XX")) if inst and inst["type"] in ("CREDIT_CARD", "DEBIT_CARD") else None,
        "otp": "".join(str(rng.randrange(10)) for _ in range(6)),
        "valid_minutes": str(rng.choice((3, 5, 10))),
        "phone": "+91 55" + "".join(str(rng.randrange(10)) for _ in range(8)),
        "percent": str(rng.choice((5, 10, 15, 20))),
        "offer_amount": format_amount(rng.choice(_offer_choices(fmt.id)) * 100, fmt.style("amount", "grouped_compact")),
    }


# Rupee amounts that look plausible for each kind of promo or scam.
OFFER_AMOUNTS_RS = {
    "promo_cashback": (100, 150, 250, 500, 1000),
    "promo_loan": (50_000, 150_000, 250_000, 500_000, 1_000_000),
    "promo_limit_increase": (150_000, 250_000, 400_000, 500_000),
    "scam_prize": (25_000, 50_000, 100_000, 1_000_000, 2_500_000),
    "scam_reward": (1240, 2850, 4999, 7500),
}


def _offer_choices(format_id: str) -> tuple[int, ...]:
    for prefix, choices in OFFER_AMOUNTS_RS.items():
        if format_id.startswith(prefix):
            return choices
    return (5000, 10_000, 25_000)


def make_message(fmt: Format, text: str, sender: str, received: datetime, truth: dict,
                 ledger_ids: list[str], related_ids: list[str]) -> dict:
    """`truth` has every TRUTH_FIELDS key, and `currency` too when the amount isn't in rupees."""
    keys = TRUTH_FIELDS + (("currency",) if "currency" in truth else ())
    assert set(truth) == set(keys)
    return {
        "received_at": iso(received),
        "channel": fmt.channel,
        "sender": sender,
        "format_id": fmt.id,
        "class": fmt.cls,
        "text": text,
        "ledger_ids": ledger_ids,
        "related_ids": related_ids,
        "truth": {k: truth[k] for k in keys},
    }


def empty_truth() -> dict:
    return {"is_txn": False, "kind": None, "amount": None, "direction": None, "account_last4": None,
            "merchant": None, "ref_no": None, "balance": None, "date": None}


def _delay(fmt: Format, rng: random.Random) -> timedelta:
    if fmt.channel == "notification":
        return timedelta(seconds=rng.randint(0, 6))
    return timedelta(seconds=rng.randint(2, 75) if rng.randrange(10) else rng.randint(76, 600))


def render_entry(fmt: Format, entry: dict, view: LedgerView, rng: random.Random, *, at: datetime | None = None) -> dict:
    """Render a txn or txn_context format for a ledger entry. Raises NotRenderable."""
    if not compatible(fmt, entry, view):
        raise NotRenderable("incompatible")
    inst = view.inst[entry["instrument_id"]]
    t = parse_iso(entry["at"])
    v = base_values(fmt, view, inst, rng)
    via = view.inst.get(entry["via_instrument_id"]) if entry["via_instrument_id"] else None
    card_inst = via if via else (inst if inst["type"] == "CREDIT_CARD" else None)
    card_last4 = card_inst["last4"] if card_inst else None
    owed = inst["type"] in ("CREDIT_CARD", "BNPL")
    if fmt.balance_semantics == "available_balance" and not owed:
        balance = entry["balance_after_paise"]
    elif fmt.balance_semantics == "available_limit" and inst["type"] == "CREDIT_CARD":
        balance = inst["credit_limit_paise"] - entry["balance_after_paise"]
    else:
        balance = None
    amount_style = fmt.style("amount", "2dp")
    fx = entry.get("fx")
    amount = fx["amount_minor"] if fx else entry["amount_paise"]
    city = MERCHANTS.get(entry["merchant_key"] or "", {}).get("city", view.city)
    mandate = view.mandates.get(entry["mandate_id"]) if entry["mandate_id"] else None
    if inst["type"] == "UPI_LITE":
        source = "UPI Lite"
    elif inst["type"] == "CREDIT_CARD":
        source = f"{v['bank']} {'RuPay ' if inst.get('rupay') else ''}Credit Card"
    else:
        source = f"{v['bank']} A/c"
    v.update({
        "amount": format_amount(amount, amount_style),
        "currency": fx["currency"] if fx else None,
        "balance": format_amount(balance, amount_style) if balance is not None and balance >= 0 else None,
        "outstanding": format_amount(entry["balance_after_paise"], amount_style) if owed and entry["balance_after_paise"] >= 0 else None,
        "card": mask(card_last4, fmt.style("card", "XX")),
        "date": format_date(t, fmt.style("date", "dd-mm-yy")),
        "time": format_time(t, fmt.style("time", "HH:MM")),
        "merchant": merchant_text(entry["merchant"], entry["vpa"], fmt.style("merchant", "name"), city),
        "ref_no": entry["ref_no"],
        "mode": mode_label(entry),
        "upi_type": "P2P" if entry["merchant_key"] is None or entry["merchant_key"] in PEOPLE else "P2M",
        "source": source,
        "mandate_ref": mandate["mandate_ref"] if mandate else None,
        "installment": entry["emi_installment"],
        "counter_account": mask(entry["counter_last4"], fmt.style("counter_account", "XX")),
    })
    text, used = fill(fmt.template, v)
    truth = empty_truth()
    if fmt.is_txn:
        truth.update({
            "is_txn": True,
            "kind": entry["kind"],
            "direction": entry["direction"],
            "amount": amount if "amount" in used else None,
            "account_last4": inst["last4"] if "account" in used else (card_last4 if "card" in used else None),
            "merchant": v["merchant"] if "merchant" in used else None,
            "ref_no": entry["ref_no"] if "ref_no" in used else None,
            "balance": balance if "balance" in used else None,
            "date": t.date().isoformat() if "date" in used else None,
        })
        if fx and "currency" in used:
            truth["currency"] = fx["currency"]
        ledger_ids, related = [entry["id"]], []
    else:
        ledger_ids, related = [], [entry["id"]]
    issuer = ISSUERS[inst["issuer"]] if inst.get("issuer") else ISSUERS[view.banks[0]]
    sender = sender_for(fmt, rng, issuer, view.app_for(inst))
    received = at if at is not None else t + _delay(fmt, rng)
    return make_message(fmt, text, sender, received, truth, ledger_ids, related)


def render_cycle(fmt: Format, cycle: dict, view: LedgerView, rng: random.Random, *, at: datetime | None = None) -> dict:
    inst = view.inst[cycle["instrument_id"]]
    wanted = "CREDIT_CARD" if fmt.source == "card_cycle" else "BNPL"
    if inst["type"] != wanted:
        raise NotRenderable("cycle type")
    v = base_values(fmt, view, inst, rng)
    style = fmt.style("amount", "2dp")
    v.update({
        "total_due": format_amount(cycle["total_due_paise"], style),
        "min_due": format_amount(cycle["min_due_paise"], style),
        "due_date": format_date(date.fromisoformat(cycle["due_date"]), fmt.style("date", "dd-mm-yy")),
    })
    text, _ = fill(fmt.template, v)
    if at is None:
        d = date.fromisoformat(cycle["statement_date"])
        if fmt.cls == "reminder":
            d = max(d, date.fromisoformat(cycle["due_date"]) - timedelta(days=3))
        at = datetime(d.year, d.month, d.day, rng.randint(8, 11), rng.randint(0, 59), rng.randint(0, 59), tzinfo=IST)
    issuer = ISSUERS[inst["issuer"]]
    return make_message(fmt, text, sender_for(fmt, rng, issuer, view.app_for(inst)), at, empty_truth(), [], [cycle["id"]])


def mandate_amount_on(mandate: dict, day: date) -> int:
    return [a for a in mandate["amounts"] if a["from"] <= day.isoformat()][-1]["amount_paise"]


def render_mandate(fmt: Format, mandate: dict, view: LedgerView, rng: random.Random, *,
                   entry: dict | None = None, at: datetime | None = None) -> dict:
    """mandate (registration) or mandate_notice (pre-debit, needs the upcoming entry)."""
    inst = view.inst[mandate["instrument_id"]]
    v = base_values(fmt, view, inst, rng)
    style = fmt.style("amount", "2dp")
    if fmt.source == "mandate_notice":
        if entry is None:
            raise NotRenderable("mandate notice needs the debit entry")
        debit_day = parse_iso(entry["at"]).date()
        amount = entry["amount_paise"]
        v["due_date"] = format_date(debit_day, fmt.style("date", "dd-mm-yy"))
        if at is None:
            d = debit_day - timedelta(days=1)
            at = datetime(d.year, d.month, d.day, rng.randint(9, 12), rng.randint(0, 59), rng.randint(0, 59), tzinfo=IST)
        related = [mandate["id"], entry["id"]]
    elif fmt.source == "mandate":
        amount = mandate["max_amount_paise"]
        if at is None:
            d = date.fromisoformat(mandate["created_on"])
            at = datetime(d.year, d.month, d.day, rng.randint(9, 21), rng.randint(0, 59), rng.randint(0, 59), tzinfo=IST)
        related = [mandate["id"]]
    else:
        raise NotRenderable("not a mandate format")
    v.update({
        "amount": format_amount(amount, style),
        "merchant": merchant_text(mandate["merchant"], None, fmt.style("merchant", "name"), view.city),
        "mandate_ref": mandate["mandate_ref"],
        "frequency": mandate["frequency"],
    })
    text, _ = fill(fmt.template, v)
    issuer = ISSUERS[inst["issuer"]]
    return make_message(fmt, text, sender_for(fmt, rng, issuer, view.app_for(inst)), at, empty_truth(), [], related)


def render_noise(fmt: Format, view: LedgerView, rng: random.Random, at: datetime) -> dict:
    """Formats with source=noise (login OTPs, promos, scams)."""
    if fmt.source != "noise":
        raise NotRenderable("not a noise format")
    issuer_key = rng.choice(view.banks)
    issuer = ISSUERS[issuer_key]
    bank_inst = next((i for i in view.inst.values() if i["issuer"] == issuer_key and i["type"] == "BANK_ACCOUNT"), None)
    v = base_values(fmt, view, bank_inst, rng)
    online = sorted(k for k, m in MERCHANTS.items() if m.get("online"))
    code = "".join(str(rng.randrange(10)) for _ in range(4))
    if fmt.category == "scam":
        url = f"http://{issuer['short'].lower()}-{rng.choice(('kyc', 'secure', 'reward', 'verify'))}-{code}.example/u"
    else:
        url = f"https://{issuer['web']}/o/{code}"
    v.update({
        "url": url,
        "merchant": merchant_text(MERCHANTS[rng.choice(online)]["name"], None, fmt.style("merchant", "name"), view.city),
        "amount": format_amount(rng.randint(15, 250) * 100 * 100, fmt.style("amount", "compact")),
        "due_date": format_date(at.date() + timedelta(days=rng.randint(5, 20)), fmt.style("date", "dd-mm-yy")),
    })
    text, _ = fill(fmt.template, v)
    return make_message(fmt, text, sender_for(fmt, rng, issuer, view.upi_app), at, empty_truth(), [], [])


def render_any(fmt: Format, view: LedgerView, rng: random.Random, subject) -> dict:
    """Dispatch on the format's source. `subject` is an entry, cycle, mandate,
    (mandate, entry) pair or a datetime (noise)."""
    if fmt.source in ("txn", "txn_context"):
        return render_entry(fmt, subject, view, rng)
    if fmt.source in ("card_cycle", "bnpl_cycle"):
        return render_cycle(fmt, subject, view, rng)
    if fmt.source == "mandate":
        return render_mandate(fmt, subject, view, rng)
    if fmt.source == "mandate_notice":
        mandate, entry = subject
        return render_mandate(fmt, mandate, view, rng, entry=entry)
    if fmt.source == "noise":
        return render_noise(fmt, view, rng, subject)
    raise ValueError(fmt.source)


def candidates(fmt: Format, view: LedgerView) -> list:
    """Everything in a ledger this format can be rendered from."""
    L = view.ledger
    if fmt.source in ("txn", "txn_context"):
        out = []
        for e in L["transactions"]:
            if not compatible(fmt, e, view):
                continue
            try:
                render_entry(fmt, e, view, random.Random(0))
            except NotRenderable:
                continue
            out.append(e)
        return out
    if fmt.source == "card_cycle":
        return [c for c in L["cycles"] if view.inst[c["instrument_id"]]["type"] == "CREDIT_CARD"]
    if fmt.source == "bnpl_cycle":
        return [c for c in L["cycles"] if view.inst[c["instrument_id"]]["type"] == "BNPL"]
    if fmt.source == "mandate":
        return list(L["mandates"])
    if fmt.source == "mandate_notice":
        return [(view.mandates[e["mandate_id"]], e) for e in L["transactions"]
                if e["mandate_id"] and view.mandates[e["mandate_id"]]["pre_debit_notice"]]
    if fmt.source == "noise":
        start = date.fromisoformat(L["start_date"])
        return [datetime(start.year, start.month, start.day, 12, 0, 0, tzinfo=IST) + timedelta(days=d) for d in range(L["days"])]
    raise ValueError(fmt.source)
