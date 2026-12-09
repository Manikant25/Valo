from __future__ import annotations

import re
from collections import Counter
from datetime import datetime, timedelta

from evals.generator.world import ISSUERS
from evals.tests.helpers import PERSONAS, check_truth, real_names_in

MESSAGE_KEYS = ["id", "persona", "received_at", "channel", "sender", "format_id", "class", "text",
                "ledger_ids", "related_ids", "truth"]
APP_NAMES = {i["name"] for i in ISSUERS.values()}


def test_message_records_are_well_formed(messages, ledgers):
    for p in PERSONAS:
        msgs = messages[p]
        assert len({m["id"] for m in msgs}) == len(msgs)
        times = [m["received_at"] for m in msgs]
        assert times == sorted(times)
        start = datetime.fromisoformat(ledgers[p]["start_date"] + "T00:00:00+05:30")
        end = start + timedelta(days=ledgers[p]["days"] + 1)
        for m in msgs:
            assert list(m) == MESSAGE_KEYS
            assert m["persona"] == p
            assert start - timedelta(hours=1) <= datetime.fromisoformat(m["received_at"]) < end


def test_every_message_matches_its_ground_truth(messages, views, catalogue):
    for p in PERSONAS:
        for m in messages[p]:
            fmt = catalogue.by_id(m["format_id"])
            assert fmt.channel == m["channel"]
            check_truth(m, fmt, views[p])


def test_related_ids_resolve(messages, ledgers):
    for p in PERSONAS:
        L = ledgers[p]
        known = {e["id"] for e in L["transactions"]} | {c["id"] for c in L["cycles"]} | {x["id"] for x in L["mandates"]}
        for m in messages[p]:
            assert set(m["related_ids"]) <= known, m["id"]


def test_fixtures_use_seen_formats_only_and_all_of_them(messages, catalogue):
    used = Counter(m["format_id"] for p in PERSONAS for m in messages[p])
    seen = {f.id for f in catalogue.select(split="seen")}
    assert set(used) == seen
    assert len(catalogue.select(split="seen", noise=False)) == 10


def test_noise_present_for_every_persona(messages):
    for p in PERSONAS:
        classes = Counter(m["class"] for m in messages[p])
        assert classes["otp"] and classes["promo"] and classes["scam"], (p, classes)
        assert classes["transaction"] > 100


def test_duplicates_across_sources(messages):
    """Some payments show up both as a bank/card SMS and as an app notification."""
    for p in PERSONAS:
        per_txn = Counter(i for m in messages[p] for i in m["ledger_ids"])
        assert max(per_txn.values()) == 2, p
        assert sum(1 for c in per_txn.values() if c == 2) >= 5, p


def test_senders_are_fictional(messages):
    for p in PERSONAS:
        for m in messages[p]:
            s = m["sender"]
            if m["channel"] == "notification":
                assert s in APP_NAMES, s
            elif m["class"] == "scam":
                assert re.fullmatch(r"\+9155\d{8}", s), s
            else:
                assert re.fullmatch(r"[A-Z]{2}-[A-Z]{6}(-[TSP])?", s), s
                assert s.split("-")[1] in {i["code"] for i in ISSUERS.values()}, s
            assert not real_names_in(s) and not real_names_in(m["text"]), m["text"]


def test_links_and_urls_are_fictional(messages):
    for p in PERSONAS:
        for m in messages[p]:
            for url in re.findall(r"https?://\S+", m["text"]):
                host = url.split("/")[2]
                assert host.endswith(".example"), url
