"""Run the 40-question tool-calling mini-eval on a live llama-server."""

from __future__ import annotations

from concurrent.futures import ThreadPoolExecutor

from evals.spikes import tool_eval
from evals.spikes.server import LlamaClient

MAX_TOKENS = 160


def ask_one(client: LlamaClient, item: dict, mode: str, schema: dict, personas: dict) -> dict:
    persona = personas[item["persona"]]
    msgs = tool_eval.build_messages(item, persona, mode, schema)
    kwargs = {"max_tokens": MAX_TOKENS}
    if mode == "native":
        kwargs["tools"] = tool_eval.native_tools(schema, persona)
    else:
        kwargs["json_schema"] = tool_eval.json_mode_schema(schema, persona)
    try:
        resp = client.chat(msgs, **kwargs)
    except Exception as e:  # noqa: BLE001
        return {"id": item["id"], "mode": mode, "tool": None, "args": None, "via": "error", "error": str(e)[:300],
                "schema_errors": ["request failed"]}
    parsed = tool_eval.parse_reply(resp, mode)
    return {
        "id": item["id"], "mode": mode, **parsed,
        "schema_errors": tool_eval.call_errors(schema, persona, parsed["tool"], parsed["args"]),
        "content": resp["content"][:400],
        "finish_reason": resp["finish_reason"],
        "reasoning_chars": len(resp["reasoning"]),
        "prompt_tokens": resp["prompt_tokens"], "completion_tokens": resp["completion_tokens"],
        "prompt_ms": resp["prompt_ms"], "predicted_ms": resp["predicted_ms"], "wall_ms": resp["wall_ms"],
    }


def run(client: LlamaClient, items: list[dict], mode: str, workers: int = 4) -> list[dict]:
    schema = tool_eval.tools_schema()
    personas = {p: tool_eval.Persona(tool_eval.load_ledger(p)) for p in {i["persona"] for i in items}}
    with ThreadPoolExecutor(max_workers=workers) as ex:
        return list(ex.map(lambda i: ask_one(client, i, mode, schema, personas), items))
