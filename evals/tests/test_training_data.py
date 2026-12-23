"""The LoRA training data build (#42): leaks dropped before tools-cli runs, splits, the prompt
pieces the app builds, answer filters, extraction labels and the merge's tensor names. No model
and no tools-cli needed; a built dataset under ~/.cache/valo-training is checked when one is there."""

from __future__ import annotations

import json
import os
from collections import Counter
from pathlib import Path

import pytest

from evals.generator.catalogue import load as load_catalogue
from evals.spikes import extraction as spike
from evals.tests.helpers import FIXTURES_V1
from evals.training import build, dedup

BUILT = Path(os.environ.get("VALO_TRAINING_DATA", Path.home() / ".cache" / "valo-training" / "data-v1"))


@pytest.fixture(scope="module")
def evals() -> list[dedup.EvalText]:
    return dedup.eval_questions()


def test_the_build_drops_leaks_before_asking_anything(evals):
    class NoCli:
        def __getattr__(self, name):
            raise AssertionError(f"tools-cli asked {name} for a leaked question")

    leaked = [{"id": "t-1", "persona": "salaried", "intent": "total", "language": "en",
               "question": "How much did I spend this month?",
               "expected": {"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}}]
    records, drops = build.build_chat(NoCli(), None, leaked, evals, log=lambda s: None)
    assert records == [] and drops == {"leak": 1}


def test_the_split_follows_the_words():
    assert build.split_of("How much did I spend?") == build.split_of("  how much did i SPEND? ")
    splits = Counter(build.split_of(f"question {i}") for i in range(2000))
    assert 0.05 < splits["valid"] / 2000 < 0.15


def test_prompt_pieces_match_the_app():
    call = {"tool": "get_owed", "args": {}}
    assert build.call_text(call) == '{"tool": "get_owed", "args": {}}'
    msg = build.tool_result_message("get_owed", {"total_owed": "₹1,200", "accounts": []})
    assert msg == ('Result of get_owed:\n{"total_owed":"₹1,200","accounts":[]}\n'
                   "Answer the question from this result, or call one more tool if you need it.")
    assert build.map_instruments({"tool": "explain_balance_change", "args": {"instrument": "a", "range": "x"}},
                                 {"a": "i-1"})["args"]["instrument"] == "i-1"


def test_answers_must_be_short_grounded_english():
    assert build.answer_problem("You spent ₹1,200 this month.", "en", True) is None
    assert build.answer_problem("You spent ₹1,200 this month.", "en", False) == "ungrounded"
    assert build.answer_problem("word " * 41, "en", True) == "long"
    assert build.answer_problem('{"tool": "get_owed"}', "en", True) == "empty_or_call"
    assert build.answer_problem("₹357 \u0916\u0930\u094d\u091a \u0939\u0941\u0906", "en", True) == "devanagari"


def test_extraction_examples_are_seen_formats_with_valid_answers():
    index = dedup.MessageIndex(dedup.eval_messages())
    rows, _ = build.build_extraction(FIXTURES_V1, 120, seed=1, index=index)
    assert len(rows) == 120
    seen = {f.id for f in load_catalogue().select(split="seen")}
    for r in rows:
        assert r["format_id"] in seen
        system, user, answer = r["messages"]
        assert system["content"] == spike.system_prompt()
        assert user["content"].startswith("Sender: ") and "\nChannel: " in user["content"]
        parsed = json.loads(answer["content"])
        assert spike.schema_errors(parsed) == [], (r["id"], parsed)
        assert not index.leak(user["content"].split("Message:\n", 1)[1], None)
    assert {r["is_txn"] for r in rows} == {True, False}


@pytest.mark.skipif(not (BUILT / "records.jsonl").is_file(), reason="no built dataset on this machine")
def test_the_built_dataset_has_no_leak_and_no_split_overlap(evals):
    records = [json.loads(line) for line in open(BUILT / "records.jsonl", encoding="utf-8")]
    index = dedup.MessageIndex(dedup.eval_messages())
    splits: dict[str, set] = {"train": set(), "valid": set()}
    for r in records:
        if r["kind"] == "chat":
            hit = dedup.question_leak(r["question"], r["call"], evals)
            assert hit is None, (r["question"], hit)
            splits[r["split"]].add(dedup.key(r["question"]))
            for m in r["messages"]:
                assert not any("\u0900" <= ch <= "\u097f" for ch in m["content"] if m["role"] == "assistant")
        else:
            text = r["messages"][1]["content"].split("Message:\n", 1)[1]
            assert not index.leak(text, None)
            splits[r["split"]].add(dedup.key(text))
    assert not splits["train"] & splits["valid"]


def test_merge_maps_mlx_lora_names_to_the_hf_checkpoint():
    from evals.training import merge_lora

    adapter = {"language_model.model.layers.3.self_attn.q_proj.lora_a": "A",
               "language_model.model.layers.3.self_attn.q_proj.lora_b": "B"}
    assert merge_lora.pairs(adapter) == {"model.language_model.layers.3.self_attn.q_proj.weight": ("A", "B")}
    with pytest.raises(ValueError):
        merge_lora.pairs({"language_model.model.layers.3.mlp.up_proj.lora_a": "A"})
    with pytest.raises(ValueError):
        merge_lora.pairs({"vision_tower.x.lora_a": "A"})
