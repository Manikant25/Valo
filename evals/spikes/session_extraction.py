"""#298: does reading several messages in one model session change extraction accuracy?

On the phone, opening a session costs ~2.7 s (the system prompt read in and the session set up),
so reading N messages per session pays it once for N. But each later message then sees the earlier
ones and the model's own answers to them, which could pull values across (a merchant or reference
from the message before). This replays exactly that on llama-server: for each message, the system
prompt, the earlier messages of its session with the model's own replies, then the message.

    python -m evals.spikes.session_extraction --sizes 1,3,5,8 [--port 8931] [--limit N]

Messages go in a fixed shuffled order (a backfill mixes senders), the same for every size, cut into
sessions of N. Grammar on, no few-shot examples: as the app reads a message with no verified
same-sender examples. Results go to evals/reports/s5/extraction-sessions/ (synthetic data only).
"""

from __future__ import annotations

import argparse
import json
import random
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from evals.spikes import extraction, scoring
from evals.spikes.extraction import extract_json_object, normalise, output_schema, schema_errors, validator_passes
from evals.spikes.server import MODELS, LlamaClient, llama_server

OUT = Path(__file__).resolve().parents[1] / "reports" / "s5" / "extraction-sessions"
MAX_TOKENS = 200
ORDER_SEED = 298


def sessions(items: list[dict], size: int, seed: int = ORDER_SEED) -> list[list[dict]]:
    """The items in a fixed shuffled order, cut into sessions of `size` (the last may be shorter)."""
    order = list(items)
    random.Random(seed).shuffle(order)
    return [order[i:i + size] for i in range(0, len(order), size)]


def session_messages(system: str, earlier: list[tuple[dict, str]], item: dict) -> list[dict]:
    """What the session holds when `item` is asked: the system prompt, each earlier message with the
    model's own reply to it, then the item."""
    msgs = [{"role": "system", "content": system}]
    for prior, reply in earlier:
        msgs.append({"role": "user", "content": extraction.user_turn(prior)})
        msgs.append({"role": "assistant", "content": reply})
    msgs.append({"role": "user", "content": extraction.user_turn(item)})
    return msgs


def run_session(client: LlamaClient, system: str, items: list[dict]) -> list[dict]:
    earlier: list[tuple[dict, str]] = []
    records = []
    for position, item in enumerate(items, start=1):
        try:
            resp = client.chat(session_messages(system, earlier, item), json_schema=output_schema(),
                               max_tokens=MAX_TOKENS)
            raw = resp["content"]
        except Exception as e:  # noqa: BLE001 - a failed request is a failed item, not a failed run
            records.append({"id": item["id"], "position": position, "error": str(e)[:300], "parsed_ok": False,
                            "schema_ok": False, "validator_ok": False, "pred": None, "raw": None})
            # The phone would have lost this session on a failed turn: start the next one clean.
            earlier = []
            continue
        obj = extract_json_object(raw)
        records.append({
            "id": item["id"], "position": position, "raw": raw,
            "parsed_ok": isinstance(obj, dict),
            "schema_ok": isinstance(obj, dict) and not schema_errors(obj),
            "validator_ok": validator_passes(obj, item["text"]),
            "pred": normalise(obj, item["received_at"]),
            "prompt_tokens": resp["prompt_tokens"], "completion_tokens": resp["completion_tokens"],
            "prompt_ms": resp["prompt_ms"], "predicted_ms": resp["predicted_ms"], "wall_ms": resp["wall_ms"],
        })
        earlier.append((item, raw))
    return records


def carried_over(items_by_id: dict[str, dict], records: list[dict]) -> int:
    """Wrong fields whose value is the truth of the message before it in the same session: the
    model copied from history. Counted over merchant, ref_no, amount, account_last4 and balance."""
    count = 0
    by_session: list[list[dict]] = []
    for r in records:
        if r["position"] == 1:
            by_session.append([])
        by_session[-1].append(r)
    for session in by_session:
        for before, r in zip(session, session[1:]):
            pred = r.get("pred") or {}
            truth = items_by_id[r["id"]]["truth"]
            prev = items_by_id[before["id"]]["truth"]
            for field in ("merchant", "ref_no", "amount", "account_last4", "balance"):
                value = pred.get(field)
                if value is not None and value != truth.get(field) and value == prev.get(field):
                    count += 1
    return count


def summary(items: list[dict], records: list[dict]) -> dict:
    by_id = {r["id"]: r for r in records}
    items_by_id = {i["id"]: i for i in items}
    out = {"all": scoring.score_extraction(items, by_id)}
    for split in ("seen", "heldout"):
        sub = [i for i in items if i["split"] == split]
        out[split] = scoring.score_extraction(sub, by_id)
    out["carried_over_fields"] = carried_over(items_by_id, records)
    return out


def headline(name: str, s: dict) -> str:
    a = s["all"]
    f = a["field_accuracy_on_txns"]
    return (f"{name}: is_txn acc {a['is_txn']['accuracy']} (P {a['is_txn']['precision']} R {a['is_txn']['recall']}) "
            f"all fields {a['all_fields_exact']} amount {f['amount']} merchant {f['merchant']} ref {f['ref_no']} "
            f"balance {f['balance']} | heldout all fields {s['heldout']['all_fields_exact']} | "
            f"carried over {s['carried_over_fields']}")


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--sizes", default="1,3,5,8", help="messages per session to compare")
    p.add_argument("--model", default="gemma4-e2b", choices=sorted(MODELS))
    p.add_argument("--port", type=int, default=8931)
    p.add_argument("--parallel", type=int, default=4, help="sessions run at once (server slots)")
    p.add_argument("--limit", type=int, help="only the first N items (quick check)")
    p.add_argument("--label", default=time.strftime("%Y-%m-%d"))
    a = p.parse_args(argv)

    items = extraction.load_items()[: a.limit] if a.limit else extraction.load_items()
    system = extraction.system_prompt()
    OUT.mkdir(parents=True, exist_ok=True)
    results = {}
    with llama_server(MODELS[a.model], port=a.port, parallel=a.parallel,
                      log_path=OUT / f"llama-server-{a.label}.log") as client:
        for size in (int(s) for s in a.sizes.split(",")):
            t0 = time.monotonic()
            with ThreadPoolExecutor(max_workers=a.parallel) as ex:
                per_session = list(ex.map(lambda chunk: run_session(client, system, chunk), sessions(items, size)))
            records = [r for chunk in per_session for r in chunk]
            name = f"{a.label}-{a.model}-session{size}"
            with open(OUT / f"{name}.jsonl", "w", encoding="utf-8") as fh:
                for r in records:
                    fh.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")
            results[size] = summary(items, records)
            results[size]["wall_s"] = round(time.monotonic() - t0, 1)
            print(headline(name, results[size]), f"({results[size]['wall_s']} s)", file=sys.stderr)
    (OUT / f"{a.label}-{a.model}.summary.json").write_text(json.dumps(results, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
