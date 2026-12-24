"""Generator v1 inboxes: 20+ formats with exact ground truth, duplicates, gaps and
statement-generated messages, without touching the reserved held-out formats."""

from __future__ import annotations

from collections import Counter, defaultdict

from evals.generator.messages_v1 import PROMOTED_HELDOUT, reserved_formats, v1_formats
from evals.generator.statements import has_statements
from evals.generator.views import capture_sources
from evals.tests import test_messages as v0
from evals.tests.helpers import FIXTURES_V1, V1_PERSONAS, real_names_in


def test_same_checks_as_v0(v1_messages, v1_ledgers, v1_views, catalogue):
    """Well-formed records, ground truth matching text and ledger for every
    message, related ids resolve, noise for every persona, SMS+notification
    duplicates, fictional senders and links."""
    v0.test_message_records_are_well_formed(v1_messages, v1_ledgers)
    v0.test_every_message_matches_its_ground_truth(v1_messages, v1_views, catalogue)
    v0.test_related_ids_resolve(v1_messages, v1_ledgers)
    v0.test_noise_present_for_every_persona(v1_messages)
    v0.test_duplicates_across_sources(v1_messages)
    v0.test_senders_are_fictional(v1_messages)
    v0.test_links_and_urls_are_fictional(v1_messages)


def test_twenty_plus_formats_and_all_v1_formats_used(v1_messages, v1_manifest, catalogue):
    used = Counter(m["format_id"] for p in V1_PERSONAS for m in v1_messages[p])
    v1 = {f.id for f in v1_formats(catalogue)}
    assert set(used) == v1 == set(v1_manifest["formats"])
    financial = {fid for fid in used if not catalogue.by_id(fid).is_noise}
    assert len(financial) >= 20
    assert len(financial) == 10 + len(PROMOTED_HELDOUT) + len(catalogue.select(split="v1"))


def test_reserved_formats_never_appear_in_any_fixture(v1_messages, messages, catalogue, v1_manifest):
    """Layout variants of seen formats and held-out noise stay unseen by every
    fixture, so models trained on fixtures can still be tested on new layouts."""
    reserved = {f.id for f in reserved_formats(catalogue)}
    assert reserved == set(v1_manifest["reserved_formats"])
    assert len([f for f in reserved if not catalogue.by_id(f).is_noise]) >= 10
    assert all(catalogue.by_id(f).split == "heldout" for f in reserved)
    assert {"otp", "promo", "scam"} <= {catalogue.by_id(f).category for f in reserved}
    for inbox in (v1_messages, messages):
        assert not reserved & {m["format_id"] for m in sum(inbox.values(), [])}


def test_duplicates_share_the_reference(v1_messages, v1_views):
    for p in V1_PERSONAS:
        by_txn = defaultdict(list)
        for m in v1_messages[p]:
            for tid in m["ledger_ids"]:
                by_txn[tid].append(m)
        dup_with_ref = 0
        for tid, ms in by_txn.items():
            if len(ms) < 2:
                continue
            assert {m["channel"] for m in ms} == {"sms", "notification"}, tid
            e = v1_views[p].txns[tid]
            truths = [m["truth"] for m in ms]
            assert all((t["kind"], t["amount"], t["direction"]) == (e["kind"], e["amount_paise"], e["direction"]) for t in truths)
            refs = {t["ref_no"] for t in truths}
            if None not in refs:
                assert refs == {e["ref_no"]}, tid
                dup_with_ref += 1
        assert dup_with_ref >= 10, p


def test_captured_and_unexplained(v1_ledgers, v1_messages, v1_totals):
    """Every bank, card and BNPL entry is captured: on a statement, or by an SMS on a card whose
    statement the user never imports; only cash, UPI Lite and wallet entries can be gaps, and
    cash never has a message."""
    for p in V1_PERSONAS:
        L = v1_ledgers[p]
        inst = {i["id"]: i for i in L["instruments"]}
        src = capture_sources(L, v1_messages[p])
        gaps = {tid for m in v1_totals[p]["months"] for tid in m["unexplained"]["txn_ids"]}
        for e in L["transactions"]:
            t = inst[e["instrument_id"]]["type"]
            if has_statements(inst[e["instrument_id"]]):
                assert "statement" in src[e["id"]]
            elif t in ("BANK_ACCOUNT", "CREDIT_CARD", "BNPL"):
                assert "sms" in src[e["id"]], e["id"]
            if t == "CASH":
                assert src[e["id"]] == []
            is_gap = not src[e["id"]] and e["kind"] == "PURCHASE"
            assert (e["id"] in gaps) == is_gap, e["id"]
        kinds = Counter(inst[L_e["instrument_id"]]["type"] for L_e in L["transactions"] if L_e["id"] in gaps)
        assert set(kinds) <= {"CASH", "UPI_LITE", "WALLET"}


def test_statement_generated_messages(v1_ledgers, v1_messages):
    for p in V1_PERSONAS:
        L = v1_ledgers[p]
        inst = {i["id"]: i for i in L["instruments"]}
        by_cycle = defaultdict(set)
        for m in v1_messages[p]:
            if m["class"] in ("statement", "reminder"):
                assert m["truth"]["is_txn"] is False and m["ledger_ids"] == []
                (cid,) = m["related_ids"]
                by_cycle[cid].add(m["format_id"])
        for c in L["cycles"]:
            if inst[c["instrument_id"]]["type"] == "CREDIT_CARD":
                assert "card_statement_a" in by_cycle[c["id"]], c["id"]
                if c["due_date"] <= L["end_date"]:
                    assert "card_due_reminder" in by_cycle[c["id"]], c["id"]
            elif c["due_date"] <= L["end_date"]:
                assert by_cycle[c["id"]] == {"bnpl_bill_due"}, c["id"]


def test_no_real_institution_names_in_any_v1_file():
    for path in sorted(FIXTURES_V1.rglob("*")):
        if path.is_file():
            assert not real_names_in(path.read_text(encoding="utf-8")), path
