"""The investor (#294): money that leaves without being spent.

Two cases the app must not count as spending: moves to the holder's own account at a bank Valo doesn't
read (no credit leg ever arrives), printed the ways banks print the holder's name or by a UPI ID alone,
and money put into funds. This checks the fixture itself; the Kotlin golden tests hold the app's ledger
and totals to it.
"""

from __future__ import annotations

import re

from evals.generator.personas_v1 import PERSONAS_V1
from evals.generator.world import ISSUERS
from evals.tests.test_ledger import own_elsewhere

INVESTOR = PERSONAS_V1["investor"]
HOLDER = INVESTOR["holder"]


def _by_txn(messages: list[dict]) -> dict[str, list[dict]]:
    out: dict[str, list[dict]] = {}
    for m in messages:
        for tid in m["ledger_ids"]:
            out.setdefault(tid, []).append(m)
    return out


def _name_words(text: str) -> set[str]:
    return set(re.findall(r"[a-z]+", text.lower())) - {"mr"}


def test_the_own_account_elsewhere_sends_nothing(v1_ledgers, v1_messages):
    L = v1_ledgers["investor"]
    elsewhere = INVESTOR["own_elsewhere"]["bank"]
    assert elsewhere not in {i["issuer"] for i in L["instruments"]}
    assert not any(ISSUERS[elsewhere]["code"] in m["sender"] for m in v1_messages["investor"])


def test_one_move_a_month_to_the_own_account_elsewhere_printed_many_ways(v1_ledgers, v1_messages):
    L, by_txn = v1_ledgers["investor"], _by_txn(v1_messages["investor"])
    moves = [e for e in L["transactions"] if own_elsewhere(e)]
    assert [e["at"][5:7] for e in moves] == [f"{m:02d}" for m in range(1, 13)]
    holder = _name_words(HOLDER)
    printed = set()
    for e in moves:
        texts = [m["text"] for m in by_txn.get(e["id"], [])]
        assert texts, e["id"]
        if e["channel"] == "imps":
            name = e["merchant"].upper()
            assert all(name in t for t in texts), e["id"]
            printed.add(name)
            # every word is the holder's, whole or as an initial, or a middle initial the name lacks
            assert all(any(h.startswith(w) for h in holder) or len(w) == 1 for w in _name_words(name)), name
        else:
            assert all(INVESTOR["own_elsewhere"]["vpa"] in t or e["merchant"] in t for t in texts), e["id"]
    assert len(printed) >= 4  # a title, reversed order, an initial, a middle initial


def test_a_upi_id_alone_comes_after_a_month_that_printed_it_with_the_name(v1_ledgers, v1_messages):
    L, by_txn = v1_ledgers["investor"], _by_txn(v1_messages["investor"])
    vpa = INVESTOR["own_elsewhere"]["vpa"]
    upi = [e for e in L["transactions"] if own_elsewhere(e) and e["channel"] == "upi"]
    with_name = [e for e in upi if e["notify"]]
    alone = [e for e in upi if not e["notify"]]
    assert with_name and alone and with_name[0]["at"] < alone[0]["at"]
    for e in with_name:
        texts = [m["text"] for m in by_txn[e["id"]]]
        assert any(vpa in t for t in texts) and any(e["merchant"] in t for t in texts), e["id"]
    for e in alone:
        texts = [m["text"] for m in by_txn[e["id"]]]
        assert texts and all(vpa in t and "Iyer" not in t and "IYER" not in t for t in texts), e["id"]


def test_the_name_is_learned_from_a_pair_between_two_read_accounts(v1_ledgers, v1_messages):
    L, by_txn = v1_ledgers["investor"], _by_txn(v1_messages["investor"])
    pairs = [e for e in L["transactions"] if e["kind"] == "INTERNAL_TRANSFER" and e["links"]]
    assert pairs
    for e in pairs:
        assert any(HOLDER.upper() in m["text"] for m in by_txn.get(e["id"], [])), e["id"]


def test_money_into_funds_is_read_from_the_payee(v1_ledgers, v1_messages):
    L, by_txn = v1_ledgers["investor"], _by_txn(v1_messages["investor"])
    invested = [e for e in L["transactions"] if e["kind"] == "INVESTMENT"]
    assert {e["direction"] for e in invested} == {"DEBIT", "CREDIT"}
    assert {e["channel"] for e in invested if e["direction"] == "DEBIT"} == {"autopay", "netbanking", "upi"}
    for e in invested:
        assert e["category"] is None, e["id"]
        for m in by_txn.get(e["id"], []):
            assert re.search(r"(?i)mutual fund|\bmf\b", m["text"]), m["text"]
            assert m["truth"]["kind"] == "INVESTMENT"
    dividends = [e for e in L["transactions"] if e["kind"] == "INCOME" and "Dividend" in (e["merchant"] or "")]
    assert len(dividends) == 1


def test_not_spent_is_neither_spending_nor_money_out(v1_ledgers, v1_totals):
    L, T = v1_ledgers["investor"], v1_totals["investor"]
    for month in T["months"]:
        key = month["month"]
        rows = [e for e in L["transactions"] if e["at"][:7] == key and e["direction"] == "DEBIT"]
        assert month["not_spent"]["invested_paise"] == sum(e["amount_paise"] for e in rows if e["kind"] == "INVESTMENT")
        assert month["not_spent"]["moved_out_paise"] == sum(e["amount_paise"] for e in rows if own_elsewhere(e))
        assert month["not_spent"]["invested_paise"] > 0 and month["not_spent"]["moved_out_paise"] > 0
        assert None not in month["spent"]["by_category"], key  # fund debits have no category and never count
    assert T["year"]["not_spent"]["invested_paise"] == sum(m["not_spent"]["invested_paise"] for m in T["months"])
    assert not any("not_spent" in v1_totals[p]["year"] for p in v1_totals if p != "investor")
