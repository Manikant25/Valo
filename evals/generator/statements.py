"""Monthly account statements (CSV) for the StatementImporter and the reconciler.

One CSV per calendar month for every bank account, credit card and BNPL
account (what a user downloads from net banking or the card portal), except
one the user never imports (`statements: False`). UPI Lite, wallets and cash
have no statement. Columns:

    Date,Narration,Ref No,Debit,Credit,Balance

The first row is OPENING BALANCE and the last CLOSING BALANCE (balance
column only). Amounts are rupees with two decimals, never grouped. Bank
accounts print the balance held, so opening + credits - debits = closing.
Credit cards and BNPL print the amount owed, so opening + debits - credits
= closing (a negative balance is money the issuer owes the user). Each
issuer has its own date style.

The index (statements.json) carries the same numbers in paise, the ledger
ids of the lines in order, and the card cycle a card month overlaps.
"""

from __future__ import annotations

import csv
import io
from datetime import date, timedelta

from .dates import format_date, parse_iso
from .money import format_amount

STATEMENT_TYPES = ("BANK_ACCOUNT", "CREDIT_CARD", "BNPL")
LIABILITY_TYPES = ("CREDIT_CARD", "BNPL")
HEADER = ("Date", "Narration", "Ref No", "Debit", "Credit", "Balance")

DATE_STYLE = {
    "zenora": "dd/mm/yyyy",
    "kestrel": "dd-mm-yyyy",
    "amberline": "dd Mon yyyy",
    "tidewell": "yyyy-mm-dd",
    "laterlane": "dd-Mon-yy",
}


def has_statements(inst: dict) -> bool:
    return inst["type"] in STATEMENT_TYPES and inst.get("statements", True)


def months(start: date, days: int) -> list[tuple[date, date]]:
    """(first day, last day) of each calendar month in the window."""
    end = start + timedelta(days=days - 1)
    out = []
    d = start
    while d <= end:
        nxt = date(d.year + (d.month == 12), d.month % 12 + 1, 1)
        out.append((d, min(nxt - timedelta(days=1), end)))
        d = nxt
    return out


def _signed(amount: int) -> str:
    return ("-" if amount < 0 else "") + format_amount(abs(amount), "2dp")


def narration(e: dict, inst: dict, view_inst: dict) -> str:
    kind, ch = e["kind"], e["channel"]
    who = (e["merchant"] or "").upper()
    ref = e["ref_no"] or ""
    if inst["type"] == "CREDIT_CARD":
        if kind == "CARD_BILL_PAYMENT":
            return "PAYMENT RECEIVED - THANK YOU"
        if kind == "REFUND":
            return f"REFUND {who}"
        if kind == "EMI":
            return f"EMI {e['emi_installment']} {who}"
        if kind == "INTEREST":
            return "FINANCE CHARGES"
        if kind == "FEE":
            return who
        return f"{'UPI ' if ch == 'upi' else ''}{who}"
    if inst["type"] == "BNPL":
        if kind == "CARD_BILL_PAYMENT":
            return "REPAYMENT RECEIVED"
        if kind == "REFUND":
            return f"REFUND {who}"
        return who
    # bank account
    if kind == "INTEREST":
        return "INT.PD SAVINGS"
    if kind == "FEE":
        return f"CHRG {who}"
    if kind == "REVERSAL":
        return f"REV-UPI/{ref}/{who}"
    if kind == "FAILED":
        return f"UPI/{ref}/{who}/FAILED"
    if ch in ("upi", "autopay"):
        tag = "UPI-AUTOPAY" if ch == "autopay" else "UPI"
        return f"{tag}/{ref}/{who}/{e['vpa'] or ''}".rstrip("/")
    if ch == "neft":
        return f"NEFT {'CR' if e['direction'] == 'CREDIT' else 'DR'}-{ref}-{who}"
    if ch == "imps":
        return f"IMPS/{ref}/{who}"
    if ch == "atm":
        return f"ATM WDL {who}"
    if ch == "debit_card":
        card = view_inst.get(e["via_instrument_id"] or "", {}).get("last4") or ""
        return f"POS {card} {who}"
    if ch == "nach":
        return f"NACH DR {who}"
    if ch == "netbanking":
        return f"NETBANKING/{ref}/{who}"
    return who


def build_statements(ledger: dict) -> tuple[list[dict], dict[str, str]]:
    """Returns (index rows, {relative path: CSV text})."""
    inst_by_id = {i["id"]: i for i in ledger["instruments"]}
    start = date.fromisoformat(ledger["start_date"])
    index, files = [], {}
    for inst in ledger["instruments"]:
        if not has_statements(inst):
            continue
        owed = inst["type"] in LIABILITY_TYPES
        style = DATE_STYLE[inst["issuer"]]
        entries = [e for e in ledger["transactions"] if e["instrument_id"] == inst["id"]]
        balance = inst["opening_balance_paise"]
        for first, last in months(start, ledger["days"]):
            lines = [e for e in entries if first <= parse_iso(e["at"]).date() <= last]
            opening = balance
            debits = sum(e["amount_paise"] for e in lines if e["direction"] == "DEBIT")
            credits = sum(e["amount_paise"] for e in lines if e["direction"] == "CREDIT")
            buf = io.StringIO()
            w = csv.writer(buf, lineterminator="\n")
            w.writerow(HEADER)
            w.writerow((format_date(first, style), "OPENING BALANCE", "", "", "", _signed(opening)))
            for e in lines:
                amt = format_amount(e["amount_paise"], "2dp")
                w.writerow((format_date(parse_iso(e["at"]).date(), style), narration(e, inst, inst_by_id),
                            e["ref_no"] or "", amt if e["direction"] == "DEBIT" else "",
                            amt if e["direction"] == "CREDIT" else "", _signed(e["balance_after_paise"])))
                balance = e["balance_after_paise"]
            w.writerow((format_date(last, style), "CLOSING BALANCE", "", "", "", _signed(balance)))
            month = first.isoformat()[:7]
            path = f"statements/{inst['id']}/{month}.csv"
            files[path] = buf.getvalue()
            index.append({
                "id": f"{inst['id']}-{month}",
                "instrument_id": inst["id"],
                "type": inst["type"],
                "issuer_name": inst["issuer_name"],
                "last4": inst["last4"],
                "period_start": first.isoformat(),
                "period_end": last.isoformat(),
                "file": path,
                "date_style": style,
                "balance_semantics": "owed" if owed else "held",
                "opening_balance_paise": opening,
                "total_debits_paise": debits,
                "total_credits_paise": credits,
                "closing_balance_paise": balance,
                "cycle_ids": [c["id"] for c in ledger["cycles"]
                              if c["instrument_id"] == inst["id"] and first.isoformat() <= c["statement_date"] <= last.isoformat()],
                "ledger_ids": [e["id"] for e in lines],
            })
    return index, files
