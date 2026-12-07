from __future__ import annotations

from collections import Counter

from evals.generator.catalogue import TRUTH_FIELDS
from evals.tests.helpers import check_truth


def test_split_sizes(extraction_items):
    assert len(extraction_items) == 300
    assert Counter(i["split"] for i in extraction_items) == {"seen": 200, "heldout": 100}
    assert len({i["id"] for i in extraction_items}) == 300


def test_splits_use_the_right_formats(extraction_items, catalogue):
    seen = {f.id for f in catalogue.select(split="seen")}
    heldout = {f.id for f in catalogue.select(split="heldout")}
    used = {"seen": set(), "heldout": set()}
    for i in extraction_items:
        used[i["split"]].add(i["format_id"])
    assert used["seen"] == seen
    assert used["heldout"] == heldout
    assert not (seen & heldout)


def test_noise_share(extraction_items, catalogue):
    noise = {f.id for f in catalogue.select(noise=True)}
    for split, n in (("seen", 40), ("heldout", 20)):
        assert sum(1 for i in extraction_items if i["split"] == split and i["format_id"] in noise) == n


def test_items_match_ground_truth(extraction_items, views, catalogue):
    kinds = Counter()
    for i in extraction_items:
        assert list(i["truth"]) == list(TRUTH_FIELDS)
        check_truth(i, catalogue.by_id(i["format_id"]), views[i["persona"]])
        kinds[i["truth"]["is_txn"]] += 1
    assert kinds[True] > 150 and kinds[False] > 60


def test_seen_items_come_from_fixtures(extraction_items, messages):
    by_id = {m["id"]: m for ms in messages.values() for m in ms}
    for i in extraction_items:
        if i["split"] == "seen":
            src = by_id[i["source_message_id"]]
            assert (src["text"], src["truth"]) == (i["text"], i["truth"])
        else:
            assert i["source_message_id"] is None


def test_fewshot_pool_is_disjoint(fewshot_items, extraction_items, catalogue):
    seen_fin = {f.id for f in catalogue.select(split="seen", noise=False)}
    assert Counter(f["format_id"] for f in fewshot_items) == {fid: 3 for fid in seen_fin}
    eval_sources = {i["source_message_id"] for i in extraction_items}
    eval_texts = {i["text"] for i in extraction_items}
    for f in fewshot_items:
        assert f["source_message_id"] not in eval_sources
        assert f["text"] not in eval_texts
