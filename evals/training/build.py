"""Builds the LoRA training data for #42: chat tool calls with grounded answers, and extraction.

    ./gradlew :tools-cli:installDist
    python -m evals.generator --v1 --seed 4207 --out ~/.cache/valo-training/fixtures4207/v1
    llama-server -m gemma-4-E2B-it-Q4_K_M.gguf --port 8093 ...      # writes the answers
    python -m evals.training.build --fixtures ~/.cache/valo-training/fixtures4207 \\
        --llm-url http://127.0.0.1:8093 --questions 1200 --extraction 600 --out ~/.cache/valo-training/data

Everything is synthetic. The chat side runs on generator personas from another seed than the eval
fixtures (other ledgers, amounts and dates), through tools-cli, so each example is the prompt the
app builds (`context`: system prompt, today, snapshot, resolved terms, retrieved examples, the
question) and a call the real tools run (`call`). Its answer is the base model's reply to the real
tool result, kept only when the app's grounding check passes and it is under 40 words; so a target
call is checked by the tools and a target answer by the grounding checker, never hand-written.

Extraction examples are the generator's labelled messages in the seen formats, with the answer a
perfect model gives (the S1 spike's `expected_answer`), in the app's prompt (`ExtractionTurn`).

Every chat question and message goes through `dedup` against the eval sets. The dev split is
chosen by a hash of the text, so the same words never sit in both splits.

Writes `<out>/records.jsonl` (everything, with provenance), `<out>/{train,valid}.jsonl` (chat
messages for `mlx_lm.lora`; one sample per assistant turn) and `<out>/stats.json`.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import random
import sys
import time
import urllib.request
from collections import Counter
from pathlib import Path

from evals.generator.catalogue import load as load_catalogue
from evals.generator.io import read_jsonl
from evals.harness.tools_cli import ToolsCli
from evals.spikes import extraction as spike
from evals.training import dedup
from evals.training import questions as Q

TODAYS = ["2026-03-18", "2026-04-27", "2026-05-09", "2026-06-22", "2026-07-15", "2026-08-14", "2026-09-30",
          "2026-10-11", "2026-11-27", "2026-12-31"]
MAX_ANSWER_WORDS = 40
DEV_SHARE = 10  # percent


def split_of(text: str) -> str:
    h = int(hashlib.sha256(dedup.key(text).encode()).hexdigest(), 16)
    return "valid" if h % 100 < DEV_SHARE else "train"


def call_text(call: dict) -> str:
    """A tool call as the few-shot examples in the prompt write it (and the model replies)."""
    return json.dumps(call, ensure_ascii=False)


def tool_result_message(tool: str, result: dict, calls_left: int = 2) -> str:
    """`PromptBuilder.toolResult` for a call that ran (the result JSON as kotlinx prints it)."""
    tail = ("Answer the question from this result, or call one more tool if you need it." if calls_left > 0
            else "Answer the question now from the results you have. Don't call another tool.")
    return f"Result of {tool}:\n{json.dumps(result, ensure_ascii=False, separators=(',', ':'))}\n{tail}"


def answer_problem(answer: str, language: str, grounded: bool) -> str | None:
    """Why a base-model answer can't be a target: ungrounded, too long, a call, or not in the question's script."""
    if not answer or answer.startswith("{"):
        return "empty_or_call"
    if not grounded:
        return "ungrounded"
    if len(answer.split()) > MAX_ANSWER_WORDS:
        return "long"
    if any("\u0900" <= ch <= "\u097f" for ch in answer):
        return "devanagari"
    if language == "en" and sum(ch.isascii() for ch in answer if ch.isalpha()) < 0.95 * sum(ch.isalpha() for ch in answer):
        return "not_english"
    return None


def map_instruments(call: dict, ids: dict[str, str]) -> dict:
    args = dict(call["args"])
    if "instrument" in args:
        args["instrument"] = ids[args["instrument"]]
    return {"tool": call["tool"], "args": args}


def term_filter(terms: list[dict]) -> dict | None:
    """The filter the question's resolved terms set (the tools apply it whatever the model writes)."""
    cats = [c for t in terms for c in t["categories"]]
    merchants = [m for t in terms for m in t["merchants"]]
    out = {}
    if cats:
        out["categories"] = list(dict.fromkeys(cats))
    if merchants:
        out["merchants"] = list(dict.fromkeys(merchants))
    return out or None


class Answerer:
    """The base model on llama-server, asked as `LlamaServerEngine` asks it: greedy, seed 42, no thinking."""

    def __init__(self, url: str):
        self.url = url.rstrip("/") + "/v1/chat/completions"

    def reply(self, messages: list[dict], max_tokens: int = 400) -> str:
        body = {"messages": messages, "temperature": 0.0, "top_k": 1, "seed": 42, "cache_prompt": True,
                "chat_template_kwargs": {"enable_thinking": False}, "max_tokens": max_tokens}
        req = urllib.request.Request(self.url, json.dumps(body).encode(), {"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=300) as r:
            return json.load(r)["choices"][0]["message"]["content"] or ""


def build_chat(cli: ToolsCli, answerer: Answerer | None, qs: list[dict], evals: list[dedup.EvalText],
               log=print) -> tuple[list[dict], Counter]:
    drops: Counter = Counter()
    records = []
    ids_cache: dict = {}
    for i, q in enumerate(qs, 1):
        leak = dedup.question_leak(q["question"], q["expected"], evals)
        if leak:
            drops["leak"] += 1
            continue
        today = TODAYS[int(hashlib.sha256(q["id"].encode()).hexdigest(), 16) % len(TODAYS)]
        persona = q["persona"]
        if cli.gate(q["question"])["verdict"] != "pass":
            drops["gated"] += 1
            continue
        ctx = cli.context(persona, q["question"], today=today)
        messages = [{"role": "system", "content": ctx["system"]}, {"role": "user", "content": ctx["message"]}]
        rec = {k: q[k] for k in ("id", "persona", "intent", "language", "question")}
        rec.update(today=today, kind="chat", split=split_of(q["question"]), tokens=ctx["tokens"])
        if q["expected"] is None:
            messages.append({"role": "assistant", "content": json.dumps({"answer": q["answer"]}, ensure_ascii=False)})
            rec.update(messages=messages, call=None, answered=False)
            records.append(rec)
            continue
        if (persona, today) not in ids_cache:
            ids_cache[(persona, today)] = cli.instruments(persona, today=today)
        try:
            call = map_instruments(q["expected"], ids_cache[(persona, today)])
        except KeyError:
            drops["no_instrument"] += 1
            continue
        terms = term_filter(ctx["terms"])
        if terms and call["args"].get("filter") not in (None, terms):
            drops["terms_disagree"] += 1
            continue
        if terms and "filter" not in call["args"] and call["tool"] in ("get_total_spend", "compare_periods",
                                                                         "list_transactions", "simulate_cut"):
            drops["terms_unexpected"] += 1
            continue
        ran = cli.call(persona, call["tool"], call["args"], question=q["question"], today=today)
        if ran["status"] != "done":
            drops["rejected"] += 1
            continue
        messages.append({"role": "assistant", "content": call_text(call)})
        messages.append({"role": "user", "content": tool_result_message(call["tool"], ran["result"])})
        rec.update(call=call, answered=False)
        if answerer is not None:
            answer = answerer.reply(messages).strip()
            grounded = cli.ground(persona, q["question"], answer, [call], today=today)["grounded"] if answer else False
            problem = answer_problem(answer, q["language"], grounded)
            if problem is None:
                messages.append({"role": "assistant", "content": answer})
                rec["answered"] = True
            else:
                drops[f"answer_{problem}"] += 1
        rec["messages"] = messages
        records.append(rec)
        if i % 50 == 0:
            log(f"  chat {i}/{len(qs)}: kept {len(records)}, drops {dict(drops)}")
    return records, drops


def build_extraction(fixtures: Path, n: int, seed: int, index: dedup.MessageIndex) -> tuple[list[dict], Counter]:
    """Up to `n` labelled messages in the seen formats (financial and noise), round-robin by format."""
    catalogue = load_catalogue()
    seen_ids = {f.id for f in catalogue.select(split="seen")}
    rng = random.Random(f"valo-training-extraction:{seed}")
    pools: dict[str, list[dict]] = {}
    for persona in Q.PERSONAS:
        for m in read_jsonl(fixtures / persona / "messages.jsonl"):
            if m["format_id"] in seen_ids:
                pools.setdefault(m["format_id"], []).append(m)
    for k in sorted(pools):
        rng.shuffle(pools[k])
    drops: Counter = Counter()
    system = spike.system_prompt()
    out, texts = [], set()
    order = sorted(pools)
    cursors = dict.fromkeys(order, 0)
    while len(out) < n and any(cursors[k] < len(pools[k]) for k in order):
        for k in order:
            if len(out) >= n or cursors[k] >= len(pools[k]):
                continue
            m = pools[k][cursors[k]]
            cursors[k] += 1
            if index.leak(m["text"], m.get("truth")):
                drops["leak"] += 1
                continue
            if dedup.key(m["text"]) in texts:
                drops["duplicate"] += 1
                continue
            texts.add(dedup.key(m["text"]))
            try:
                answer = spike.expected_answer(m)
            except ValueError:
                drops["no_span"] += 1
                continue
            channel = m.get("channel", "sms")
            user = f"Sender: {m['sender']}\nChannel: {channel}\nMessage:\n{m['text']}"
            out.append({
                "id": f"x-{len(out) + 1:05d}", "kind": "extraction", "persona": m["persona"], "format_id": k,
                "language": "hinglish" if k.endswith("hindi") else "en", "is_txn": bool(m["truth"]["is_txn"]),
                "split": split_of(m["text"]),
                "messages": [{"role": "system", "content": system}, {"role": "user", "content": user},
                             {"role": "assistant",
                              "content": json.dumps(answer, ensure_ascii=False, separators=(",", ":"))}],
            })
    return out, drops


def samples(record: dict) -> list[dict]:
    """One training sample per assistant turn: the conversation up to and including it."""
    msgs = record["messages"]
    return [{"messages": msgs[: i + 1]} for i, m in enumerate(msgs) if m["role"] == "assistant"]


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--fixtures", type=Path, required=True, help="root with v1/<persona> (another seed than evals)")
    ap.add_argument("--llm-url", help="llama-server for the answers; without it, tool-call turns only")
    ap.add_argument("--questions", type=int, default=1200)
    ap.add_argument("--extraction", type=int, default=600)
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--hinglish", action="store_true", help="add the Latin-script Hinglish templates (off for now)")
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args(argv)
    v1 = args.fixtures / "v1"
    personas = [Q.load_persona(v1, p) for p in Q.PERSONAS]
    languages = ("en", "hinglish") if args.hinglish else ("en",)
    qs = Q.generate(personas, args.questions, args.seed, languages)
    evals = dedup.eval_questions()
    started = time.monotonic()
    env = {**os.environ, "JAVA_OPTS": f"-Dvalo.fixtures={args.fixtures}"}
    with ToolsCli(env=env) as cli:
        chat, chat_drops = build_chat(cli, Answerer(args.llm_url) if args.llm_url else None, qs, evals,
                                      log=lambda s: print(s, file=sys.stderr))
    extraction, x_drops = build_extraction(v1, args.extraction, args.seed, dedup.MessageIndex(dedup.eval_messages()))
    records = chat + extraction
    args.out.mkdir(parents=True, exist_ok=True)
    with open(args.out / "records.jsonl", "w", encoding="utf-8") as fh:
        for r in records:
            fh.write(json.dumps(r, ensure_ascii=False) + "\n")
    counts: Counter = Counter()
    for split in ("train", "valid"):
        rows = [s for r in records if r["split"] == split for s in samples(r)]
        random.Random(args.seed).shuffle(rows)
        with open(args.out / f"{split}.jsonl", "w", encoding="utf-8") as fh:
            for s in rows:
                fh.write(json.dumps(s, ensure_ascii=False) + "\n")
        counts[f"{split}_samples"] = len(rows)
    stats = summarize(records, chat_drops, x_drops, counts, time.monotonic() - started, args)
    (args.out / "stats.json").write_text(json.dumps(stats, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(stats, indent=1, ensure_ascii=False))
    return 0


def summarize(records, chat_drops, x_drops, counts, seconds, args) -> dict:
    chat = [r for r in records if r["kind"] == "chat"]
    ext = [r for r in records if r["kind"] == "extraction"]
    return {
        "args": {k: str(v) for k, v in vars(args).items()},
        "seconds": round(seconds),
        "chat": {
            "records": len(chat), "with_answer": sum(r["answered"] for r in chat),
            "direct_answers": sum(r["call"] is None for r in chat),
            "by_split": dict(Counter(r["split"] for r in chat)),
            "by_language": dict(Counter(r["language"] for r in chat)),
            "by_tool": dict(Counter((r["call"] or {}).get("tool", "answer") for r in chat).most_common()),
            "by_intent": dict(Counter(r["intent"] for r in chat).most_common()),
            "by_persona": dict(Counter(r["persona"] for r in chat)),
            "dropped": dict(chat_drops),
            "prompt_tokens_mean": round(sum(r["tokens"] for r in chat) / len(chat)) if chat else None,
        },
        "extraction": {
            "records": len(ext), "by_split": dict(Counter(r["split"] for r in ext)),
            "transactions": sum(r["is_txn"] for r in ext), "noise": sum(not r["is_txn"] for r in ext),
            "by_format": dict(Counter(r["format_id"] for r in ext).most_common()),
            "by_language": dict(Counter(r["language"] for r in ext)),
            "dropped": dict(x_drops),
        },
        "samples": dict(counts),
    }


if __name__ == "__main__":
    sys.exit(main())
