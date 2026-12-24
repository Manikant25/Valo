from __future__ import annotations

import json
import random
import re

from evals.generator.catalogue import CATALOGUE_PATH, validate
from evals.generator.render import candidates, render_any
from evals.generator.world import ISSUERS, MERCHANTS, PEOPLE
from evals.tests.helpers import PERSONAS, check_truth, real_names_in


def test_catalogue_is_valid():
    raw = json.loads(CATALOGUE_PATH.read_text(encoding="utf-8"))
    assert validate(raw) == []


def test_at_least_30_financial_formats(catalogue):
    financial = catalogue.select(noise=False)
    assert len(financial) >= 30
    assert len({f.id for f in catalogue.formats}) == len(catalogue.formats)


def test_exactly_ten_seen_financial_formats(catalogue):
    seen = catalogue.select(split="seen", noise=False)
    assert len(seen) == 10
    assert len(catalogue.select(split="heldout", noise=False)) >= 20


def test_catalogue_covers_every_kind_of_sender(catalogue):
    cats = {f.category for f in catalogue.select(noise=False)}
    assert {"bank", "card", "upi_app", "upi_lite", "wallet", "bnpl", "failed_reversal", "statement", "mandate"} <= cats
    assert {f.channel for f in catalogue.formats} == {"sms", "notification"}
    assert {f.category for f in catalogue.select(noise=True)} == {"otp", "promo", "scam"}
    for split in ("seen", "heldout"):
        assert {f.category for f in catalogue.select(split=split, noise=True)} == {"otp", "promo", "scam"}


def test_templates_hold_structure_only(catalogue):
    """Every value is a placeholder: no literal numbers, links, VPAs or names."""
    fictional = {i["name"] for i in ISSUERS.values()} | {m["name"] for m in MERCHANTS.values()} | {p["name"] for p in PEOPLE.values()}
    for f in catalogue.formats:
        assert not re.search(r"\d{3,}", f.template), f.id
        assert "http" not in f.template and "@" not in f.template and ".example" not in f.template, f.id
        assert not real_names_in(f.template), f.id
        for name in fictional:
            assert name not in f.template, (f.id, name)
        if f.is_txn:
            assert "amount" in f.fields, f.id


def test_no_real_institution_names_anywhere_in_catalogue():
    assert not real_names_in(CATALOGUE_PATH.read_text(encoding="utf-8"))


def test_world_is_fictional():
    for i in ISSUERS.values():
        assert not real_names_in(i["name"]) and not real_names_in(i["code"])
        assert i["helpline"].startswith("1800-555-")
        assert i["web"].endswith(".example")
    for m in list(MERCHANTS.values()) + list(PEOPLE.values()):
        assert not real_names_in(m["name"]), m["name"]


def test_every_format_renders_from_the_fixture_ledgers(catalogue, views, v1_views):
    """The generator can render ANY catalogue format, with consistent ground truth: from the v0
    ledgers, or from the v1 ones for a format only v1 renders (the traveller's foreign spends)."""
    rng = random.Random(7)
    for f in catalogue.formats:
        ledgers = v1_views if f.split == "v1" else views
        pool = [(p, s) for p in ledgers for s in candidates(f, ledgers[p])]
        assert pool, f"{f.id} has nothing to render from"
        for p, subject in rng.sample(pool, min(8, len(pool))):
            msg = render_any(f, ledgers[p], rng, subject)
            assert msg["format_id"] == f.id and msg["channel"] == f.channel
            assert "{" not in msg["text"] and "[[" not in msg["text"], msg["text"]
            check_truth(msg, f, ledgers[p])
