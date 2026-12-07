"""Spike A: LLM extraction prompt, few-shot selection and output normalisation.

Output convention: the model copies amount, balance and date exactly as printed
(strings); `normalise` converts them to integer paise and ISO dates in code.
The few-shot pool is fewshot.jsonl (seen formats only) plus one OTP from the
persona fixtures that is not in the eval set. Held-out formats never appear in
any prompt.
"""

from __future__ import annotations

import json
import re
from pathlib import Path

from evals.generator.io import read_jsonl
from evals.spikes.normalise import clean_text, last4, number_tokens, parse_amount, parse_date, printed_spans

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / "fixtures"
PROMPTS = Path(__file__).resolve().parent / "prompts"

FIELDS = ("is_txn", "kind", "amount", "direction", "account_last4", "merchant", "ref_no", "balance", "date")
TXN_FIELDS = FIELDS[1:]
KINDS = ("PURCHASE", "INCOME", "INTERNAL_TRANSFER", "CARD_BILL_PAYMENT", "TOPUP", "ATM_WITHDRAWAL",
         "REFUND", "REVERSAL", "FEE", "INTEREST", "EMI", "FAILED")
DIRECTIONS = ("DEBIT", "CREDIT")

# Generic examples: fixed, from seen formats only. Chosen to cover a debit, a
# credit, a card refund, a not-yet-debited notice and an OTP.
GENERIC_FEWSHOT_FORMATS = ("bank_upi_debit_a", "bank_credit_a", "card_credit_a", "mandate_predebit_a")
GENERIC_NOISE_FORMAT = "otp_card_txn_a"
SAME_SENDER_EXAMPLES = 2


def system_prompt() -> str:
    return (PROMPTS / "extraction_system.txt").read_text(encoding="utf-8").strip()


def output_schema() -> dict:
    return json.loads((PROMPTS / "extraction_schema.json").read_text(encoding="utf-8"))


def load_items() -> list[dict]:
    return read_jsonl(FIXTURES / "extraction" / "extraction_set.jsonl")


def load_fewshot() -> list[dict]:
    return read_jsonl(FIXTURES / "extraction" / "fewshot.jsonl")


def user_turn(item: dict) -> str:
    return f"Sender: {item['sender']}\nChannel: {item['channel']}\nMessage:\n{item['text']}"


def expected_answer(item: dict) -> dict:
    """The JSON a perfect model returns for a few-shot example (printed spans)."""
    t = item["truth"]
    if not t["is_txn"]:
        return {f: (False if f == "is_txn" else None) for f in FIELDS}
    spans = printed_spans(item["text"], t, item["received_at"])
    out = {"is_txn": True, "kind": t["kind"], "amount": spans["amount"], "direction": t["direction"],
           "account_last4": t["account_last4"], "merchant": t["merchant"], "ref_no": t["ref_no"],
           "balance": spans["balance"], "date": spans["date"]}
    if t["amount"] is not None and spans["amount"] is None:
        raise ValueError(f"amount of {item['id']} not found in its text")
    return out


def _noise_example(eval_sources: set[str]) -> dict:
    for persona in ("salaried", "freelancer", "family", "student"):
        for m in read_jsonl(FIXTURES / persona / "messages.jsonl"):
            if m["format_id"] == GENERIC_NOISE_FORMAT and m["id"] not in eval_sources:
                return m
    raise LookupError("no OTP example outside the eval set")


class FewShotPool:
    def __init__(self, fewshot: list[dict], eval_items: list[dict]):
        self.by_format: dict[str, list[dict]] = {}
        for ex in fewshot:
            self.by_format.setdefault(ex["format_id"], []).append(ex)
        self.generic = [self.by_format[f][0] for f in GENERIC_FEWSHOT_FORMATS]
        # REFUND variant of card_credit_a when the pool has one (shows a merchant on a credit).
        refunds = [ex for ex in self.by_format["card_credit_a"] if ex["truth"]["kind"] == "REFUND"]
        if refunds:
            self.generic[GENERIC_FEWSHOT_FORMATS.index("card_credit_a")] = refunds[0]
        self.generic.append(_noise_example({i["source_message_id"] for i in eval_items}))

    def examples(self, item: dict, mode: str) -> list[dict]:
        """mode generic: the fixed set. mode same: the fixed set plus up to two
        examples from the item's own format (only seen formats have any)."""
        if mode == "generic":
            return list(self.generic)
        if mode != "same":
            raise ValueError(mode)
        used = {ex["id"] for ex in self.generic}
        same = [ex for ex in self.by_format.get(item["format_id"], []) if ex["id"] not in used]
        return list(self.generic) + same[:SAME_SENDER_EXAMPLES]


def build_messages(item: dict, examples: list[dict]) -> list[dict]:
    msgs = [{"role": "system", "content": system_prompt()}]
    for ex in examples:
        msgs.append({"role": "user", "content": user_turn(ex)})
        msgs.append({"role": "assistant", "content": json.dumps(expected_answer(ex), ensure_ascii=False)})
    msgs.append({"role": "user", "content": user_turn(item)})
    return msgs


# ---------------------------------------------------------------- parsing

def extract_json_object(text: str):
    """First JSON object in a model reply (tolerates code fences and chatter)."""
    if not text:
        return None
    s = re.sub(r"^```(?:json)?\s*|\s*```$", "", text.strip())
    try:
        return json.loads(s)
    except json.JSONDecodeError:
        pass
    start = s.find("{")
    while start != -1:
        depth, in_str, esc = 0, False, False
        for i in range(start, len(s)):
            c = s[i]
            if in_str:
                if esc:
                    esc = False
                elif c == "\\":
                    esc = True
                elif c == '"':
                    in_str = False
            elif c == '"':
                in_str = True
            elif c == "{":
                depth += 1
            elif c == "}":
                depth -= 1
                if depth == 0:
                    try:
                        return json.loads(s[start:i + 1])
                    except json.JSONDecodeError:
                        break
        start = s.find("{", start + 1)
    return None


_AMOUNT_PATTERN = re.compile(r"^[0-9][0-9,]{0,14}(\.[0-9]{1,2})?$")


def schema_errors(obj) -> list[str]:
    """Check a reply against extraction_schema.json (stdlib re-implementation)."""
    if not isinstance(obj, dict):
        return ["not an object"]
    errs = []
    for k in obj:
        if k not in FIELDS:
            errs.append(f"extra key {k}")
    for k in FIELDS:
        if k not in obj:
            errs.append(f"missing {k}")
    if "is_txn" in obj and not isinstance(obj["is_txn"], bool):
        errs.append("is_txn not boolean")
    if obj.get("kind") is not None and obj.get("kind") not in KINDS:
        errs.append("kind not in enum")
    if obj.get("direction") is not None and obj.get("direction") not in DIRECTIONS:
        errs.append("direction not in enum")
    for k in ("amount", "balance"):
        v = obj.get(k)
        if v is not None and not (isinstance(v, str) and _AMOUNT_PATTERN.match(v)):
            errs.append(f"{k} not a printed amount string")
    v = obj.get("account_last4")
    if v is not None and not (isinstance(v, str) and re.fullmatch(r"[0-9]{4}", v)):
        errs.append("account_last4 not 4 digits")
    for k in ("merchant", "ref_no", "date"):
        v = obj.get(k)
        if v is not None and not isinstance(v, str):
            errs.append(f"{k} not a string")
    return errs


def normalise(obj, received_at: str | None) -> dict | None:
    """Model reply -> truth units. None when the reply has no usable object.
    Non-transactions carry no fields (the app discards them)."""
    if not isinstance(obj, dict) or not isinstance(obj.get("is_txn"), bool):
        return None
    if not obj["is_txn"]:
        return {f: (False if f == "is_txn" else None) for f in FIELDS}
    kind = obj.get("kind") if obj.get("kind") in KINDS else None
    direction = obj.get("direction") if obj.get("direction") in DIRECTIONS else None
    return {
        "is_txn": True,
        "kind": kind,
        "amount": parse_amount(obj.get("amount")),
        "direction": direction,
        "account_last4": last4(obj.get("account_last4")),
        "merchant": clean_text(obj.get("merchant")),
        "ref_no": clean_text(obj.get("ref_no")),
        "balance": parse_amount(obj.get("balance")),
        "date": parse_date(obj.get("date"), received_at),
    }


def validator_passes(obj, text: str) -> bool:
    """The app's ExtractionValidator rule for the spike: the printed amount
    as a whole number token, and the printed date (when given) must occur
    verbatim in the message."""
    if not isinstance(obj, dict) or not obj.get("is_txn"):
        return False
    amount = obj.get("amount")
    if not isinstance(amount, str) or amount not in {t[0] for t in number_tokens(text)}:
        return False
    d = obj.get("date")
    if d is not None and (not isinstance(d, str) or d not in text):
        return False
    return True
