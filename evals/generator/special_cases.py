"""The special cases the ledger must handle (PROJECT.md §6 Rules, PLAN S2) and
how often each occurs in a generated persona.

`applicable` says which cases a persona can have, from its instruments and
habits (a student with no credit card has no card bill payments; only a
persona with a loan has NACH EMIs; only a persona that pays part of a card
bill pays card interest). Tests require every applicable case to occur.
"""

from __future__ import annotations

from collections import Counter

SPECIAL_CASES = {
    "internal_transfer": "money between two of the user's own accounts, both legs linked (TRANSFER_PAIR, same ref)",
    "card_bill_payment": "credit card bill paid from a bank account, linked to the card cycle it pays (PAYS_CYCLE)",
    "bnpl_bill_payment": "BNPL bill paid from a bank account, linked to the BNPL cycle",
    "partial_bill_payment": "a card cycle paid less than the total due by the due date",
    "upi_lite_topup": "bank -> UPI Lite top-up, both legs linked",
    "wallet_topup": "bank -> wallet top-up, both legs linked",
    "atm_withdrawal": "bank -> cash at an ATM, both legs linked",
    "failed_debit": "UPI payment failed after the debit",
    "reversal": "reversal of a failed debit (REVERSAL_OF, same ref and amount)",
    "refund_full": "refund of a whole purchase (REFUND_OF)",
    "refund_partial": "refund of part of a purchase (REFUND_OF)",
    "emi_nach": "loan EMI collected over NACH",
    "emi_card": "card EMI installment billed to a credit card",
    "fee_bank": "bank charge (SMS alerts)",
    "fee_card": "credit card annual fee",
    "interest_bank": "savings interest credited",
    "interest_card": "card finance charges on an unpaid balance",
    "autopay_debit": "debit under an AutoPay or NACH mandate",
    "mandate_registered": "mandate registration message",
    "mandate_predebit_notice": "pre-debit notice before an AutoPay debit",
    "upi_on_credit_card": "UPI payment from a RuPay credit card",
    "duplicate_sms_and_notification": "one transaction reported by both an SMS and an app notification (same ref)",
    "statement_message": "statement-generated message: card statement, due reminder or BNPL bill",
    "statement_only": "bank, card or BNPL entry that no SMS or notification reported (only on the statement)",
    "unexplained_cash": "cash spend with no message",
    "unexplained_upi_lite": "UPI Lite spend with no message",
    "unexplained_wallet": "wallet spend with no message",
    "collect_request": "UPI collect request before a payment (not a transaction)",
    "balance_info": "balance enquiry message (not a transaction)",
    "otp": "OTP (noise)",
    "promo": "promotion (noise)",
    "scam": "scam (noise)",
    "fx_card_spend": "card spend abroad in a foreign currency, billed in rupees at the day's rate",
    "fx_markup": "cross-currency markup charged on a foreign card spend",
    "own_account_elsewhere": "money moved to the user's own account at a bank Valo doesn't read (no credit leg)",
    "own_account_by_upi_id": "such a move that prints only a UPI ID, one printed earlier with the user's name",
    "investment": "money put into a fund (SIP, lump sum): INVESTMENT, never spending",
    "investment_redemption": "money paid back out of a fund: INVESTMENT credit, not income",
    "dividend": "a fund's dividend: income",
}


def counts(ledger: dict, messages: list[dict], sources: dict[str, list[str]]) -> dict[str, int]:
    inst = {i["id"]: i for i in ledger["instruments"]}
    txns = {e["id"]: e for e in ledger["transactions"]}
    typ = lambda e: inst[e["instrument_id"]]["type"]  # noqa: E731
    c: Counter = Counter()
    for e in ledger["transactions"]:
        k, credit = e["kind"], e["direction"] == "CREDIT"
        if k == "INTERNAL_TRANSFER" and credit:
            c["internal_transfer"] += 1
        elif k == "CARD_BILL_PAYMENT" and credit:
            c["card_bill_payment" if typ(e) == "CREDIT_CARD" else "bnpl_bill_payment"] += 1
        elif k == "TOPUP" and credit:
            c["upi_lite_topup" if typ(e) == "UPI_LITE" else "wallet_topup"] += 1
        elif k == "ATM_WITHDRAWAL" and credit:
            c["atm_withdrawal"] += 1
        elif k == "FAILED":
            c["failed_debit"] += 1
        elif k == "REVERSAL":
            c["reversal"] += 1
        elif k == "REFUND":
            orig = txns[e["links"][0]["to"]]
            c["refund_full" if e["amount_paise"] == orig["amount_paise"] else "refund_partial"] += 1
        elif k == "EMI":
            c["emi_nach" if e["channel"] == "nach" else "emi_card"] += 1
        elif k == "FEE" and e.get("fx_markup_of"):
            c["fx_markup"] += 1
        elif k == "FEE":
            c["fee_card" if typ(e) == "CREDIT_CARD" else "fee_bank"] += 1
        elif k == "INTEREST":
            c["interest_card" if typ(e) == "CREDIT_CARD" else "interest_bank"] += 1
        if k == "INTERNAL_TRANSFER" and not credit and not any(lk["type"] == "TRANSFER_PAIR" for lk in e["links"]):
            c["own_account_elsewhere"] += 1
            if e.get("notify") is False:
                c["own_account_by_upi_id"] += 1
        elif k == "INVESTMENT":
            c["investment_redemption" if credit else "investment"] += 1
        elif k == "INCOME" and e["merchant"] and "dividend" in e["merchant"].lower():
            c["dividend"] += 1
        if e.get("fx"):
            c["fx_card_spend"] += 1
        if e["mandate_id"]:
            c["autopay_debit"] += 1
        if typ(e) == "CREDIT_CARD" and e["channel"] == "upi" and e["kind"] == "PURCHASE":
            c["upi_on_credit_card"] += 1
        src = sources[e["id"]]
        if "sms" in src and "notification" in src:
            c["duplicate_sms_and_notification"] += 1
        if src == ["statement"]:
            c["statement_only"] += 1
        if not src and e["kind"] == "PURCHASE":
            c[{"CASH": "unexplained_cash", "UPI_LITE": "unexplained_upi_lite", "WALLET": "unexplained_wallet"}[typ(e)]] += 1
    for cyc in ledger["cycles"]:
        due_in_window = cyc["due_date"] <= ledger["end_date"]
        if due_in_window and cyc["paid_paise"] < cyc["total_due_paise"] and inst[cyc["instrument_id"]]["type"] == "CREDIT_CARD":
            c["partial_bill_payment"] += 1
    for m in messages:
        fid, cls = m["format_id"], m["class"]
        if cls in ("statement", "reminder"):
            c["statement_message"] += 1
        elif fid == "mandate_created":
            c["mandate_registered"] += 1
        elif fid == "mandate_predebit_a":
            c["mandate_predebit_notice"] += 1
        elif cls == "collect_request":
            c["collect_request"] += 1
        elif cls == "balance_info":
            c["balance_info"] += 1
        elif cls in ("otp", "promo", "scam"):
            c[cls] += 1
    return {k: c.get(k, 0) for k in SPECIAL_CASES}


def applicable(persona: dict) -> set[str]:
    """Cases a persona config can produce, from its instruments and habits."""
    types = Counter(i["type"] for i in persona["instruments"])
    cards = [i for i in persona["instruments"] if i["type"] == "CREDIT_CARD"]
    out = {"failed_debit", "reversal", "refund_full", "refund_partial", "fee_bank", "interest_bank", "autopay_debit",
           "mandate_registered", "mandate_predebit_notice", "duplicate_sms_and_notification", "statement_only",
           "collect_request", "balance_info", "otp", "promo", "scam"}
    if types["BANK_ACCOUNT"] >= 2:
        out.add("internal_transfer")
    if cards:
        out |= {"card_bill_payment", "emi_card", "fee_card", "statement_message"}
    if any(i.get("rupay") for i in cards):
        out.add("upi_on_credit_card")
    if any(i["pay"]["rule"] != "full" for i in cards):
        out |= {"partial_bill_payment", "interest_card"}
    if types["BNPL"]:
        out |= {"bnpl_bill_payment", "statement_message"}
    if types["UPI_LITE"]:
        out |= {"upi_lite_topup", "unexplained_upi_lite"}
    if types["WALLET"]:
        out |= {"wallet_topup", "unexplained_wallet"}
    if types["CASH"]:
        out |= {"atm_withdrawal", "unexplained_cash"}
    if any(m.get("kind") == "EMI" and m.get("channel") == "nach" for m in persona.get("mandates", [])):
        out.add("emi_nach")
    if persona.get("trips") or persona.get("fx_subscriptions"):
        out.add("fx_card_spend")
        if persona["fx"].get("markup"):
            out.add("fx_markup")
    if persona.get("own_elsewhere"):
        out.add("own_account_elsewhere")
        if any(t["print"] == "upi_id" for t in persona["own_elsewhere"]["transfers"]):
            out.add("own_account_by_upi_id")
    invest = [r for r in persona.get("mandates", []) + persona.get("fixed", []) + persona.get("events", [])
              if r.get("kind") == "INVESTMENT"]
    if any(r.get("direction", "DEBIT") == "DEBIT" for r in invest):
        out.add("investment")
    if any(r.get("direction") == "CREDIT" for r in invest):
        out.add("investment_redemption")
    if any(r.get("kind") == "INCOME" and "dividend" in r["party"] for r in persona.get("events", [])):
        out.add("dividend")
    assert out <= set(SPECIAL_CASES)
    return out

