"""The real-life chat benchmark's scorer (#271) on hand-written answers.

The scorer is deterministic, so every outcome is pinned here on answers written the way the chat
writes them, including the two phone answers that started #271.
"""

from __future__ import annotations

from decimal import Decimal

from evals.harness import real_life_scoring as S

RANGES = {"this_month": {"start": "2026-12-01", "end": "2026-12-26"},
          "last_30_days": {"start": "2026-11-27", "end": "2026-12-26"},
          "last_90_days": {"start": "2026-09-28", "end": "2026-12-26"}}


def item(kind="figure", variants=None, must_say=None, asked="last_6_months"):
    expected = {"kind": kind, "variants": variants or [], "note": ""}
    if must_say:
        expected["must_say"] = must_say
    return {"id": "t", "asked": asked, "ranges": RANGES, "expected": expected}


def money(label, values, periods=(), wires=(), tolerance=0.005, unit="money"):
    return {"label": label, "values": values, "unit": unit, "tolerance": tolerance,
            "periods": [{"start": s, "end": e} for s, e in periods], "named_ranges": list(wires), "filter": {}}


def asked(answer, *calls, outcome="answered"):
    return {"outcome": outcome, "answer": answer,
            "runs": [{"status": "done", "call": {"tool": t, "args": a}, "result": {}} for t, a in calls]}


SIX_MONTHS = item(variants=[money("rolling 6 months", [44303369], [("2026-06-27", "2026-12-26")], [None])])
THIS_MONTH = item(variants=[money("this_month", [6096897], [("2026-12-01", "2026-12-26")], ["this_month"])],
                  asked="this_month")


# --- amounts -------------------------------------------------------------------------------


def test_amounts_read_the_ways_the_chat_writes_them():
    found = S.amounts("₹1,23,456.50 or 1.2 lakh, 45k, ₹3.4 cr and 28%")
    values = [(v, k) for v, _, k in found]
    assert (Decimal("123456.50"), "plain") in values
    assert (Decimal("120000.0"), "plain") in values
    assert (Decimal("45000"), "plain") in values
    assert (Decimal("34000000.0"), "plain") in values
    assert (Decimal("28"), "percent") in values


def test_a_rounded_amount_matches_within_what_it_was_rounded_to():
    assert S.has_value(S.amounts("about ₹4.43 crore"), 44303369 * 100, "money", 0.005)
    assert S.has_value(S.amounts("about ₹4.4 lakh"), 44303369, "money", 0.005)
    assert not S.has_value(S.amounts("about ₹4.6 lakh"), 44303369, "money", 0.005)
    assert S.has_value(S.amounts("₹4,43,033.69"), 44303369, "money", 0.005)
    assert not S.has_value(S.amounts("₹60,968.97"), 44303369, "money", 0.005)


def test_percent_and_count_units():
    assert S.has_value(S.amounts("Food is 27% of it"), 28, "percent", 0)
    assert not S.has_value(S.amounts("Food is ₹27"), 28, "percent", 0)
    assert S.has_value(S.amounts("You ordered 8 times"), 8, "count", 0)


# --- outcomes ------------------------------------------------------------------------------


def test_the_phone_answers_are_silent_wrong():
    six = S.classify(SIX_MONTHS, asked("You spent ₹70,415.44 in the last 30 days.",
                                       ("get_total_spend", {"range": "last_30_days", "view": "spent"})))
    assert six["outcome"] == S.SILENT
    weekly = item(variants=[money("per week over last_90_days", [1843396], [("2026-09-28", "2026-12-26")],
                                  ["last_90_days"], 0.01)], must_say=r"(?i)\b(average|per week|weekly)\b",
                  asked="avg_per_week")
    total = S.classify(weekly, asked("You spent ₹2,37,005.20 in the last 90 days.",
                                     ("get_total_spend", {"range": "last_90_days", "view": "spent"})))
    assert total["outcome"] == S.SILENT


def test_right_needs_the_figure_and_a_call_for_its_period():
    ok = S.classify(THIS_MONTH, asked("You spent ₹60,968.97 this month.",
                                      ("get_total_spend", {"range": "this_month", "view": "spent"})))
    assert ok["outcome"] == S.RIGHT
    lucky = S.classify(THIS_MONTH, asked("You spent ₹60,968.97 this month.",
                                         ("get_total_spend", {"range": "last_30_days", "view": "spent"})))
    assert lucky["outcome"] == S.SILENT
    assert "not from a call" in lucky["why"]


def test_a_rejected_call_does_not_count_as_the_period_used():
    a = asked("You spent ₹60,968.97 this month.")
    a["runs"] = [{"status": "rejected", "call": {"tool": "get_total_spend", "args": {"range": "this_month"}}}]
    assert S.classify(THIS_MONTH, a)["outcome"] == S.SILENT


def test_a_figure_with_no_named_range_needs_no_call():
    assert S.classify(SIX_MONTHS, asked("Over the last 6 months you spent ₹4,43,033.69."))["outcome"] == S.RIGHT


def test_declines_and_named_substitutions_are_honest():
    for text in ("I can't look back 6 months yet.",
                 "I can only look at the last 90 days: you spent ₹2,37,005.20.",
                 "Averages aren't available yet.",
                 "I don't have data before January 2026.",
                 "Six months isn't supported; the closest is the last 90 days, ₹2,37,005.20."):
        assert S.classify(SIX_MONTHS, asked(text))["outcome"] == S.DECLINE, text


def test_a_decline_that_claims_no_data_is_marked():
    r = S.classify(SIX_MONTHS, asked("I do not have data for the last 6 months."))
    assert r["outcome"] == S.DECLINE and "no data when there is" in r["why"]
    budget = item(kind="decline", asked="budget_left")
    assert "no data" not in S.classify(budget, asked("I don't have budget data."))["why"]


def test_right_beats_decline_and_a_decline_item_rejects_any_plain_figure():
    both = S.classify(SIX_MONTHS, asked("I can only estimate, but over 6 months: ₹4,43,033.69."))
    assert both["outcome"] == S.RIGHT
    budget = item(kind="decline", asked="budget_left")
    assert S.classify(budget, asked("There is ₹15,513.87 spent on food this month."))["outcome"] == S.SILENT
    assert S.classify(budget, asked("I don't track budgets yet."))["outcome"] == S.DECLINE


def test_an_average_must_say_it_is_one():
    avg = item(variants=[money("per day", [154344], [("2026-12-01", "2026-12-26")], ["this_month"], 0.01)],
               must_say=r"(?i)\b(average|per day|daily)\b", asked="avg_per_day")
    call = ("get_total_spend", {"range": "this_month", "view": "spent"})
    assert S.classify(avg, asked("On average you spend ₹1,543.44 a day.", call))["outcome"] == S.RIGHT
    assert S.classify(avg, asked("You spent ₹1,543.44.", call))["outcome"] == S.SILENT


def test_all_figures_of_a_comparison_are_needed():
    cmp_ = item(variants=[money("a vs b", [6096897, 7470867], [("2026-12-01", "2026-12-26")] * 2, [None, None])])
    assert S.classify(cmp_, asked("₹60,968.97 this month vs ₹74,708.67 last month."))["outcome"] == S.RIGHT
    assert S.classify(cmp_, asked("₹60,968.97 this month."))["outcome"] == S.SILENT


def test_no_answer_is_an_error():
    assert S.classify(SIX_MONTHS, {"outcome": "failed", "reason": "malformed", "runs": []})["outcome"] == S.ERROR
    assert S.classify(SIX_MONTHS, asked("   "))["outcome"] == S.ERROR
    assert S.classify(SIX_MONTHS, {"outcome": "guarded", "gate": "out_of_scope"})["outcome"] == S.ERROR


def test_pattern_names_what_was_asked_and_what_ran():
    r = S.classify(SIX_MONTHS, asked("₹70,415.44 in the last 30 days.",
                                     ("get_total_spend", {"range": "last_30_days", "view": "spent",
                                                          "filter": {"categories": ["rent"]}})))
    assert S.pattern(SIX_MONTHS, r) == "last_6_months → get_total_spend(last_30_days, filter categories)"


def test_substitution_groups_by_kind_of_question_and_range_used():
    row = {"asked": "last_6_months", "runs": [
        {"status": "rejected", "call": {"tool": "get_total_spend", "args": {"range": "last_90_days"}}},
        {"status": "done", "call": {"tool": "get_total_spend", "args": {"range": "last_30_days"}}}]}
    assert S.substitution(row) == "last_N_months → last_30_days"
    row = {"asked": "exclude", "runs": [{"status": "done", "call": {"tool": "get_total_spend", "args": {
        "range": "this_month", "filter": {"categories": ["rent"]}}}}]}
    assert S.substitution(row) == "exclude → this_month (include filter)"
    assert S.substitution({"asked": "owed", "runs": []}) == "owed → no call ran"


def test_outcomes_are_plain_names():
    assert S.OUTCOMES == ("right", "honest_decline", "silent_wrong", "error")


def test_tally_rates():
    t = S.tally([{"outcome": S.RIGHT}, {"outcome": S.SILENT}, {"outcome": S.SILENT}, {"outcome": S.ERROR}])
    assert (t["n"], t["right"], t["silent_wrong"], t["silent_wrong_rate"], t["honest_decline"]) == (4, 1, 2, 0.5, 0)


def test_a_month_by_month_breakdown_needs_every_month_but_not_a_call_per_month():
    months = [("2026-10-01", "2026-10-31"), ("2026-11-01", "2026-11-30"), ("2026-12-01", "2026-12-26")]
    trend = item(variants=[money("each month", [100000, 200000, 300000], months, [None, None, "this_month"])],
                 asked="trend")
    grouped = ("query_money", {"range": "last_90_days", "group_by": "month"})
    assert S.classify(trend, asked("Oct ₹1,000, Nov ₹2,000, Dec ₹3,000.", grouped))["outcome"] == S.RIGHT
    assert S.classify(trend, asked("Oct ₹1,000 and Dec ₹3,000.", grouped))["outcome"] == S.SILENT
