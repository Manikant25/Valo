"""Monthly statement CSVs: parse them as an importer would and check they balance
and agree with the ledger."""

from __future__ import annotations

import csv
from datetime import date

from evals.generator.dates import format_date
from evals.generator.statements import HEADER
from evals.tests.helpers import FIXTURES_V1, PERSONAS


def paise(cell: str) -> int:
    """'1234.50' / '-12.00' -> integer paise, without floats."""
    neg = cell.startswith("-")
    whole, frac = cell.lstrip("-").split(".")
    assert len(frac) == 2, cell
    v = int(whole) * 100 + int(frac)
    return -v if neg else v


def read_rows(persona: str, path: str) -> list[list[str]]:
    with open(FIXTURES_V1 / persona / path, encoding="utf-8", newline="") as fh:
        return list(csv.reader(fh))


def test_every_statement_balances(v1_statements):
    """opening + credits - debits = closing for accounts (debits and credits
    swap for cards and BNPL, which print the amount owed), line by line."""
    for p in PERSONAS:
        for s in v1_statements[p]:
            rows = read_rows(p, s["file"])
            assert tuple(rows[0]) == HEADER, s["id"]
            assert rows[1][1] == "OPENING BALANCE" and rows[-1][1] == "CLOSING BALANCE", s["id"]
            owed = s["balance_semantics"] == "owed"
            bal = paise(rows[1][5])
            debits = credits = 0
            for r in rows[2:-1]:
                d, c = (paise(r[3]) if r[3] else 0), (paise(r[4]) if r[4] else 0)
                assert (d > 0) != (c > 0), (s["id"], r)
                debits += d
                credits += c
                bal += (d - c) if owed else (c - d)
                assert paise(r[5]) == bal, (s["id"], r)
            closing = paise(rows[-1][5])
            assert closing == bal
            if owed:
                assert paise(rows[1][5]) + debits - credits == closing
            else:
                assert paise(rows[1][5]) + credits - debits == closing
            assert (paise(rows[1][5]), debits, credits, closing) == (
                s["opening_balance_paise"], s["total_debits_paise"], s["total_credits_paise"], s["closing_balance_paise"]), s["id"]
            assert len(rows) - 3 == len(s["ledger_ids"]), s["id"]


def test_statements_match_the_ledger(v1_statements, v1_ledgers):
    for p in PERSONAS:
        L = v1_ledgers[p]
        txns = {e["id"]: e for e in L["transactions"]}
        inst = {i["id"]: i for i in L["instruments"]}
        by_inst: dict[str, list[dict]] = {}
        for s in v1_statements[p]:
            by_inst.setdefault(s["instrument_id"], []).append(s)
            rows = read_rows(p, s["file"])
            first, last = date.fromisoformat(s["period_start"]), date.fromisoformat(s["period_end"])
            assert rows[1][0] == format_date(first, s["date_style"]) and rows[-1][0] == format_date(last, s["date_style"])
            for r, tid in zip(rows[2:-1], s["ledger_ids"]):
                e = txns[tid]
                assert e["instrument_id"] == s["instrument_id"]
                assert r[0] == format_date(date.fromisoformat(e["at"][:10]), s["date_style"])
                assert first.isoformat() <= e["at"][:10] <= last.isoformat()
                assert r[2] == (e["ref_no"] or "")
                assert paise(r[3] or r[4]) == e["amount_paise"]
                assert (r[3] != "") == (e["direction"] == "DEBIT")
                assert paise(r[5]) == e["balance_after_paise"]
            for cid in s["cycle_ids"]:
                assert any(c["id"] == cid and first.isoformat() <= c["statement_date"] <= last.isoformat() for c in L["cycles"])
        # 12 consecutive months per instrument, chained, covering every entry once
        for iid, ss in by_inst.items():
            assert [s["period_start"][:7] for s in ss] == [f"2026-{m:02d}" for m in range(1, 13)]
            assert ss[0]["opening_balance_paise"] == inst[iid]["opening_balance_paise"]
            assert ss[-1]["closing_balance_paise"] == inst[iid]["closing_balance_paise"]
            for a, b in zip(ss, ss[1:]):
                assert a["closing_balance_paise"] == b["opening_balance_paise"]
            listed = [tid for s in ss for tid in s["ledger_ids"]]
            assert listed == [e["id"] for e in L["transactions"] if e["instrument_id"] == iid]
        wanted = {i["id"] for i in L["instruments"] if i["type"] in ("BANK_ACCOUNT", "CREDIT_CARD", "BNPL")}
        assert set(by_inst) == wanted, p
