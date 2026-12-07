from __future__ import annotations

import pytest

from evals.generator.catalogue import load
from evals.generator.io import read_json, read_jsonl
from evals.generator.render import LedgerView
from evals.tests.helpers import FIXTURES, PERSONAS


@pytest.fixture(scope="session")
def catalogue():
    return load()


@pytest.fixture(scope="session")
def ledgers() -> dict[str, dict]:
    return {p: read_json(FIXTURES / p / "ledger.json") for p in PERSONAS}


@pytest.fixture(scope="session")
def views(ledgers) -> dict[str, LedgerView]:
    return {p: LedgerView(L) for p, L in ledgers.items()}


@pytest.fixture(scope="session")
def messages() -> dict[str, list[dict]]:
    return {p: read_jsonl(FIXTURES / p / "messages.jsonl") for p in PERSONAS}


@pytest.fixture(scope="session")
def extraction_items() -> list[dict]:
    return read_jsonl(FIXTURES / "extraction" / "extraction_set.jsonl")


@pytest.fixture(scope="session")
def fewshot_items() -> list[dict]:
    return read_jsonl(FIXTURES / "extraction" / "fewshot.jsonl")
