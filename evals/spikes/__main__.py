"""S1 spike runner.

  python -m evals.spikes extract --model gemma4-e2b --grammar on off --examples generic --split all
  python -m evals.spikes extract --model qwen3.5-2b --grammar on --examples same --split seen
  python -m evals.spikes score-extraction
  python -m evals.spikes latency --model gemma4-e2b
  python -m evals.spikes templates --model gemma4-e2b       (or --oracle, no server)
  python -m evals.spikes tools --model gemma4-e2b --mode native json
  python -m evals.spikes score-tools

Each model command starts one llama-server (port 8931), runs, and stops it.
Raw per-item records go to evals/reports/s1/<spike>/, summaries to
evals/reports/s1/*.json.
"""

from __future__ import annotations

import argparse
import json
import platform
import sys
import tempfile
import time
from datetime import datetime, timezone
from pathlib import Path

from evals.generator.io import read_jsonl
from evals.spikes import extraction, run_extraction, run_templates, run_tools, scoring, tool_eval
from evals.spikes.server import MODELS, llama_server, server_version

REPORTS = Path(__file__).resolve().parents[1] / "reports" / "s1"
LOGS = Path(tempfile.gettempdir()) / "valo-s1-logs"


def _write_jsonl(path: Path, rows: list[dict]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        for r in rows:
            fh.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")


def _write_json(path: Path, obj) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False, sort_keys=False) + "\n", encoding="utf-8")


def setup_info(model_key: str | None = None, parallel: int | None = None) -> dict:
    info = {"llama_server": server_version(), "machine": f"{platform.machine()} {platform.system()}",
            "python": platform.python_version(),
            "sampling": "temperature 0, top_k 1, seed 42, thinking off (--reasoning off, enable_thinking=false)"}
    if model_key:
        m = MODELS[model_key]
        info.update({"model": m.key, "gguf": m.file, "quant": "Q4_K_M", "params": m.params})
    if parallel:
        info["server_slots"] = parallel
    return info


def _select(items: list[dict], split: str, limit: int | None) -> list[dict]:
    if split != "all":
        items = [i for i in items if i["split"] == split]
    return items[:limit] if limit else items


def run_name(model: str, grammar: bool, examples: str, split: str) -> str:
    return f"{model}__grammar-{'on' if grammar else 'off'}__examples-{examples}__{split}"


def cmd_extract(a) -> None:
    items = extraction.load_items()
    pool = extraction.FewShotPool(extraction.load_fewshot(), items)
    sel = _select(items, a.split, a.limit)
    LOGS.mkdir(exist_ok=True)
    out_dir = Path(a.out) if a.out else REPORTS / "extraction"
    with llama_server(MODELS[a.model], parallel=a.parallel, log_path=LOGS / f"{a.model}.log") as client:
        for g in a.grammar:
            for ex in a.examples:
                grammar = g == "on"
                t0 = time.monotonic()
                done = [0]

                def progress(_rec):
                    done[0] += 1
                    if done[0] % 50 == 0:
                        print(f"  {done[0]}/{len(sel)}", file=sys.stderr)
                recs = run_extraction.run(client, sel, pool, grammar=grammar, examples=ex, workers=a.parallel,
                                          progress=progress)
                name = run_name(a.model, grammar, ex, a.split if not a.limit else f"{a.split}{a.limit}")
                _write_jsonl(out_dir / f"{name}.jsonl", recs)
                by_id = {r["id"]: r for r in recs}
                summ = scoring.score_extraction(sel, by_id)
                print(f"{name}: {time.monotonic() - t0:.0f}s amount={summ['field_accuracy_on_txns']['amount']} "
                      f"is_txn P/R={summ['is_txn']['precision']}/{summ['is_txn']['recall']} "
                      f"schema={summ['schema_valid']} fields={summ['field_accuracy_on_txns']}")


def _score_extraction_runs(run_dir: Path) -> dict:
    items = {i["id"]: i for i in extraction.load_items()}
    runs = {}
    for path in sorted(run_dir.glob("*.jsonl")):
        name = path.stem
        if name.startswith("latency"):
            continue
        model, grammar, examples, split = name.split("__")
        recs = {r["id"]: r for r in read_jsonl(path)}
        sel = [items[k] for k in recs]
        entry = {"model": model, "grammar": grammar.split("-")[1], "examples": examples.split("-")[1],
                 "split_run": split}
        for sub in ("seen", "heldout"):
            sub_items = [i for i in sel if i["split"] == sub]
            if sub_items:
                entry[sub] = scoring.score_extraction(sub_items, recs)
        if len({i["split"] for i in sel}) > 1:
            entry["all"] = scoring.score_extraction(sel, recs)
        runs[name] = entry
    return runs


def cmd_score_extraction(a) -> None:
    run_dir = REPORTS / "extraction"
    runs = _score_extraction_runs(run_dir)
    latency = REPORTS / "extraction_latency.json"
    out = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "setup": setup_info(),
        "conventions": {
            "output": "model copies amount, balance and date as printed; code converts to paise and ISO dates",
            "field_accuracy": "on true transactions only; a field counts as correct only if the model also said is_txn",
            "invalid_reply": "counted as a non-transaction and wrong on every field",
            "examples_generic": "5 fixed examples from seen formats (UPI debit, bank credit, card refund, AutoPay notice, OTP)",
            "examples_same": "generic + up to 2 examples of the item's own format (exist for the 10 seen financial formats only)",
        },
        "runs": runs,
    }
    if latency.exists():
        out["latency_single_slot"] = json.loads(latency.read_text())
    _write_json(REPORTS / "extraction_summary.json", out)
    for name, e in runs.items():
        for sub in ("seen", "heldout"):
            if sub in e:
                s = e[sub]
                print(f"{name:55s} {sub:7s} amt={s['field_accuracy_on_txns']['amount']} "
                      f"P/R={s['is_txn']['precision']}/{s['is_txn']['recall']} schema={s['schema_valid']}")


def cmd_latency(a) -> None:
    """Sequential, one slot: per-message latency with the fixed prompt prefix cached."""
    items = extraction.load_items()
    pool = extraction.FewShotPool(extraction.load_fewshot(), items)
    seen = [i for i in items if i["split"] == "seen"][: a.n // 2]
    held = [i for i in items if i["split"] == "heldout"][: a.n - len(seen)]
    sel = seen + held
    results = {}
    if (REPORTS / "extraction_latency.json").exists():
        results = json.loads((REPORTS / "extraction_latency.json").read_text())
    for key in a.model:
        with llama_server(MODELS[key], parallel=1, log_path=LOGS / f"{key}-latency.log") as client:
            prompt_tokens = client.count_tokens(extraction.system_prompt())
            warm = run_extraction.extract_one(client, sel[0], pool, grammar=True, examples="generic")
            recs = [run_extraction.extract_one(client, i, pool, grammar=True, examples="generic") for i in sel]
            results[key] = {
                "setup": setup_info(key, 1),
                "n": len(recs),
                "condition": "grammar on, generic examples, one slot, sequential, fixed prefix cached",
                "system_prompt_tokens": prompt_tokens,
                "full_prompt_tokens_p50": scoring.percentile([r["prompt_tokens"] for r in recs], 0.5),
                "uncached_prompt_tokens_first_call": warm["prompt_tokens"],
                **scoring._timing_summary(recs),
                "first_call_wall_ms": warm["wall_ms"],
            }
            print(key, results[key])
    _write_json(REPORTS / "extraction_latency.json", results)


def cmd_tools(a) -> None:
    items = tool_eval.load_eval_set()
    out_dir = REPORTS / "tools"
    with llama_server(MODELS[a.model], parallel=a.parallel, log_path=LOGS / f"{a.model}-tools.log") as client:
        for mode in a.mode:
            t0 = time.monotonic()
            recs = run_tools.run(client, items, mode, workers=a.parallel)
            _write_jsonl(out_dir / f"{a.model}__{mode}.jsonl", recs)
            s = scoring.score_tools(items, {r["id"]: r for r in recs}, tool_eval.HANDLING_TOOLS)
            print(f"{a.model} {mode}: {time.monotonic() - t0:.0f}s tool={s['tool_selection']} "
                  f"args_exact={s['args_exact']} lenient={s['args_lenient']} schema={s['schema_valid_of_calls']}")


def cmd_score_tools(a) -> None:
    items = tool_eval.load_eval_set()
    runs = {}
    for path in sorted((REPORTS / "tools").glob("*.jsonl")):
        model, mode = path.stem.split("__")
        recs = {r["id"]: r for r in read_jsonl(path)}
        s = scoring.score_tools(items, recs, tool_eval.HANDLING_TOOLS)
        vias: dict[str, int] = {}
        for r in recs.values():
            vias[r["via"]] = vias.get(r["via"], 0) + 1
        s["reply_paths"] = vias
        runs[path.stem] = {"model": model, "mode": mode, **s}
        print(f"{path.stem:28s} tool={s['tool_selection']} exact={s['args_exact']} lenient={s['args_lenient']} "
              f"schema={s['schema_valid_of_calls']} guard={s['scope_and_scam']['correct']} via={vias}")
    out = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "setup": setup_info(),
        "eval_set": "evals/spikes/data/tool_eval_40.jsonl",
        "conventions": {
            "native": "tools passed via llama-server --jinja; the server parses the model's tool-call syntax; "
                      "a JSON object in plain text is also accepted (via=text_json), as the app parser would",
            "json": "compact tool list in the system prompt; reply constrained to {tool, args} by a JSON schema",
            "args_exact": "tool right and arguments equal (filter lists order-insensitive)",
            "args_lenient": "as exact but group_by and limit may differ",
            "schema_valid_of_calls": "share of replies with a tool call that pass evals/seeds/schema.py "
                                     "(ids and merchants checked against the persona)",
            "pseudo_tools": "decline_out_of_scope and scam_warning route to fixed texts",
        },
        "runs": runs,
    }
    _write_json(REPORTS / "tools_summary.json", out)


def cmd_templates(a) -> None:
    results = {"generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
               "about": "Persona inboxes replayed in time order. Template miss -> extractor; a verified "
                        "extraction becomes a regex template for the sender. Precision is over amount, "
                        "direction, account_last4, merchant, ref_no, balance and date (kind is not a template "
                        "field)."}
    results["oracle_confirmed"] = run_templates.run_all(run_templates.oracle_extractor, "confirmed")
    if a.model:
        items = extraction.load_items()
        pool = extraction.FewShotPool(extraction.load_fewshot(), items)
        cache: dict = {}
        with llama_server(MODELS[a.model], parallel=1, log_path=LOGS / f"{a.model}-templates.log") as client:
            ext = run_templates.llm_extractor(client, pool, cache)
            results["setup"] = setup_info(a.model)
            results["llm_user_confirmed"] = run_templates.run_all(ext, "confirmed")
            results["llm_validator_only"] = run_templates.run_all(ext, "validator")
    _write_json(REPORTS / "templates_summary.json", results)
    for k in ("oracle_confirmed", "llm_user_confirmed", "llm_validator_only"):
        if k in results:
            t = results[k]["total"]
            print(k, {x: t[x] for x in t if x != "by_format"})


def main(argv=None) -> None:
    p = argparse.ArgumentParser(prog="python -m evals.spikes")
    sub = p.add_subparsers(dest="cmd", required=True)
    e = sub.add_parser("extract")
    e.add_argument("--model", required=True, choices=sorted(MODELS))
    e.add_argument("--grammar", nargs="+", default=["on", "off"], choices=["on", "off"])
    e.add_argument("--examples", nargs="+", default=["generic"], choices=["generic", "same"])
    e.add_argument("--split", default="all", choices=["all", "seen", "heldout"])
    e.add_argument("--limit", type=int)
    e.add_argument("--parallel", type=int, default=4)
    e.add_argument("--out")
    e.set_defaults(fn=cmd_extract)
    s = sub.add_parser("score-extraction")
    s.set_defaults(fn=cmd_score_extraction)
    lat = sub.add_parser("latency")
    lat.add_argument("--model", nargs="+", required=True, choices=sorted(MODELS))
    lat.add_argument("--n", type=int, default=30)
    lat.set_defaults(fn=cmd_latency)
    t = sub.add_parser("tools")
    t.add_argument("--model", required=True, choices=sorted(MODELS))
    t.add_argument("--mode", nargs="+", default=["native", "json"], choices=["native", "json"])
    t.add_argument("--parallel", type=int, default=4)
    t.set_defaults(fn=cmd_tools)
    st = sub.add_parser("score-tools")
    st.set_defaults(fn=cmd_score_tools)
    tp = sub.add_parser("templates")
    tp.add_argument("--model", choices=sorted(MODELS), help="LLM extractor; the oracle run always happens")
    tp.set_defaults(fn=cmd_templates)
    a = p.parse_args(argv)
    a.fn(a)


if __name__ == "__main__":
    main()
