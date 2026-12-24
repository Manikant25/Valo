"""Generator v1 is reproducible and the committed v1 fixtures match it."""

from __future__ import annotations

from pathlib import Path

from evals.generator.build import DEFAULT_SEED, DEFAULT_START, DEFAULT_V1_DAYS, write_fixtures_v1
from evals.tests.helpers import FIXTURES_V1


def _files(root: Path) -> dict[str, bytes]:
    return {p.relative_to(root).as_posix(): p.read_bytes() for p in sorted(root.rglob("*")) if p.is_file()}


def _generate(out: Path, seed: int = DEFAULT_SEED) -> dict[str, bytes]:
    write_fixtures_v1(out, seed=seed, days=DEFAULT_V1_DAYS, start=DEFAULT_START)
    return _files(out)


def test_same_seed_same_bytes(tmp_path):
    assert _generate(tmp_path / "a") == _generate(tmp_path / "b")


def test_committed_v1_fixtures_are_up_to_date(tmp_path):
    """Same check as CI: python -m evals.generator --v1 reproduces evals/fixtures/v1 byte for byte."""
    fresh = _generate(tmp_path / "fresh")
    committed = _files(FIXTURES_V1)
    assert sorted(fresh) == sorted(committed)
    stale = [name for name in fresh if fresh[name] != committed[name]]
    assert not stale, f"regenerate with: python -m evals.generator --v1  (stale: {stale[:10]})"


def test_different_seed_different_ledger(tmp_path):
    a = _generate(tmp_path / "a", seed=1)
    b = _generate(tmp_path / "b", seed=2)
    assert a["salaried/ledger.json"] != b["salaried/ledger.json"]
    assert a["family/totals.json"] != b["family/totals.json"]


def test_committed_size_stays_modest():
    total = sum(len(b) for b in _files(FIXTURES_V1).values())
    assert total < 7_000_000, total  # five personas
