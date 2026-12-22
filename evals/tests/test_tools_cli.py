"""The Python client against a built tools-cli; skipped until `./gradlew :tools-cli:installDist` ran.

The CLI's own behaviour is tested in Kotlin (`:tools-cli:test`); this checks the protocol from
this side: ids, errors, and that seed questions' expected calls run on the personas.
"""

from __future__ import annotations

import pytest

from evals.generator.io import read_jsonl
from evals.harness.tools_cli import ToolsCli, ToolsCliError, available
from evals.tests.helpers import EVALS_DIR

pytestmark = pytest.mark.skipif(not available(), reason="tools-cli not built")


@pytest.fixture(scope="module")
def cli():
    with ToolsCli() as c:
        yield c


def test_seed_questions_expected_calls_run_on_the_personas(cli):
    """Instrument ids are the generator's, mapped to the ledger's here. The personas have no goals
    yet (they come with the S5 question set), so only goal ids may be unknown."""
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
            problems = {p["problem"] for p in r["result"]["problems"]}
            if problems != {"unknown_goal"}:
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
