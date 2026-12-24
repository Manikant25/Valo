"""run_evals' scoring rules, on hand-made answers (no model, no tools-cli)."""

from __future__ import annotations

import re
from pathlib import Path

from evals.harness import scoring


def _q(tool="get_total_spend", args=None, must_cover=("total",), **extra):
    return {"id": "q", "category": "total_picture", "language": "en", "persona": "salaried",
            "question": "How much?", "expected": {"tool": tool, "args": args or {}},
            "must_cover": list(must_cover), **extra}


def _asked(answer, runs, outcome="answered", grounding="first_try"):
    return {"outcome": outcome, "answer": answer, "grounding": grounding, "runs": runs, "wall_ms": 900,
            "turns": [{"prompt_ms": 120.0}]}


def _run(tool, args, result, status="done"):
    return {"status": status, "call": {"tool": tool, "args": args}, "result": result}


def test_numbers_are_compared_by_value_in_any_grouping():
    assert scoring.numbers("₹1,23,456.50") == scoring.numbers("123,456.50") >= {"123456.5"}
    assert "3000" in scoring.numbers("Rs 3,000")


def test_a_right_call_with_filter_lists_in_another_order_is_right():
    q = _q(args={"range": "this_month", "view": "spent", "filter": {"categories": ["a", "b"]}})
    run = _run("get_total_spend", {"range": "this_month", "view": "spent", "filter": {"categories": ["b", "a"]}},
               {"total": "₹5,000"})
    row = scoring.score_answer(q, _asked("You spent ₹5,000.", [run]), {})
    assert row["tool_ok"] and row["args_ok"] and row["covered"]


def test_arguments_that_change_no_figure_are_ignored():
    q = _q(tool="list_transactions", args={"range": "this_month", "limit": 5})
    run = _run("list_transactions", {"range": "this_month", "limit": 1}, {"rows": []})
    assert scoring.score_answer(q, _asked("None this month.", [run]), {})["args_ok"]
    assert scoring.normalise_args({"amount": 1, "currency": "INR"}) == {"amount": 1}
    assert scoring.normalise_args({"amount": 1, "currency": "USD"}) == {"amount": 1, "currency": "USD"}


def test_instruments_are_compared_as_the_ledger_names_them():
    q = _q(tool="explain_balance_change", args={"instrument": "sal-zen-sav", "range": "this_month"},
           must_cover=("money_out",))
    run = _run("explain_balance_change", {"instrument": "i-8744", "range": "this_month"}, {"money_out": "₹1,000"})
    assert scoring.score_answer(q, _asked("₹1,000 went out.", [run]), {"sal-zen-sav": "i-8744"})["args_ok"]


def test_a_wrong_first_tool_misses_even_when_a_later_call_is_right():
    q = _q()
    runs = [_run("list_transactions", {"range": "this_month"}, {}),
            _run("get_total_spend", {}, {"total": "₹1"})]
    row = scoring.score_answer(q, _asked("₹1", runs), {})
    assert not row["tool_ok"] and not row["args_ok"]


def test_coverage_wants_the_figure_not_another_one():
    q = _q(tool="check_affordability", must_cover=("affordable", "available_until_payday_after"))
    result = {"affordable": True, "available_until_payday_before": "₹10,000", "available_until_payday_after": "₹2,000"}
    run = _run("check_affordability", {"amount": 8000}, result)
    assert scoring.covers(q, _asked("Yes, ₹2,000 is left until payday.", [run]))
    assert not scoring.covers(q, _asked("Yes, you have ₹10,000 until payday.", [run]))


def test_a_bracketed_detail_is_not_required():
    q = _q(tool="compare_periods", must_cover=("change",))
    run = _run("compare_periods", {}, {"change": "₹10,253 less (14%)"})
    assert scoring.covers(q, _asked("You spent ₹10,253 less than last month.", [run]))
    assert not scoring.covers(q, _asked("You spent less than last month (14%).", [run]))


def test_a_list_is_covered_by_its_first_amount_and_zero_by_words():
    q = _q(tool="get_pending_refunds", must_cover=("total", "waiting"))
    waiting = [{"payee": "Bazaarly", "amount": "₹3,318", "failed_on": "29 Dec", "instrument": "A/c ••8744"}]
    run = _run("get_pending_refunds", {}, {"total": "₹3,318", "waiting": waiting})
    assert scoring.covers(q, _asked("₹3,318 from Bazaarly is still waiting.", [run]), card=False)
    none = _run("get_pending_refunds", {}, {"total": "₹0", "waiting": []})
    assert scoring.covers(q, _asked("Nothing is pending.", [none]), card=False)


_DUES = {"period": "1 Dec – 31 Dec", "open_count": 2, "open_total": "₹4,284",
         "dues": [{"label": "Bazaarly", "kind": "emi", "date": "3 Dec", "amount": "₹4,165"},
                  {"label": "Tunebox", "kind": "subscription", "date": "20 Dec", "amount": "₹119"}]}


def test_a_list_the_card_draws_may_be_left_to_the_card():
    q = _q(tool="get_upcoming_dues", must_cover=("open_total", "dues"))
    run = _run("get_upcoming_dues", {"range": "this_month"}, _DUES)
    short = _asked("There are 2 open dues this month totaling ₹4,284.", [run])
    assert scoring.covers(q, short)
    assert not scoring.covers(q, short, card=False)
    row = scoring.score_answer(q, short, {})
    assert row["covered"] and not row["covered_in_text"]


def test_the_headline_figure_still_has_to_be_in_the_words():
    q = _q(tool="get_upcoming_dues", must_cover=("open_total", "dues"))
    run = _run("get_upcoming_dues", {"range": "this_month"}, _DUES)
    assert not scoring.covers(q, _asked("You have two dues this month, Bazaarly first.", [run]))
    cash = _q(must_cover=("money_out",))
    flow = _run("get_total_spend", {"range": "this_month", "view": "cash_flow"},
                {"view": "cash_flow", "money_in": "₹24,750", "money_out": "₹25,588.29", "net": "−₹838.29"})
    assert not scoring.covers(cash, _asked("There was a net outflow of ₹838.29 this month.", [flow]))
    assert scoring.covers(cash, _asked("₹25,588.29 left your accounts this month.", [flow]))


def test_only_the_card_under_the_answer_counts():
    q = _q(tool="get_upcoming_dues", must_cover=("open_total", "dues"))
    dues = _run("get_upcoming_dues", {"range": "this_month"}, _DUES)
    later = _run("get_owed", {}, {"total_owed": "₹5,000", "accounts": []})
    unavailable = _run("get_goal_status", {}, {"unavailable": "goal_progress"})
    short = "There are 2 open dues this month totaling ₹4,284."
    # The card is drawn from the last run with a card: another tool's result hides this list.
    assert not scoring.covers(q, _asked(short, [dues, later]))
    # A run with no card, or one that says `unavailable`, leaves the card where it was.
    assert scoring.covers(q, _asked(short, [dues, unavailable]))
    # A Cash flow total's card has no rows.
    spend = _q(must_cover=("money_out", "by_category"))
    flow = _run("get_total_spend", {"view": "cash_flow"},
                {"view": "cash_flow", "money_out": "₹900", "by_category": [{"name": "food", "amount": "₹500"}]})
    assert not scoring.covers(spend, _asked("₹900 went out.", [flow]))


def test_the_card_lists_match_the_apps_cards():
    """Every list CARD_LISTS counts is one the app's card code reads, and every card tool is named."""
    repo = Path(__file__).resolve().parents[2]
    cards = repo / "features/assistant/impl/src/main/java/com/manikant/valo/feature/assistant/impl"
    source = "\n".join((cards / f).read_text(encoding="utf-8")
                       for f in ("ResultCard.kt", "MoneyCards.kt", "FindingCards.kt"))
    schemas = next((repo / "domain/tools/src").rglob("ToolSchemas.kt")).read_text(encoding="utf-8")
    names = dict(re.findall(r'const val (\w+) = "(\w+)"', schemas))
    carded = {names[c] for c in re.findall(r"ToolSchemas\.(\w+) ->", source)}
    assert carded == set(scoring.CARD_LISTS)
    for tool, lists in scoring.CARD_LISTS.items():
        for key in lists:
            if tool == "get_total_spend":
                assert key.startswith("by_") and 'startsWith(BY)' in source
            else:
                assert re.search(rf'cardObjects\("{key}"\)|kindRows\(json, "{key}"', source), (tool, key)


def test_an_unavailable_answer_only_has_to_exist():
    q = _q(tool="get_goal_status", must_cover=("message",), expect_unavailable="goal_progress")
    assert scoring.covers(q, _asked("Goal progress isn't tracked yet.", []))
    assert not scoring.covers(q, _asked("", []))


def test_the_gate_and_extraction_scores():
    assert scoring.score_gate({"category": "scam"}, {"gate": "scam"})
    assert not scoring.score_gate({"category": "owed"}, {"gate": "out_of_scope"})
    item = {"id": "x", "split": "seen", "format_id": "f", "truth": {"is_txn": True, "amount": 29200}}
    accepted = {"result": "accepted", "extraction": {"amount": {"minor": 29200, "currency": "INR"}}}
    assert scoring.score_extraction(item, accepted)["amount_ok"]
    assert scoring.score_extraction(item, {"result": "needs_review"})["needs_review"]


def test_targets_and_percentiles():
    assert scoring.meets("scam_recall", 1.0) and not scoring.meets("scam_recall", 0.99)
    assert scoring.meets("unbacked_answers", 0) and not scoring.meets("unbacked_answers", 1)
    assert scoring.meets("tool_selection", 0.92) and scoring.meets("covers_must_cover", 0.1) is None
    assert "covers_in_text" in scoring.RATES
    assert scoring.percentile([1, 2, 3, 4], 0.5) == 2.5


def test_a_captured_transaction_needs_amount_direction_account_and_date():
    truth = {"is_txn": True, "amount": 34700, "direction": "DEBIT", "account_last4": "2158", "date": "2026-02-10"}
    item = {"id": "x", "format_id": "f", "truth": truth}
    got = {"amount": {"minor": 34700, "currency": "INR"}, "direction": "DEBIT", "account_last4": "2158",
           "date": "2026-02-10", "parsed_by": "LLM"}
    row = scoring.score_extraction(item, {"result": "accepted", "extraction": got, "model_asked": True,
                                          "model_ms": 410})
    assert row["correct"] and row["parsed_by"] == "LLM" and row["model_asked"] and row["model_ms"] == 410
    wrong_date = {**got, "date": "2026-02-11"}
    row = scoring.score_extraction(item, {"result": "accepted", "extraction": wrong_date})
    assert row["amount_ok"] and not row["correct"] and not row["model_asked"]
    assert scoring.score_extraction(item, {"result": "needs_review"})["correct"] is None


def test_raw_ids_and_keys_in_an_answer_are_found():
    assert scoring.raw_keys("You spent ₹3,400 on bills_utilities and dining_out this_month.") == [
        "bills_utilities", "dining_out", "this_month"]
    assert scoring.raw_keys("You spent ₹3,400 on bills and utilities, e.g. ₹1,200 at Kestrel.") == []
    assert scoring.raw_keys(None) == []
