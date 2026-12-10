from __future__ import annotations

from pathlib import Path

from evals.generator.build import DEFAULT_DAYS, DEFAULT_SEED, DEFAULT_START, write_fixtures
from evals.tests.helpers import FIXTURES


def _files(root: Path, *, skip: str | None = None) -> dict[str, bytes]:
    out = {}
    for p in sorted(root.rglob("*")):
        rel = p.relative_to(root)
        if p.is_file() and not (skip and rel.parts[0] == skip):
            out[rel.as_posix()] = p.read_bytes()
    return out


def _generate(out: Path, seed: int = DEFAULT_SEED) -> dict[str, bytes]:
    write_fixtures(out, seed=seed, days=DEFAULT_DAYS, start=DEFAULT_START, extraction_out=out / "extraction")
    return _files(out)


def test_same_seed_same_bytes(tmp_path):
    a = _generate(tmp_path / "a")
    b = _generate(tmp_path / "b")
    assert a == b


def test_committed_fixtures_are_up_to_date(tmp_path):
    """Same check as CI: regenerating with the canonical arguments reproduces
    the committed fixtures byte for byte."""
    fresh = _generate(tmp_path / "fresh")
    committed = _files(FIXTURES, skip="v1")
    assert sorted(fresh) == sorted(committed)
    stale = [name for name in fresh if fresh[name] != committed[name]]
    assert not stale, f"regenerate with: python -m evals.generator --extraction-set  (stale: {stale})"


def test_different_seed_different_ledger(tmp_path):
    a = _generate(tmp_path / "a", seed=1)
    b = _generate(tmp_path / "b", seed=2)
    assert a["salaried/ledger.json"] != b["salaried/ledger.json"]
