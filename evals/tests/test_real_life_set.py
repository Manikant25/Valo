"""The real-life chat benchmark's set (#271): its truth helpers and the questions with their expected answers.

The set's shape is checked without tools-cli; with tools-cli built, the set must also match what
real_life_build writes today, so it follows the personas.
"""

from __future__ import annotations

from datetime import date

import pytest

from evals.generator.io import read_jsonl
from evals.harness import real_life_truth as T
from evals.harness.real_life_spec import ITEMS
from evals.harness.tools_cli import available
from evals.tests.helpers import EVALS_DIR, real_names_in

SET = EVALS_DIR / "sets" / "real_life.jsonl"


# --- truth helpers -------------------------------------------------------------------------


def test_periods_people_mean():
    today = date(2026, 12, 26)
    rolling, calendar_incl, finished = T.last_months(today, 6)
    assert (rolling.start, rolling.end) == (date(2026, 6, 27), today)
    assert (calendar_incl.start, calendar_incl.end) == (date(2026, 7, 1), today)
    assert (finished.start, finished.end) == (date(2026, 6, 1), date(2026, 11, 30))
    assert T.quarter(today, "last").start == date(2026, 7, 1) and T.quarter(today, "last").end == date(2026, 9, 30)
    assert T.financial_year(today).start == date(2026, 4, 1)
    assert T.named_month(today, "march", 2025).start == date(2025, 3, 1)
    assert T.named_month(today, "december").end == today
    weeks = T.last_weeks(today, 2)
    assert weeks[1].start == date(2026, 12, 7) and weeks[1].end == date(2026, 12, 20)


def test_spent_follows_the_spent_view_and_filters():
    rows = [
        {"id": "a", "date": "2026-12-02", "kind": "purchase", "direction": "debit", "category": "rent",
         "payee": "Landlord", "channel": "account", "currency": "INR", "home_minor": 1000, "spent_minor": 1000},
        {"id": "b", "date": "2026-12-05", "kind": "purchase", "direction": "debit", "category": "groceries",
         "payee": "QuickBasket", "channel": "credit_card", "currency": "INR", "home_minor": 300, "spent_minor": 300},
        {"id": "c", "date": "2026-12-06", "kind": "refund", "direction": "credit", "category": "groceries",
         "payee": "QuickBasket", "channel": "credit_card", "currency": "INR", "home_minor": 100, "spent_minor": -100},
        {"id": "d", "date": "2026-12-06", "kind": "internal_transfer", "direction": "debit", "category": "other",
         "payee": "Me", "channel": "account", "currency": "INR", "home_minor": 5000, "spent_minor": None},
    ]
    L = T.Ledger(date(2026, 12, 26), rows, {"this_month": {"start": "2026-12-01", "end": "2026-12-26"}})
    month = L.named("this_month")
    assert T.spent(L, month) == 1200
    assert T.spent(L, month, T.Filter(exclude_categories=("rent",))) == 200
    assert T.spent(L, month, T.Filter(payees=("quickbasket",))) == 200
    assert T.spent(L, month, T.Filter(weekends=True)) == 200  # 5 and 6 Dec 2026 are a weekend
    assert [r["id"] for r in T.spends(L, month)] == ["a", "b"]
    assert L.wire_of(month) == "this_month"


# --- the set -------------------------------------------------------------------------------


def test_the_set_covers_every_family_and_says_what_a_right_answer_needs():
    items = read_jsonl(SET)
    assert 150 <= len(items) <= 250
    assert len({i["id"] for i in items}) == len(items)
    assert [i["id"] for i in items] == [i.id for i in ITEMS], "rebuild: python3 -m evals.harness.real_life_build"
    families = {i["family"] for i in items}
    assert families == {"time", "statistics", "money_in", "filters", "comparisons", "accounts_plans", "follow_ups",
                        "controls"}
    for i in items:
        assert i["supported_today"] in {"yes", "partly", "no"}, i["id"]
        assert i["expected"]["kind"] in {"figure", "decline"}, i["id"]
        assert i["expected"]["kind"] == "decline" or i["expected"]["variants"], i["id"]
        assert i["language"] == "en" and all(t.isascii() for t in i["turns"]), i["id"]
        assert not any(real_names_in(t) for t in i["turns"]), i["id"]
    assert sum(len(i["turns"]) > 1 for i in items) >= 10, "follow-ups"
    assert sum(i["family"] == "controls" for i in items) >= 15
    phone = {i["turns"][0] for i in items if "phone" in i.get("tags", [])}
    assert phone == {
        "how much I spent in last 6 months", "what is my average spend weekwise",
        "what are my top 5 expenses this month", "show my spending by category this month as a table",
        "how much did i spend last month excluding rent", "how much will i spend by the end of this month",
        "when did i last pay the electricity bill",
    }


@pytest.mark.skipif(not available(), reason="tools-cli not built")
def test_the_set_matches_the_personas_today():
    from evals.harness.real_life_build import SET as BUILT, build, render
    from evals.harness.tools_cli import ToolsCli

    with ToolsCli() as cli:
        assert render(build(cli)) == BUILT.read_text(encoding="utf-8"), \
            "rebuild: python3 -m evals.harness.real_life_build"
