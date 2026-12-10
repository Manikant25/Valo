"""Run the extraction prompt over the eval set on a live llama-server."""

from __future__ import annotations

from concurrent.futures import ThreadPoolExecutor

from evals.spikes.extraction import (FewShotPool, build_messages, extract_json_object, normalise, output_schema,
                                     schema_errors, validator_passes)
from evals.spikes.server import LlamaClient

MAX_TOKENS = 200


def extract_one(client: LlamaClient, item: dict, pool: FewShotPool, *, grammar: bool, examples: str) -> dict:
    msgs = build_messages(item, pool.examples(item, examples))
    try:
        resp = client.chat(msgs, json_schema=output_schema() if grammar else None, max_tokens=MAX_TOKENS)
    except Exception as e:  # noqa: BLE001 - a failed request is a failed item, not a failed run
        return {"id": item["id"], "error": str(e)[:300], "parsed_ok": False, "schema_ok": False,
                "validator_ok": False, "pred": None, "raw": None}
    raw = resp["content"]
    obj = extract_json_object(raw)
    return {
        "id": item["id"],
        "raw": raw,
        "parsed_ok": isinstance(obj, dict),
        "schema_ok": isinstance(obj, dict) and not schema_errors(obj),
        "validator_ok": validator_passes(obj, item["text"]),
        "pred": normalise(obj, item["received_at"]),
        "finish_reason": resp["finish_reason"],
        "reasoning_chars": len(resp["reasoning"]),
        "prompt_tokens": resp["prompt_tokens"],
        "completion_tokens": resp["completion_tokens"],
        "prompt_ms": resp["prompt_ms"],
        "predicted_ms": resp["predicted_ms"],
        "wall_ms": resp["wall_ms"],
    }


def run(client: LlamaClient, items: list[dict], pool: FewShotPool, *, grammar: bool, examples: str,
        workers: int = 4, progress=None) -> list[dict]:
    def job(item):
        rec = extract_one(client, item, pool, grammar=grammar, examples=examples)
        if progress:
            progress(rec)
        return rec
    with ThreadPoolExecutor(max_workers=workers) as ex:
        return list(ex.map(job, items))
