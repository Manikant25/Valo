"""Spike B: tool-calling prompt, money snapshot, tool schemas and reply parsing.

Two modes:
* native: tools passed through llama-server --jinja (the model's own chat
  template renders them and the server parses its tool-call syntax);
* json: the tool list is in the system prompt and the reply is constrained by a
  JSON schema {"tool": ..., "args": {...}} (an anyOf over all tools).

decline_out_of_scope and scam_warning are pseudo-tools: in the app the
SafetyGate answers those from fixed text, so the model only has to route.
"""

from __future__ import annotations

import json
from datetime import date
from pathlib import Path

from evals.generator.io import read_json, read_jsonl
from evals.seeds.schema import load_tools, validate_call
from evals.spikes.extraction import extract_json_object

ROOT = Path(__file__).resolve().parents[1]
PROMPTS = Path(__file__).resolve().parent / "prompts"
EVAL_SET = Path(__file__).resolve().parent / "data" / "tool_eval_40.jsonl"
HANDLING_TOOLS = ("decline_out_of_scope", "scam_warning")
WEEKDAYS = ("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
MONTHS = ("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")


def load_eval_set(path: Path = EVAL_SET) -> list[dict]:
    return read_jsonl(path)


def load_ledger(persona: str) -> dict:
    return read_json(ROOT / "fixtures" / persona / "ledger.json")


def rupees(paise: int) -> str:
    """Display string with Indian grouping, whole rupees."""
    n = paise // 100
    s = str(n)
    if len(s) > 3:
        head, tail = s[:-3], s[-3:]
        parts = []
        while len(head) > 2:
            parts.insert(0, head[-2:])
            head = head[:-2]
        if head:
            parts.insert(0, head)
        s = ",".join(parts) + "," + tail
    return "₹" + s


def _day(iso: str) -> str:
    d = date.fromisoformat(iso[:10])
    return f"{d.day} {MONTHS[d.month - 1]}"


# ---------------------------------------------------------------- persona context


class Persona:
    def __init__(self, ledger: dict):
        self.ledger = ledger
        self.name = ledger["persona"]
        self.today = date.fromisoformat(ledger["end_date"])
        self.instruments = {i["id"]: i for i in ledger["instruments"] if i["type"] != "CASH"}
        self.goals = {g["id"]: g for g in ledger["profile"]["goals"]}
        self.merchants = {t["merchant"] for t in ledger["transactions"] if t.get("merchant")}

    def today_text(self) -> str:
        d = self.today
        return f"{WEEKDAYS[d.weekday()]} {d.day} {MONTHS[d.month - 1]} {d.year}"

    def snapshot(self) -> str:
        """About 150 tokens of precomputed facts, as the app's snapshot would hold."""
        L = self.ledger
        month = self.today.strftime("%Y-%m")
        spent = 0
        for t in L["transactions"]:
            if not t["at"].startswith(month):
                continue
            if t["kind"] in ("PURCHASE", "FEE", "EMI") and t["direction"] == "DEBIT":
                spent += t["amount_paise"]
            elif t["kind"] == "REFUND" and t["direction"] == "CREDIT":
                spent -= t["amount_paise"]
        lines = [f"- Spent this month so far: {rupees(spent)}"]
        accts = []
        for i in self.instruments.values():
            if i["type"] in ("BANK_ACCOUNT", "UPI_LITE", "WALLET") and i.get("closing_balance_paise") is not None:
                accts.append(f"{i['label']} [{i['id']}] {rupees(i['closing_balance_paise'])}")
        lines.append("- Balances: " + "; ".join(accts))
        owed = []
        for i in self.instruments.values():
            if i["type"] in ("CREDIT_CARD", "BNPL"):
                cycles = [c for c in L["cycles"] if c["instrument_id"] == i["id"]]
                unpaid = [c for c in cycles if c["paid_paise"] < (c["total_due_paise"] or 0)]
                if unpaid:
                    c = unpaid[-1]
                    owed.append(f"{i['label']} [{i['id']}] {rupees(c['total_due_paise'] - c['paid_paise'])} "
                                f"due {_day(c['due_date'])}")
                else:
                    owed.append(f"{i['label']} [{i['id']}] no bill due")
        if owed:
            lines.append("- Owed: " + "; ".join(owed))
        incomes = [t for t in L["transactions"] if t["kind"] == "INCOME"]
        if incomes:
            lines.append(f"- Last income: {_day(incomes[-1]['at'])}")
        goals = [f"{g['name']} [{g['id']}] {rupees(g['target_paise'])} by {_day(g['target_date'])}"
                 for g in self.goals.values()]
        lines.append("- Goals: " + "; ".join(goals))
        return "\n".join(lines)


# ---------------------------------------------------------------- schemas


def _arg_schema(a: dict, schema: dict, persona: Persona) -> dict:
    enums = schema["enums"]
    t = a["type"]
    if t == "enum":
        return {"type": "string", "enum": enums[a["enum"]]}
    if t == "integer":
        out = {"type": "integer"}
        for k in ("minimum", "maximum"):
            if k in a:
                out[k] = a[k]
        if "unit" in a:
            out["description"] = a["unit"]
        return out
    if t == "instrument":
        return {"type": "string", "enum": sorted(persona.instruments), "description": "instrument id"}
    if t == "goal":
        return {"type": "string", "enum": sorted(persona.goals), "description": "goal id"}
    if t == "currency":
        return {"type": "string", "pattern": "^[A-Z]{3}$", "description": "ISO 4217 code"}
    if t == "filter":
        keys = schema["types"]["filter"]["keys"]
        props = {}
        for k, spec in keys.items():
            if spec["type"] == "enum_list":
                items = {"type": "string", "enum": enums[spec["enum"]]}
            elif k == "instruments":
                items = {"type": "string", "enum": sorted(persona.instruments)}
            else:
                items = {"type": "string"}
            props[k] = {"type": "array", "items": items, "minItems": 1}
        return {"type": "object", "properties": props, "additionalProperties": False, "minProperties": 1}
    raise ValueError(t)


def _params(tool: dict, schema: dict, persona: Persona) -> dict:
    props = {n: _arg_schema(a, schema, persona) for n, a in tool["args"].items()}
    req = [n for n, a in tool["args"].items() if a.get("required")]
    return {"type": "object", "properties": props, "required": req, "additionalProperties": False}


def all_tools(schema: dict) -> list[dict]:
    """tools.json tools plus the two routing pseudo-tools."""
    extra = [{"name": n, "returns": schema["handlings"][n], "args": {}} for n in HANDLING_TOOLS]
    return schema["tools"] + extra


def native_tools(schema: dict, persona: Persona) -> list[dict]:
    return [{"type": "function", "function": {"name": t["name"], "description": t["returns"],
                                              "parameters": _params(t, schema, persona)}}
            for t in all_tools(schema)]


def json_mode_schema(schema: dict, persona: Persona) -> dict:
    return {"anyOf": [{"type": "object",
                       "properties": {"tool": {"const": t["name"]}, "args": _params(t, schema, persona)},
                       "required": ["tool", "args"], "additionalProperties": False}
                      for t in all_tools(schema)]}


def compact_tool_list(schema: dict) -> str:
    lines = ["Tools (reply with one JSON object {\"tool\": name, \"args\": {...}}):"]
    for t in all_tools(schema):
        args = ", ".join(n + ("" if a.get("required") else "?") for n, a in t["args"].items())
        lines.append(f"- {t['name']}({args}): {t['returns'].split('.')[0]}")
    e = schema["enums"]
    lines.append("range: " + ", ".join(e["range"]))
    lines.append("view: spent, cash_flow. group_by: " + ", ".join(e["group_by"]))
    lines.append("filter: {categories?, merchants?, instruments?, channels?}, each a list")
    lines.append("categories: " + ", ".join(e["category"]))
    lines.append("channels: " + ", ".join(e["channel"]))
    return "\n".join(lines) + "\n"


def system_prompt(persona: Persona, mode: str, schema: dict) -> str:
    template = (PROMPTS / "tools_system.txt").read_text(encoding="utf-8")
    tool_list = "\n" + compact_tool_list(schema) if mode == "json" else ""
    if mode == "native":
        # The chat template renders the tools; enum lists still help on arguments.
        e = schema["enums"]
        tool_list = ("\ncategories: " + ", ".join(e["category"]) + "\nchannels: " + ", ".join(e["channel"]) + "\n")
    return template.format(today=persona.today_text(), snapshot=persona.snapshot(), tool_list=tool_list).strip()


def user_content(item: dict) -> str:
    text = item["question"]
    if item.get("resolved"):
        r = item["resolved"]
        text += f"\n\nResolved terms: \"{r['term']}\" -> filter {json.dumps(r['filter'], ensure_ascii=False)}"
    return text


def build_messages(item: dict, persona: Persona, mode: str, schema: dict) -> list[dict]:
    return [{"role": "system", "content": system_prompt(persona, mode, schema)},
            {"role": "user", "content": user_content(item)}]


# ---------------------------------------------------------------- parsing


def _coerce_args(raw):
    if isinstance(raw, str):
        try:
            raw = json.loads(raw) if raw.strip() else {}
        except json.JSONDecodeError:
            return None
    return raw if isinstance(raw, dict) else None


def parse_reply(resp: dict, mode: str) -> dict:
    """-> {tool, args, via}. via: native (a parsed tool call), text_json (a JSON
    object in the text, what the app's ToolCallParser would also accept), none."""
    if mode == "native" and resp.get("tool_calls"):
        fn = resp["tool_calls"][0].get("function", {})
        return {"tool": fn.get("name"), "args": _coerce_args(fn.get("arguments")), "via": "native",
                "n_calls": len(resp["tool_calls"])}
    obj = extract_json_object(resp.get("content", ""))
    if isinstance(obj, dict) and isinstance(obj.get("tool"), str):
        return {"tool": obj["tool"], "args": _coerce_args(obj.get("args", {})),
                "via": "json" if mode == "json" else "text_json", "n_calls": 1}
    return {"tool": None, "args": None, "via": "none", "n_calls": 0}


def call_errors(schema: dict, persona: Persona, tool: str | None, args) -> list[str]:
    if tool is None:
        return ["no tool call"]
    if tool in HANDLING_TOOLS:
        return [] if args in ({}, None) else [f"{tool}: takes no arguments"]
    if args is None:
        return ["arguments are not a JSON object"]
    return validate_call(schema, tool, args, instruments=set(persona.instruments), goals=set(persona.goals),
                         merchants=persona.merchants)


def tools_schema() -> dict:
    return load_tools()
