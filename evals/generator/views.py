"""Ground-truth monthly totals for the three views (PROJECT.md §6 Rules).

What the app can know is what reached it. An entry is *captured* when an SMS
or app notification reports it (message ledger_ids) or it is on an imported
statement (bank accounts, credit cards, BNPL). Totals use captured entries
only; spends on cash, UPI Lite and wallets that nothing reported are
*unexplained* (gaps are shown, never filled). G2 compares the app's ledger
with these numbers exactly, so every value is integer paise and every rule
below is exact. Months are calendar months in IST, by the entry's date.

Spent (counted on the transaction date, card and BNPL spends included):
  + PURCHASE, EMI, FEE and INTEREST debits on any instrument
  - REFUND credits, in the category of the purchase they refund
  Not spending: INCOME, INTERNAL_TRANSFER, CARD_BILL_PAYMENT, TOPUP,
  ATM_WITHDRAWAL (moves between own instruments), FAILED and REVERSAL
  (a reversal cancels a failed debit), INTEREST credits (income).

Cash flow (money in and out of cash-like instruments: bank, UPI Lite,
wallet, cash; card spend appears on the bill payment date):
  in  = INCOME + INTEREST credits on those instruments
  out = PURCHASE, EMI, FEE, INTEREST and CARD_BILL_PAYMENT debits on them
        - REFUND credits on them
  Excluded: transfers, top-ups and ATM withdrawals between own instruments,
  FAILED and REVERSAL, and everything on credit cards and BNPL except
  through the bill payment.

Spent by merchant, as of a day (not stored; the evals ask it per question):
  the Spent rule for any date range, grouped by the generator's merchant name,
  a REFUND under the merchant of the purchase it refunds. Only what the app
  can know on that day counts: entries reported by a message received by the
  end of the day, or on a statement whose period ended before it (a statement
  closing that day isn't out yet). So a sum over debits alone, or over every
  captured entry, isn't what a tool answers; refunds and late statements move it.

Foreign currencies: every amount here is in rupees. A card spend abroad
counts at the rupee amount the card bills (the entry's amount_paise; its
`fx` field has the currency amount and the rate), and the cross-currency
markup is a FEE like any other.

Not spent (#294): money put into an investment (INVESTMENT debits, and the money paid back out
of one as INVESTMENT credits) is neither spending nor cash-flow money out, and neither is a move to
the user's own account at a bank Valo doesn't read (an INTERNAL_TRANSFER debit with no credit leg).
A persona that has either (the investor) also gets, each month, `not_spent`: invested = captured
INVESTMENT debits, moved_out = captured INTERNAL_TRANSFER debits with no other leg, as the app's
SpendEngine.notSpent adds them up. Other personas have no such key, so their totals are unchanged.

Owed (credit cards and BNPL, until paid):
  end of month = outstanding after the month's last entry (negative is a
  credit balance); charged = debits, repaid = CARD_BILL_PAYMENT credits,
  refunded = REFUND credits; previous end + charged - repaid - refunded = end.
"""

from __future__ import annotations

from collections import defaultdict
from datetime import date, datetime, timedelta, timezone

from .ledger import ASSET_TYPES, LIABILITY_TYPES
from .statements import has_statements, months

SPENDING_DEBIT_KINDS = ("PURCHASE", "EMI", "FEE", "INTEREST")
CASH_OUT_KINDS = SPENDING_DEBIT_KINDS + ("CARD_BILL_PAYMENT",)
GAP_TYPES = ("CASH", "UPI_LITE", "WALLET")
RULES_VERSION = 1
IST = timezone(timedelta(hours=5, minutes=30))


def capture_sources(ledger: dict, messages: list[dict]) -> dict[str, list[str]]:
    """txn id -> sorted sources that report it: notification, sms, statement."""
    inst = {i["id"]: i for i in ledger["instruments"]}
    src: dict[str, set[str]] = {e["id"]: set() for e in ledger["transactions"]}
    for m in messages:
        for tid in m["ledger_ids"]:
            src[tid].add(m["channel"])
    for e in ledger["transactions"]:
        if has_statements(inst[e["instrument_id"]]):
            src[e["id"]].add("statement")
    return {k: sorted(v) for k, v in src.items()}


def captured_by(messages: list[dict], statements: list[dict], today: date) -> set[str]:
    """Txn ids the app knows on `today`: reported by a message received by the end of `today`
    (IST), or on a statement whose period ended before `today`."""
    seen = {tid for m in messages
            if datetime.fromisoformat(m["received_at"]).astimezone(IST).date() <= today
            for tid in m["ledger_ids"]}
    return seen | {tid for s in statements if date.fromisoformat(s["period_end"]) < today for tid in s["ledger_ids"]}


def spent_by_merchant(ledger: dict, messages: list[dict], statements: list[dict],
                      start: date, end: date, today: date) -> dict[str | None, int]:
    """Spent (paise) per merchant name from `start` to `end` inclusive, by IST date, as the app
    could know it on `today`: spending debits minus refunds, each refund under the merchant of
    the purchase it refunds. Merchants that net to zero stay in, with 0."""
    txns = {e["id"]: e for e in ledger["transactions"]}
    captured = captured_by(messages, statements, today)
    out: dict[str | None, int] = {}
    for e in ledger["transactions"]:
        if e["id"] not in captured or not start <= date.fromisoformat(e["at"][:10]) <= end:
            continue
        if e["direction"] == "DEBIT" and e["kind"] in SPENDING_DEBIT_KINDS:
            _add(out, e["merchant"], e["amount_paise"])
        elif e["direction"] == "CREDIT" and e["kind"] == "REFUND":
            orig = txns[next(lk["to"] for lk in e["links"] if lk["type"] == "REFUND_OF")]
            _add(out, orig["merchant"], -e["amount_paise"])
    return out


def _paired(e: dict) -> bool:
    return any(lk["type"] == "TRANSFER_PAIR" for lk in e["links"])


def _add(d: dict, k: str, v: int) -> None:
    d[k] = d.get(k, 0) + v


def monthly_totals(ledger: dict, sources: dict[str, list[str]]) -> dict:
    inst = {i["id"]: i for i in ledger["instruments"]}
    txns = {e["id"]: e for e in ledger["transactions"]}
    held = [i["id"] for i in ledger["instruments"] if i["type"] in ASSET_TYPES]
    owed_ids = [i["id"] for i in ledger["instruments"] if i["type"] in LIABILITY_TYPES]
    balance = {k: inst[k]["opening_balance_paise"] for k in held + owed_ids}
    by_month: dict[str, list[dict]] = defaultdict(list)
    for e in ledger["transactions"]:
        by_month[e["at"][:7]].append(e)
    has_not_spent = any(e["kind"] == "INVESTMENT" or (e["kind"] == "INTERNAL_TRANSFER" and not _paired(e))
                        for e in ledger["transactions"])

    out = []
    for first, _ in months(date.fromisoformat(ledger["start_date"]), ledger["days"]):
        key = first.isoformat()[:7]
        opening = dict(balance)
        spent: dict[str, int] = {}
        cash_in = cash_out = 0
        charged = repaid = refunded = 0
        gaps: dict[str, int] = {}
        gap_ids: list[str] = []
        invested = moved_out = 0
        for e in by_month.get(key, []):
            i = inst[e["instrument_id"]]
            kind, debit, amt = e["kind"], e["direction"] == "DEBIT", e["amount_paise"]
            balance[i["id"]] = e["balance_after_paise"]
            if i["type"] in LIABILITY_TYPES:
                if debit:
                    charged += amt
                elif kind == "CARD_BILL_PAYMENT":
                    repaid += amt
                elif kind == "REFUND":
                    refunded += amt
                else:
                    raise ValueError(f"unexpected credit on a liability: {e['id']} {kind}")
            if not sources[e["id"]]:
                if debit and kind == "PURCHASE" and i["type"] in GAP_TYPES:
                    _add(gaps, i["id"], amt)
                    gap_ids.append(e["id"])
                    continue
                if kind in SPENDING_DEBIT_KINDS + ("REFUND", "INCOME", "INVESTMENT"):
                    raise ValueError(f"uncaptured {kind} outside cash, UPI Lite and wallets: {e['id']}")
                continue  # the other leg of a move between own instruments
            if debit and kind == "INVESTMENT":
                invested += amt
            elif debit and kind == "INTERNAL_TRANSFER" and not _paired(e):
                moved_out += amt
            if debit and kind in SPENDING_DEBIT_KINDS:
                _add(spent, e["category"], amt)
            elif not debit and kind == "REFUND":
                orig = txns[next(lk["to"] for lk in e["links"] if lk["type"] == "REFUND_OF")]
                _add(spent, orig["category"], -amt)
            if i["type"] in ASSET_TYPES:
                if not debit and kind in ("INCOME", "INTEREST"):
                    cash_in += amt
                elif debit and kind in CASH_OUT_KINDS:
                    cash_out += amt
                elif not debit and kind == "REFUND":
                    cash_out -= amt
        month = {
            "month": key,
            "spent": {"total_paise": sum(spent.values()), "by_category": dict(sorted(spent.items()))},
            "cash_flow": {"in_paise": cash_in, "out_paise": cash_out, "net_paise": cash_in - cash_out},
            "owed": {
                "end_paise": sum(balance[k] for k in owed_ids),
                "by_instrument": {k: balance[k] for k in owed_ids},
                "charged_paise": charged, "repaid_paise": repaid, "refunded_paise": refunded,
            },
            "unexplained": {"total_paise": sum(gaps.values()), "by_instrument": dict(sorted(gaps.items())),
                            "txn_ids": gap_ids},
            "balances": {k: {"opening_paise": opening[k], "closing_paise": balance[k]} for k in held + owed_ids},
        }
        if has_not_spent:
            month["not_spent"] = {"invested_paise": invested, "moved_out_paise": moved_out}
        out.append(month)
    return {
        "persona": ledger["persona"],
        "rules_version": RULES_VERSION,
        "amount_unit": "paise",
        "rules": [
            "captured = reported by an SMS or notification, or on an imported statement (bank, credit card, BNPL)",
            "spent = PURCHASE+EMI+FEE+INTEREST debits on any instrument, minus REFUND credits in the refunded purchase's category, by transaction date",
            "cash_flow.in = INCOME+INTEREST credits on bank, UPI Lite, wallet and cash",
            "cash_flow.out = PURCHASE+EMI+FEE+INTEREST+CARD_BILL_PAYMENT debits on bank, UPI Lite, wallet and cash, minus REFUND credits on them",
            "owed = outstanding on credit cards and BNPL at month end; previous + charged - repaid - refunded",
            "unexplained = uncaptured PURCHASE debits on cash, UPI Lite and wallets (not in spent or cash_flow)",
            "never spending: INCOME, INTERNAL_TRANSFER, CARD_BILL_PAYMENT, TOPUP, ATM_WITHDRAWAL, FAILED, REVERSAL",
        ],
        "months": out,
        "year": _year(out),
    }


def _year(months_: list[dict]) -> dict:
    spent: dict[str, int] = {}
    gaps: dict[str, int] = {}
    for m in months_:
        for k, v in m["spent"]["by_category"].items():
            _add(spent, k, v)
        for k, v in m["unexplained"]["by_instrument"].items():
            _add(gaps, k, v)
    cin = sum(m["cash_flow"]["in_paise"] for m in months_)
    cout = sum(m["cash_flow"]["out_paise"] for m in months_)
    year = {
        "spent": {"total_paise": sum(spent.values()), "by_category": dict(sorted(spent.items()))},
        "cash_flow": {"in_paise": cin, "out_paise": cout, "net_paise": cin - cout},
        "owed_end_paise": months_[-1]["owed"]["end_paise"],
        "unexplained": {"total_paise": sum(gaps.values()), "by_instrument": dict(sorted(gaps.items()))},
    }
    if "not_spent" in months_[0]:
        year["not_spent"] = {k: sum(m["not_spent"][k] for m in months_) for k in ("invested_paise", "moved_out_paise")}
    return year
