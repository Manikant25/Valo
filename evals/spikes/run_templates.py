"""Replay the persona inboxes through the template learner, with the LLM (or
an oracle) as the extractor for template misses."""

from __future__ import annotations

from evals.generator.io import read_jsonl
from evals.spikes import templates
from evals.spikes.extraction import FIXTURES, FewShotPool, expected_answer, normalise, validator_passes

PERSONAS = ("salaried", "freelancer", "student", "family")


def persona_messages() -> dict[str, list[dict]]:
    return {p: read_jsonl(FIXTURES / p / "messages.jsonl") for p in PERSONAS}


def oracle_extractor(m: dict) -> dict:
    printed = expected_answer(m)
    return {"printed": printed, "pred": normalise(printed, m["received_at"]),
            "validator_ok": validator_passes(printed, m["text"])}


def llm_extractor(client, pool: FewShotPool, cache: dict):
    from evals.spikes.run_extraction import extract_one

    def run(m: dict) -> dict | None:
        if m["id"] not in cache:
            rec = extract_one(client, m, pool, grammar=True, examples="generic")
            cache[m["id"]] = rec
        rec = cache[m["id"]]
        from evals.spikes.extraction import extract_json_object
        obj = extract_json_object(rec.get("raw") or "")
        if not isinstance(obj, dict):
            return None
        return {"printed": obj, "pred": rec["pred"], "validator_ok": rec["validator_ok"]}
    return run


def run_all(extractor, verify: str) -> dict:
    out = {}
    all_rows, all_tpls = [], []
    for p, msgs in persona_messages().items():
        res = templates.simulate(msgs, extractor, verify=verify)
        out[p] = templates.summarise(res["rows"], res["templates"])
        all_rows += res["rows"]
        all_tpls += res["templates"]
    out["total"] = templates.summarise(all_rows, all_tpls)
    out["total"].pop("by_format")
    out["total"]["by_format"] = templates.summarise(all_rows, all_tpls)["by_format"]
    out["example_templates"] = [{"sender": t.sender, "pattern": t.pattern, "slots": list(t.slots),
                                 "direction": t.direction, "hits": t.hits} for t in all_tpls[:6]]
    return out
