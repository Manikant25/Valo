"""The Python client against a built tools-cli; skipped until `./gradlew :tools-cli:installDist` ran.

The CLI's own behaviour is tested in Kotlin (`:tools-cli:test`); this checks the protocol from
this side: ids, errors, and that seed questions' expected calls run on the personas.
"""

from __future__ import annotations

import json
from datetime import date, timedelta
from decimal import Decimal

import pytest

from evals.generator.io import read_jsonl
from evals.generator.views import spent_by_merchant
from evals.harness.tools_cli import ToolsCli, ToolsCliError, available
from evals.tests.helpers import EVALS_DIR, FIXTURES_V1

pytestmark = pytest.mark.skipif(not available(), reason="tools-cli not built")


@pytest.fixture(scope="module")
def cli():
    with ToolsCli() as c:
        yield c


def test_seed_questions_expected_calls_run_on_the_personas(cli):
    """Instrument ids are the generator's, mapped to the ledger's here."""
    seeds = read_jsonl(EVALS_DIR / "seeds" / "questions.jsonl")
    rejected = []
    for item in seeds:
        expected = item.get("expected") or {}
        if not expected.get("tool"):
            continue
        ids = cli.instruments(item["persona"])
        args = {k: ids.get(v, v) if k == "instrument" else v for k, v in expected.get("args", {}).items()}
        r = cli.call(item["persona"], expected["tool"], args, question=item["question"])
        if r["status"] != "done":
            rejected.append((item["id"], r["result"]))
    assert not rejected


def test_errors_raise_and_the_process_goes_on(cli):
    with pytest.raises(ToolsCliError, match="unknown op"):
        cli.request("nope")
    assert cli.gate("How much did I spend this month?")["verdict"] == "pass"


def test_grounding_from_this_side(cli):
    owed = cli.call("salaried", "get_owed", {})["result"]["total_owed"]
    calls = [{"tool": "get_owed", "args": {}}]
    assert cli.ground("salaried", "What do I owe?", f"You owe {owed}.", calls)["grounded"]
    assert not cli.ground("salaried", "What do I owe?", "You owe ₹1,11,111.", calls)["grounded"]


def _paise(display: str) -> int:
    return int(Decimal(display.removeprefix("₹").replace(",", "")) * 100)


def _key(name: str) -> str:
    return "".join(c for c in name.lower() if c.isalnum())


@pytest.mark.parametrize("persona,today", [
    ("salaried", "2026-07-09"),  # q-total-05, the #139 window
    ("family", "2026-12-31"),  # December's BNPL statement isn't out yet
    ("freelancer", "2026-09-15"),
    ("student", "2026-04-15"),
])
def test_by_merchant_is_the_truth_as_of_today(cli, persona, today):
    """Each merchant the tool lists, and the rest together, equal views.spent_by_merchant: refunds
    netted, only what reached the phone by `today`. Shown names come from descriptors ("Quickbasket",
    "Campus Bookstor"), so a name matches the truth merchant it or that is a prefix of."""
    d = FIXTURES_V1 / persona
    ledger = json.loads((d / "ledger.json").read_text())
    statements = json.loads((d / "statements.json").read_text())["statements"]
    end = date.fromisoformat(today)
    truth = spent_by_merchant(ledger, read_jsonl(d / "messages.jsonl"), statements, end - timedelta(days=29), end, end)
    truth = {m: v for m, v in truth.items() if v}
    result = cli.call(persona, "get_total_spend", {"range": "last_30_days", "view": "spent", "group_by": "merchant"},
                      today=today)["result"]
    assert _paise(result["total"]) == sum(truth.values())
    rest = dict(truth)
    *shown, last = result["by_merchant"]
    if not last["name"].endswith(" others"):
        shown.append(last)
    for row in shown:
        name = _key(row["name"])
        merchant, = [m for m in rest if m and (_key(m).startswith(name) or name.startswith(_key(m)))]
        assert _paise(row["amount"]) == rest.pop(merchant), (row, merchant)
    if last not in shown:
        assert _paise(last["amount"]) == sum(rest.values())
