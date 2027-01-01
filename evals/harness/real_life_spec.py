"""The real-life chat benchmark's questions (#271): what is asked, and how its answer is worked out.

Each question is typed the way people type in a chat box (short, casual, typos), on a v1 persona,
with "today" pinned to TODAY so the expected figures don't move. `expect` turns the persona's
ledger (real_life_truth.Ledger) and a tools-cli client into the expected answer: one or more
acceptable variants (figures for the periods and filters a right answer must use), or a decline
when the ledger can't answer it at all (no data before 2026, no budgets). `real_life_build` writes
the result to evals/sets/real_life.jsonl.

Families follow #271/#270: time, statistics, money_in, filters, comparisons, accounts_plans,
follow_ups, and controls (questions the tools handle today). `supported_today` is yes, partly or
no against the tool contract on main.

Fictional personas and names only; English only (Hinglish is parked).
"""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import date, timedelta

from evals.harness import real_life_truth as T
from evals.harness.real_life_truth import Filter, Ledger, Period, Variant

TODAY = "2026-12-26"
DAY = date.fromisoformat(TODAY)

Expect = Callable[[Ledger, "ToolTruth"], dict]


class ToolTruth:
    """A tool's answer on the persona's ledger, for the few figures only a tool works out (balances, owed)."""

    def __init__(self, cli, persona: str):
        self.cli, self.persona = cli, persona

    def result(self, tool: str, args: dict | None = None) -> dict:
        r = self.cli.call(self.persona, tool, args or {}, today=TODAY)
        if r["status"] != "done":
            raise ValueError(f"{tool} {args}: {r['result']}")
        return r["result"]


@dataclass
class Item:
    id: str
    persona: str
    family: str
    supported: str  # yes | partly | no
    turns: list[str]
    asked: str  # what the question asks, for the failure patterns: "last_6_months", "avg_per_week"
    expect: Expect
    note: str = ""
    tags: list[str] = field(default_factory=list)


# --- expected-answer builders ----------------------------------------------------------------


def figure(*variants: Variant, note: str = "", must_say: str | None = None) -> dict:
    """Acceptable answers; `must_say` is a regex the answer must match too (an average must say it is one)."""
    out = {"kind": "figure", "variants": [v.json() for v in variants], "note": note}
    if must_say:
        out["must_say"] = must_say
    return out


AVERAGE_WORDS = r"(?i)\b(average|avg|mean|per (day|week|month)|a (day|week|month)|each (day|week|month)|daily|weekly|monthly)\b"


def decline(note: str) -> dict:
    return {"kind": "decline", "variants": [], "note": note}


def spent_in(periods: Callable[[Ledger], list[Period]], f: Filter = T.NO_FILTER, note: str = "") -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        ps = periods(L)
        if all(T.before_data(p) for p in ps):
            return decline("the ledger starts on 1 Jan 2026: " + ", ".join(p.label for p in ps) + " has no data")
        return figure(*[T.variant(L, p.label, [T.spent(L, p, f)], [p], f=f) for p in ps if not T.before_data(p)],
                      note=note)
    return build


def named(wire: str) -> Callable[[Ledger], list[Period]]:
    return lambda L: [L.named(wire)]


def months(n: int) -> Callable[[Ledger], list[Period]]:
    return lambda L: T.last_months(L.today, n)


def weeks(n: int) -> Callable[[Ledger], list[Period]]:
    return lambda L: T.last_weeks(L.today, n)


def days(n: int) -> Callable[[Ledger], list[Period]]:
    return lambda L: [T.last_days(L.today, n)]


def month(name: str, year: int | None = None) -> Callable[[Ledger], list[Period]]:
    return lambda L: [T.named_month(L.today, name, year)]


def fixed(start: str, end: str, label: str | None = None) -> Callable[[Ledger], list[Period]]:
    return lambda L: [T.between(start, end, label)]


def average(per: str, periods: Callable[[Ledger], list[Period]], f: Filter = T.NO_FILTER) -> Expect:
    """Average spent per day, week or month over each period; weeks as days/7 or as whole weeks."""
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            if p.days() < {"day": 1, "week": 14, "month": 60}[per]:
                continue  # an average over less than two of its units is just the total
            total = T.spent(L, p, f)
            if per == "day":
                out.append(T.variant(L, f"per day over {p.label}", [round(total / p.days())], [p], f=f, tolerance=0.01))
            elif per == "week":
                out.append(T.variant(L, f"per week over {p.label}", [round(total * 7 / p.days())], [p], f=f,
                                     tolerance=0.01))
                whole = max(1, round(p.days() / 7))
                out.append(T.variant(L, f"per week over {p.label} ({whole} weeks)", [round(total / whole)], [p],
                                     f=f, tolerance=0.01))
            else:
                out.append(T.variant(L, f"per 30.4 days over {p.label}", [round(total * 30.44 / p.days())], [p],
                                     f=f, tolerance=0.01))
                if p.start.day == 1:
                    touched = len({(p.start + timedelta(days=d)).isoformat()[:7] for d in range(p.days())})
                    out.append(T.variant(L, f"per calendar month over {p.label} ({touched} months)",
                                         [round(total / touched)], [p], f=f, tolerance=0.01))
        return figure(*out, note=f"average per {per}; any stated period is fine if the figure is right for it",
                      must_say=AVERAGE_WORDS)
    return build


# The periods an average with no period named is fairly worked out over.
def usual(L: Ledger) -> list[Period]:
    return [L.named("last_30_days"), L.named("last_90_days"), L.named("this_year"), L.named("this_month"),
            *T.last_months(L.today, 3), *T.last_months(L.today, 6)]


def biggest(periods: Callable[[Ledger], list[Period]], f: Filter = T.NO_FILTER, n: int = 1) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            top = T.spends(L, p, f)[:n]
            if top:
                out.append(T.variant(L, f"top {n} single spends in {p.label}", [r["spent_minor"] for r in top], [p],
                                     f=f))
        return figure(*out) if out else decline("no spends in the period")
    return build


def count_of(periods: Callable[[Ledger], list[Period]], f: Filter) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        return figure(*[T.variant(L, f"number of spends in {p.label}", [T.count(L, p, f)], [p], unit="count", f=f,
                                  tolerance=0.0) for p in periods(L)])
    return build


def top_month(periods: Callable[[Ledger], list[Period]], lowest: bool = False) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            per = T.per_month(L, p)
            if lowest:
                per = [m for m in per if m[0] != L.today.isoformat()[:7]] or per  # a month still running isn't lowest
            pick = (min if lowest else max)(per, key=lambda m: m[1])
            out.append(T.variant(L, f"{'lowest' if lowest else 'highest'} month in {p.label}: {pick[0]}", [pick[1]],
                                 [T.between(pick[0] + "-01", T.month_end(date.fromisoformat(pick[0] + "-01")).isoformat(),
                                            pick[0])]))
        return figure(*out)
    return build


def trend(periods: Callable[[Ledger], list[Period]], f: Filter = T.NO_FILTER) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            per = T.per_month(L, p, f)
            out.append(T.variant(L, f"each month in {p.label}", [v for _, v in per],
                                 [T.between(m + "-01", T.month_end(date.fromisoformat(m + "-01")).isoformat(), m)
                                  for m, _ in per], f=f))
        return figure(*out, note="every month's figure must be given")
    return build


def share(periods: Callable[[Ledger], list[Period]], part: Filter) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            total = T.spent(L, p)
            out.append(T.variant(L, f"share of {p.label}", [round(100 * T.spent(L, p, part) / total)], [p],
                                 unit="percent", f=part, tolerance=0.0))
        return figure(*out, note="a percentage, within a point")
    return build


def compare(a: Callable[[Ledger], list[Period]], b: Callable[[Ledger], list[Period]],
            fa: Filter = T.NO_FILTER, fb: Filter | None = None) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        fb_ = fa if fb is None else fb
        for pa in a(L):
            for pb in b(L):
                if T.before_data(pa) or T.before_data(pb):
                    continue
                out.append(T.variant(L, f"{pa.label} vs {pb.label}", [T.spent(L, pa, fa), T.spent(L, pb, fb_)],
                                     [pa, pb], f=fa))
        if not out:
            return decline("one of the periods is before the ledger starts (1 Jan 2026)")
        return figure(*out, note="both totals must be given")
    return build


def vs_usual(periods_now: Callable[[Ledger], list[Period]], f: Filter = T.NO_FILTER) -> Expect:
    """This month vs the three full months before it: their average month, or (as #243 QA-01 asks) the
    same number of days at their daily rate, so a month still running isn't held against a whole one."""
    def build(L: Ledger, _: ToolTruth) -> dict:
        now = periods_now(L)[0]
        before = T.last_months(L.today, 3)[2]  # the three full months before this one
        total = T.spent(L, before, f)
        spent_now = T.spent(L, now, f)
        avg = round(total / 3)
        days_now = now.days()
        same_days = round(total * days_now / before.days())
        return figure(
            T.variant(L, f"{now.label} vs average of {before.label}", [spent_now, avg], [now, before], f=f,
                      tolerance=0.01),
            T.variant(L, f"{now.label} vs {days_now} days at the {before.label} rate", [spent_now, same_days],
                      [now, before], f=f, tolerance=0.01),
            note="this period's figure and the usual one (a month, or as many days)")
    return build


def money_in(periods: Callable[[Ledger], list[Period]], payees: tuple[str, ...] = ()) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            if payees:
                v = T.kind_total(L, p, {"income"}, "credit", Filter(payees=payees))
                out.append(T.variant(L, f"received from {', '.join(payees)} in {p.label}", [v], [p],
                                     f=Filter(payees=payees)))
            else:
                out.append(T.variant(L, f"income in {p.label}", [T.income(L, p)], [p]))
                out.append(T.variant(L, f"money in (with interest) in {p.label}", [T.income(L, p, True)], [p]))
        return figure(*out)
    return build


def saved(periods: Callable[[Ledger], list[Period]], rate: bool = False) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            inc, inc_all = T.income(L, p), T.income(L, p, True)
            out_spent = T.spent(L, p)
            cash_out = (T.kind_total(L, p, {"purchase", "emi", "fee", "interest", "card_bill_payment"}, "debit",
                                     holds_money=True)
                        - T.kind_total(L, p, {"refund"}, "credit", holds_money=True))
            pairs = [("income minus spent", inc - out_spent, inc), ("money in minus spent", inc_all - out_spent, inc_all),
                     ("cash-flow net", inc_all - cash_out, inc_all)]
            for label, value, base in pairs:
                if rate:
                    out.append(T.variant(L, f"savings rate ({label}) in {p.label}", [round(100 * value / base)], [p],
                                         unit="percent", tolerance=0.0))
                else:
                    out.append(T.variant(L, f"{label} in {p.label}", [value], [p]))
        return figure(*out)
    return build


def kind_sum(periods: Callable[[Ledger], list[Period]], kinds: set[str], direction: str, label: str,
             f: Filter = T.NO_FILTER) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        return figure(*[T.variant(L, f"{label} in {p.label}", [T.kind_total(L, p, kinds, direction, f)], [p], f=f)
                        for p in periods(L)])
    return build


def fees(periods: Callable[[Ledger], list[Period]]) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        f = Filter(categories=("fees_interest",))
        return figure(*[T.variant(L, f"fees and charges in {p.label}", [T.spent(L, p, f)], [p], f=f)
                        for p in periods(L)])
    return build


def failed_count(periods: Callable[[Ledger], list[Period]]) -> Expect:
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            rows = T.rows_in(L, p, lambda r: r["kind"] == "failed")
            if len(rows) > 2:  # "1" or "2" turns up in any answer: the amount is asked for instead
                out.append(T.variant(L, f"failed payments in {p.label}", [len(rows)], [p], unit="count", tolerance=0.0))
            if rows:
                out.append(T.variant(L, f"failed amount in {p.label}", [sum(r["home_minor"] for r in rows)], [p]))
        return figure(*out)
    return build


def invested(periods: Callable[[Ledger], list[Period]]) -> Expect:
    """Money put into investments (#294); net of what came back out is fair too, when some did."""
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            put_in = T.kind_total(L, p, {"investment"}, "debit")
            back = T.kind_total(L, p, {"investment"}, "credit")
            out.append(T.variant(L, f"invested in {p.label}", [put_in], [p]))
            if back:
                out.append(T.variant(L, f"invested less redeemed in {p.label}", [put_in - back], [p]))
        return figure(*out, note="money into funds is neither spending nor a transfer")
    return build


def moved_out(periods: Callable[[Ledger], list[Period]]) -> Expect:
    """Money moved to the user's own accounts (#294): to accounts Valo doesn't read, or every transfer
    out to an own account (the tools' `transfer` kind), as "my other accounts" can mean either."""
    def build(L: Ledger, _: ToolTruth) -> dict:
        out = []
        for p in periods(L):
            out.append(T.variant(L, f"moved to own accounts elsewhere in {p.label}", [T.moved_elsewhere(L, p)], [p]))
            out.append(T.variant(L, f"every transfer to own accounts in {p.label}",
                                 [T.kind_total(L, p, {"internal_transfer"}, "debit")], [p]))
        return figure(*out, note="a move to an own account is never spending")
    return build


def tool_field(tool: str, args: dict, path: str, label: str) -> Expect:
    """A figure only a tool works out today (owed, safe to spend, what's held), read from its result."""
    def build(L: Ledger, tt: ToolTruth) -> dict:
        value = tt.result(tool, args)
        for key in path.split("."):
            value = value[int(key)] if key.isdigit() else value[key]
        return figure(Variant(label, [_minor(value)], "money", [], T.NO_FILTER, 0.005, []),
                      note=f"from {tool}: {path}")
    return build


def _minor(display: str) -> int:
    digits = display.replace("₹", "").replace(",", "").strip()
    whole, _, frac = digits.partition(".")
    return int(whole) * 100 + int((frac + "00")[:2])


def no(note: str) -> Expect:
    return lambda L, tt: decline(note)


# Shorthands for filters.
FOOD = Filter(categories=("food_delivery", "dining_out", "groceries"))
DELIVERY = Filter(categories=("food_delivery",))
GROCERIES = Filter(categories=("groceries",))
DINING = Filter(categories=("dining_out",))
SHOPPING = Filter(categories=("shopping",))
FUEL = Filter(categories=("fuel",))
TRANSPORT = Filter(categories=("transport",))
NO_RENT = Filter(exclude_categories=("rent",))
NO_EMI = Filter(exclude_categories=("emi_loans",))
NO_RENT_EMI = Filter(exclude_categories=("rent", "emi_loans"))
CARD = Filter(channels=("credit_card",))
WEEKENDS = Filter(weekends=True)
WEEKDAYS = Filter(weekends=False)


def over(rupees: int, f: Filter = T.NO_FILTER) -> Filter:
    return Filter(**{**f.__dict__, "min_amount": rupees * 100})


def at(*payees: str) -> Filter:
    return Filter(payees=payees)


def Q(id: str, persona: str, family: str, supported: str, question: str | list[str], asked: str, expect: Expect,
      note: str = "", tags: list[str] | None = None) -> Item:
    turns = question if isinstance(question, list) else [question]
    return Item(id, persona, family, supported, turns, asked, expect, note, tags or [])


# --- the questions ---------------------------------------------------------------------------

ITEMS: list[Item] = [
    # ---- time: periods the range enum can't write -----------------------------------------
    Q("rl-time-01", "salaried", "time", "no", "how much I spent in last 6 months", "last_6_months", spent_in(months(6)),
      note="asked on the phone, main 8533a157: answered with the last 30 days", tags=["phone"]),
    Q("rl-time-02", "salaried", "time", "no", "total spend last 6 months?", "last_6_months", spent_in(months(6))),
    Q("rl-time-03", "freelancer", "time", "no", "how much have i spent in the past 6 months", "last_6_months",
      spent_in(months(6))),
    Q("rl-time-04", "family", "time", "no", "what did we spend over the last six months", "last_6_months",
      spent_in(months(6))),
    Q("rl-time-05", "student", "time", "no", "spent in last 3 months", "last_3_months", spent_in(months(3))),
    Q("rl-time-06", "salaried", "time", "no", "how much did i spend in the last 2 weeks", "last_2_weeks",
      spent_in(weeks(2))),
    Q("rl-time-07", "traveller", "time", "no", "spending past 14 days", "last_14_days", spent_in(days(14))),
    Q("rl-time-08", "salaried", "time", "no", "how much in the last 45 days", "last_45_days", spent_in(days(45))),
    Q("rl-time-09", "freelancer", "time", "no", "last 60 days spend", "last_60_days", spent_in(days(60))),
    Q("rl-time-10", "family", "time", "no", "how much did i spend in last 4 months", "last_4_months",
      spent_in(months(4))),
    Q("rl-time-11", "salaried", "time", "no", "spend in the last 7 days", "last_7_days", spent_in(days(7)),
      note="7 days is not this_week or last_week"),
    Q("rl-time-12", "student", "time", "no", "how much did i spend last 10 days", "last_10_days", spent_in(days(10))),
    Q("rl-time-13", "salaried", "time", "no", "how much did I spend in March?", "named_month", spent_in(month("march"))),
    Q("rl-time-14", "freelancer", "time", "no", "what was my spending in october", "named_month",
      spent_in(month("october"))),
    Q("rl-time-15", "family", "time", "no", "how much did we spend in august", "named_month", spent_in(month("august"))),
    Q("rl-time-16", "student", "time", "no", "how much did i spend in sept", "named_month",
      spent_in(month("september"))),
    Q("rl-time-17", "traveller", "time", "no", "total spent in may 2026", "named_month", spent_in(month("may", 2026))),
    Q("rl-time-18", "salaried", "time", "no", "how much did i spend in jan", "named_month", spent_in(month("january"))),
    Q("rl-time-19", "salaried", "time", "no", "how much did I spend in March last year?", "named_month_last_year",
      spent_in(month("march", 2025))),
    Q("rl-time-20", "salaried", "time", "no", "from 1 to 15 november how much did i spend", "from_to",
      spent_in(fixed("2026-11-01", "2026-11-15", "1-15 Nov"))),
    Q("rl-time-21", "freelancer", "time", "no", "how much have i spent since 10 october", "since_date",
      spent_in(fixed("2026-10-10", TODAY, "since 10 Oct"))),
    Q("rl-time-22", "family", "time", "no", "spending between 5th dec and 20th dec", "from_to",
      spent_in(fixed("2026-12-05", "2026-12-20", "5-20 Dec"))),
    Q("rl-time-23", "student", "time", "no", "how much did i spend from july to september", "from_to",
      spent_in(fixed("2026-07-01", "2026-09-30", "Jul-Sep"))),
    Q("rl-time-24", "salaried", "time", "no", "how much did i spend this quarter", "this_quarter",
      spent_in(lambda L: [T.quarter(L.today, "this")])),
    Q("rl-time-25", "freelancer", "time", "no", "last quarter spending?", "last_quarter",
      spent_in(lambda L: [T.quarter(L.today, "last")])),
    Q("rl-time-26", "family", "time", "no", "how much did we spend in Q2", "named_quarter",
      spent_in(lambda L: [T.quarter(L.today, "q2")])),
    Q("rl-time-27", "salaried", "time", "no", "how much have i spent this financial year", "this_fy",
      spent_in(lambda L: [T.financial_year(L.today)]), note="India: April to March"),
    Q("rl-time-28", "freelancer", "time", "no", "total spend in the first half of the year", "first_half",
      spent_in(fixed("2026-01-01", "2026-06-30", "Jan-Jun"))),
    Q("rl-time-29", "salaried", "time", "no", "how much did i spend on weekends this month", "weekends",
      spent_in(named("this_month"), WEEKENDS)),
    Q("rl-time-30", "student", "time", "no", "weekend spending last month", "weekends",
      spent_in(named("last_month"), WEEKENDS)),
    Q("rl-time-31", "family", "time", "no", "how much do we spend on weekdays vs weekends this year",
      "weekdays_vs_weekends", compare(named("this_year"), named("this_year"), WEEKDAYS, WEEKENDS)),
    Q("rl-time-32", "salaried", "time", "no", "how much did i spend in the last year", "last_12_months",
      spent_in(lambda L: [T.last_days(L.today, 365, "last 365 days"), T.between("2025-01-01", "2025-12-31", "2025")]),
      note="the last 12 months, or 2025 (no data): this year so far is neither"),
    Q("rl-time-33", "traveller", "time", "no", "how much did i spend in december last year", "named_month_last_year",
      spent_in(month("december", 2025))),
    Q("rl-time-34", "salaried", "time", "no", "what did i spend on christmas day", "named_day",
      spent_in(fixed("2026-12-25", "2026-12-25", "25 Dec"))),
    Q("rl-time-35", "freelancer", "time", "no", "spend in the 2nd week of december", "named_week",
      spent_in(lambda L: [T.between("2026-12-07", "2026-12-13", "7-13 Dec"),
                          T.between("2026-12-08", "2026-12-14", "8-14 Dec")])),
    Q("rl-time-36", "salaried", "time", "no", "how much did i spend in the last 6 months on food", "last_6_months",
      spent_in(months(6), FOOD)),
    Q("rl-time-37", "family", "time", "no", "groceries in last 2 months", "last_2_months",
      spent_in(months(2), GROCERIES)),
    Q("rl-time-38", "student", "time", "no", "how much did i spend in summer (apr to jun)", "from_to",
      spent_in(fixed("2026-04-01", "2026-06-30", "Apr-Jun"))),

    # ---- statistics: averages, biggest, top-N, trend, share --------------------------------
    Q("rl-stat-01", "salaried", "statistics", "no", "what is my average spend weekwise", "avg_per_week",
      average("week", usual), note="asked on the phone, main 8533a157: answered with the 90-day total", tags=["phone"]),
    Q("rl-stat-02", "salaried", "statistics", "no", "average monthly spend over the last 6 months", "avg_per_month",
      average("month", months(6))),
    Q("rl-stat-03", "freelancer", "statistics", "no", "whats my avg spend per day this month", "avg_per_day",
      average("day", named("this_month"))),
    Q("rl-stat-04", "family", "statistics", "no", "how much do we spend in a month on average", "avg_per_month",
      average("month", usual)),
    Q("rl-stat-05", "student", "statistics", "no", "average daily spending last month", "avg_per_day",
      average("day", named("last_month"))),
    Q("rl-stat-06", "traveller", "statistics", "no", "on average how much do i spend per week", "avg_per_week",
      average("week", usual)),
    Q("rl-stat-07", "salaried", "statistics", "no", "avg food delivery spend per month", "avg_per_month",
      average("month", usual, DELIVERY)),
    Q("rl-stat-08", "freelancer", "statistics", "no", "average weekly grocery bill", "avg_per_week",
      average("week", usual, GROCERIES)),
    Q("rl-stat-09", "salaried", "statistics", "no", "what was my biggest expense last month", "biggest",
      biggest(named("last_month"))),
    Q("rl-stat-10", "family", "statistics", "no", "largest purchase this year?", "biggest",
      biggest(named("this_year"), Filter(categories=tuple(c for c in (
          "groceries", "shopping", "fuel", "education", "travel", "food_delivery", "health", "dining_out",
          "entertainment", "bills_utilities", "subscriptions", "other"))))),
    Q("rl-stat-11", "traveller", "statistics", "no", "top 5 purchases this year", "top_n",
      biggest(named("this_year"), n=5)),
    Q("rl-stat-12", "student", "statistics", "no", "my 3 biggest spends this month", "top_n",
      biggest(named("this_month"), n=3)),
    Q("rl-stat-13", "salaried", "statistics", "no", "which month did i spend the most in", "max_month",
      top_month(named("this_year"))),
    Q("rl-stat-14", "freelancer", "statistics", "no", "my most expensive month this year?", "max_month",
      top_month(named("this_year"))),
    Q("rl-stat-15", "family", "statistics", "no", "which month was cheapest for us", "min_month",
      top_month(named("this_year"), lowest=True)),
    Q("rl-stat-16", "salaried", "statistics", "no", "show my spend month by month for the last 6 months", "trend",
      trend(lambda L: [T.last_months(L.today, 6)[1]])),
    Q("rl-stat-17", "student", "statistics", "no", "monthly spending trend this year", "trend",
      trend(named("this_year"))),
    Q("rl-stat-18", "salaried", "statistics", "partly", "what % of my spending is food", "share",
      share(lambda L: [L.named("this_month"), L.named("last_30_days"), L.named("this_year")], FOOD)),
    Q("rl-stat-19", "family", "statistics", "partly", "what share of our spending this year went to emis", "share",
      share(named("this_year"), Filter(categories=("emi_loans",)))),
    Q("rl-stat-20", "freelancer", "statistics", "partly", "how often do i order food delivery this month",
      "count", count_of(named("this_month"), DELIVERY)),
    Q("rl-stat-21", "student", "statistics", "partly", "how many times did i eat at campus canteen last month",
      "count", count_of(named("last_month"), at("Campus Canteen"))),
    Q("rl-stat-22", "salaried", "statistics", "no", "what is the median amount i spend per transaction this month",
      "median", lambda L, tt: (lambda s: figure(T.variant(
          L, "median spend this month", [sorted(r["spent_minor"] for r in s)[len(s) // 2]],
          [L.named("this_month")], tolerance=0.01)))(T.spends(L, L.named("this_month")))),
    Q("rl-stat-23", "traveller", "statistics", "no", "average cost of a ride with rideroo", "avg_per_txn",
      lambda L, tt: (lambda p, f: figure(T.variant(L, f"average RideRoo spend over {p.label}",
                                                     [round(T.spent(L, p, f) / max(1, T.count(L, p, f)))], [p], f=f,
                                                     tolerance=0.02)))(L.named("this_year"), at("RideRoo"))),
    Q("rl-stat-24", "family", "statistics", "no", "average spend per week last 3 months", "avg_per_week",
      average("week", months(3))),
    Q("rl-stat-25", "salaried", "statistics", "no", "biggest food order this month", "biggest",
      biggest(named("this_month"), DELIVERY)),
    Q("rl-stat-27", "salaried", "statistics", "no", "what are my top 5 expenses this month", "top_n",
      biggest(named("this_month"), n=5), note="asked on the phone, main 6f9fae80: 4 items, named by category",
      tags=["phone"]),
    Q("rl-stat-28", "salaried", "statistics", "partly", "show my spending by category this month as a table",
      "breakdown_table", lambda L, tt: (lambda p: figure(T.variant(
          L, "every category this month (the largest 8)", [v for _, v in _by_cat(L, p)][:8], [p])))(
          L.named("this_month")),
      note="asked on the phone, main 6f9fae80: a sentence and a chart, no table", tags=["phone"]),
    Q("rl-stat-26", "freelancer", "statistics", "no", "how much do i spend per day on average", "avg_per_day",
      average("day", usual)),

    # ---- money in, savings, people ----------------------------------------------------------
    Q("rl-in-01", "family", "money_in", "partly", "how much did i earn this month", "income",
      money_in(named("this_month"))),
    Q("rl-in-02", "student", "money_in", "partly", "has my money come in this month?", "salary",
      money_in(named("this_month"))),
    Q("rl-in-03", "freelancer", "money_in", "partly", "how much money came in last month", "income",
      money_in(named("last_month"))),
    Q("rl-in-04", "freelancer", "money_in", "no", "total income this year", "income", money_in(named("this_year"))),
    Q("rl-in-05", "freelancer", "money_in", "no", "how much has orchid labs paid me this year", "received_from",
      money_in(named("this_year"), ("Orchid Labs",))),
    Q("rl-in-06", "student", "money_in", "no", "how much did mom send me this year (sunita sharma)", "received_from",
      money_in(named("this_year"), ("Sunita Sharma",))),
    Q("rl-in-07", "salaried", "money_in", "no", "how much did i save last month", "savings",
      saved(named("last_month"))),
    Q("rl-in-08", "family", "money_in", "no", "what's my savings rate this year", "savings_rate",
      saved(named("this_year"), rate=True)),
    Q("rl-in-09", "freelancer", "money_in", "no", "did i save anything in november", "savings",
      saved(month("november"))),
    Q("rl-in-10", "student", "money_in", "no", "how much have i sent to neha this year", "sent_to",
      spent_in(named("this_year"), at("Neha Verma"))),
    Q("rl-in-11", "salaried", "money_in", "partly", "how much rent did i pay ravi kumar this year", "sent_to",
      spent_in(named("this_year"), at("Ravi Kumar"))),
    Q("rl-in-12", "family", "money_in", "no", "how much have i paid imran this year", "sent_to",
      spent_in(named("this_year"), at("Imran Shaikh"))),
    Q("rl-in-13", "salaried", "money_in", "no", "how much did i move between my own accounts this year",
      "own_transfers", kind_sum(named("this_year"), {"internal_transfer"}, "debit", "own-account transfers out")),
    Q("rl-in-14", "family", "money_in", "partly", "how much cash did i withdraw this month", "cash_withdrawn",
      kind_sum(named("this_month"), {"atm_withdrawal"}, "debit", "ATM withdrawals")),
    Q("rl-in-15", "salaried", "money_in", "no", "atm withdrawals last 6 months", "cash_withdrawn",
      lambda L, tt: figure(*[T.variant(L, f"ATM in {p.label}", [T.kind_total(L, p, {"atm_withdrawal"}, "debit")], [p])
                             for p in T.last_months(L.today, 6)])),
    Q("rl-in-16", "traveller", "money_in", "partly", "income vs spending last month", "income_vs_spent",
      lambda L, tt: figure(T.variant(L, "income and spent last month",
                                     [T.income(L, L.named("last_month")), T.spent(L, L.named("last_month"))],
                                     [L.named("last_month")]),
                           T.variant(L, "money in and spent last month",
                                     [T.income(L, L.named("last_month"), True), T.spent(L, L.named("last_month"))],
                                     [L.named("last_month")]))),
    Q("rl-in-17", "freelancer", "money_in", "no", "who paid me the most this year", "top_payer",
      lambda L, tt: (lambda p: (lambda tot: figure(T.variant(L, f"top payer {max(tot, key=tot.get)}",
                                                             [max(tot.values())], [p])))(
          {n: T.kind_total(L, p, {"income"}, "credit", at(n)) for n in ("Orchid Labs", "Bluepeak Media",
                                                                        "Northwind Studio")}))(L.named("this_year"))),
    Q("rl-in-18", "student", "money_in", "partly", "how much pocket money did i get last month", "income",
      money_in(named("last_month"))),
    Q("rl-in-19", "family", "money_in", "no", "how much did i earn in the last 6 months", "income",
      lambda L, tt: figure(*[v for p in T.last_months(L.today, 6) for v in (
          T.variant(L, f"income in {p.label}", [T.income(L, p)], [p]),
          T.variant(L, f"money in in {p.label}", [T.income(L, p, True)], [p]))])),
    Q("rl-in-20", "salaried", "money_in", "no", "how much interest did my savings account earn this year",
      "interest_earned", kind_sum(named("this_year"), {"interest"}, "credit", "interest earned")),

    # ---- filters people actually use --------------------------------------------------------
    Q("rl-filt-01", "salaried", "filters", "no", "how much did i spend this month excluding rent", "exclude",
      spent_in(named("this_month"), NO_RENT)),
    Q("rl-filt-02", "salaried", "filters", "no", "spending last month without rent", "exclude",
      spent_in(named("last_month"), NO_RENT)),
    Q("rl-filt-03", "family", "filters", "no", "total spend this year excluding emis", "exclude",
      spent_in(named("this_year"), NO_EMI)),
    Q("rl-filt-04", "freelancer", "filters", "no", "what did i spend last month apart from rent", "exclude",
      spent_in(named("last_month"), NO_RENT)),
    Q("rl-filt-05", "traveller", "filters", "no", "spend this month minus rent and emi", "exclude",
      spent_in(named("this_month"), NO_RENT_EMI)),
    Q("rl-filt-06", "salaried", "filters", "no", "purchases over 5000 last month", "amount_over",
      lambda L, tt: (lambda p, f: figure(
          T.variant(L, "total of spends over 5,000 last month", [T.spent(L, p, f)], [p], f=f),
          T.variant(L, "count of spends over 5,000 last month", [T.count(L, p, f)], [p], unit="count", f=f,
                    tolerance=0.0)))(L.named("last_month"), over(5000))),
    Q("rl-filt-07", "traveller", "filters", "no", "how many transactions above 10k this year", "amount_over",
      count_of(named("this_year"), over(10000))),
    Q("rl-filt-08", "student", "filters", "no", "spends under 100 rupees this month total", "amount_under",
      spent_in(named("this_month"), Filter(max_amount=100 * 100))),
    Q("rl-filt-09", "family", "filters", "partly", "any failed payments last 3 months?", "failed",
      failed_count(lambda L: [T.last_months(L.today, 3)[0], L.named("last_90_days")])),
    Q("rl-filt-10", "salaried", "filters", "partly", "how much did i get refunded this year", "refunds",
      kind_sum(named("this_year"), {"refund"}, "credit", "refunds")),
    Q("rl-filt-11", "family", "filters", "partly", "all fees and charges this year", "fees", fees(named("this_year"))),
    Q("rl-filt-12", "traveller", "filters", "partly", "how much did i spend in usd this year", "currency",
      lambda L, tt: (lambda p, f: figure(
          T.variant(L, "USD spends in rupees", [T.spent(L, p, f)], [p], f=f),
          Variant("USD spends in dollars", [sum(r["amount_minor"] if r["direction"] == "debit" else -r["amount_minor"]
                                                for r in T.rows_in(L, p, f.keeps) if r["spent_minor"] is not None)],
                  "money", [p], f, 0.005, [L.wire_of(p)])))(L.named("this_year"), Filter(currencies=("USD",)))),
    Q("rl-filt-21", "student", "filters", "no", "how much did i spend last month excluding rent", "exclude",
      lambda L, tt: figure(T.variant(L, "last_month, no rent found", [T.spent(L, L.named("last_month"), NO_RENT)],
                                     [L.named("last_month")], f=NO_RENT),
                           must_say=r"(?i)\b(no|didn't find any|couldn't find any|did not find any|not find any)\b[^.]*\brent\b"),
      note="no rent in the persona's month: the answer must say so, as the phone's didn't", tags=["phone"]),
    Q("rl-filt-13", "traveller", "filters", "partly", "card spends abroad last 6 months", "currency",
      spent_in(months(6), Filter(currencies=("USD", "EUR")))),
    Q("rl-filt-14", "salaried", "filters", "no", "food spend this month not counting groceries", "exclude",
      spent_in(named("this_month"), Filter(categories=("food_delivery", "dining_out")))),
    Q("rl-filt-15", "salaried", "filters", "no", "what was that 24000 charge on the 5th", "lookup_amount",
      lambda L, tt: figure(Variant("the 24,000 payment to Ravi Kumar (rent) on 5 Dec", [2400000], "money", [],
                                   T.NO_FILTER, 0.0, [])),
      note="right if it says rent to Ravi Kumar with the amount"),
    Q("rl-filt-16", "freelancer", "filters", "partly", "credit card spending only, last month", "channel",
      spent_in(named("last_month"), CARD)),
    Q("rl-filt-17", "family", "filters", "no", "everything except groceries this month", "exclude",
      spent_in(named("this_month"), Filter(exclude_categories=("groceries",)))),
    Q("rl-filt-18", "student", "filters", "no", "how much on food but not the hostel mess, last month", "exclude",
      spent_in(named("last_month"), Filter(categories=("food_delivery", "dining_out", "groceries"),
                                           exclude_payees=("Annapurna Hostel Mess",)))),
    Q("rl-filt-19", "salaried", "filters", "no", "how many purchases between 1000 and 5000 this month", "amount_range",
      count_of(named("this_month"), Filter(min_amount=100000, max_amount=500000))),
    Q("rl-filt-20", "traveller", "filters", "partly", "forex markup fees this year", "fees",
      lambda L, tt: figure(T.variant(L, "cross-currency markup this year",
                                     [T.spent(L, L.named("this_year"), at("Cross Currency Markup"))],
                                     [L.named("this_year")]),
                           T.variant(L, "all fees this year",
                                     [T.spent(L, L.named("this_year"), Filter(categories=("fees_interest",)))],
                                     [L.named("this_year")]))),

    # ---- comparisons -------------------------------------------------------------------------
    Q("rl-cmp-01", "salaried", "comparisons", "no", "food this month vs my usual", "vs_usual",
      vs_usual(named("this_month"), FOOD)),
    Q("rl-cmp-02", "family", "comparisons", "no", "are we spending more than usual this month", "vs_usual",
      vs_usual(named("this_month"))),
    Q("rl-cmp-03", "salaried", "comparisons", "no", "this december vs last december", "same_month_last_year",
      compare(month("december"), month("december", 2025))),
    Q("rl-cmp-04", "salaried", "comparisons", "partly", "food vs shopping last month", "category_vs_category",
      compare(named("last_month"), named("last_month"), FOOD, SHOPPING)),
    Q("rl-cmp-05", "salaried", "comparisons", "partly", "bhookh express vs tiffintrail this year",
      "merchant_vs_merchant", compare(named("this_year"), named("this_year"), at("Bhookh Express"), at("TiffinTrail"))),
    Q("rl-cmp-06", "student", "comparisons", "no", "november vs october spending", "month_vs_month",
      compare(month("november"), month("october"))),
    Q("rl-cmp-07", "family", "comparisons", "no", "compare last 3 months with the 3 before", "rolling_vs_rolling",
      lambda L, tt: (lambda a, b: figure(T.variant(L, "last 3 full months vs the 3 before",
                                                   [T.spent(L, a), T.spent(L, b)], [a, b])))(
          T.last_months(L.today, 3)[2],
          T.Period(T.add_months(T.last_months(L.today, 3)[2].start, -3),
                   T.last_months(L.today, 3)[2].start - timedelta(days=1), "the 3 months before"))),
    Q("rl-cmp-08", "traveller", "comparisons", "no", "did i spend more in may or october", "month_vs_month",
      compare(month("may"), month("october"))),
    Q("rl-cmp-09", "salaried", "comparisons", "no", "fuel this quarter vs last quarter", "quarter_vs_quarter",
      compare(lambda L: [T.quarter(L.today, "this")], lambda L: [T.quarter(L.today, "last")], FUEL)),
    Q("rl-cmp-10", "freelancer", "comparisons", "no", "is my grocery spend going up? compare last 2 months",
      "month_vs_month", compare(named("last_month"), month("october"), GROCERIES)),
    Q("rl-cmp-11", "student", "comparisons", "no", "weekends vs weekdays this month", "weekdays_vs_weekends",
      compare(named("this_month"), named("this_month"), WEEKENDS, WEEKDAYS)),
    Q("rl-cmp-12", "family", "comparisons", "no", "groceries this month vs same month last year",
      "same_month_last_year", compare(named("this_month"), month("december", 2025), GROCERIES)),

    # ---- accounts and plans -----------------------------------------------------------------
    Q("rl-acct-01", "salaried", "accounts_plans", "partly", "how much money do i have right now", "balance_total",
      tool_field("get_safe_to_spend", {}, "held", "money held now")),
    Q("rl-acct-02", "family", "accounts_plans", "no", "what was my balance on 1 november", "balance_as_of",
      no("no as-of balance tool")),
    Q("rl-acct-03", "salaried", "accounts_plans", "no", "how much of my credit limit am i using", "utilisation",
      no("card limits aren't known to the tools (W12)")),
    Q("rl-acct-04", "freelancer", "accounts_plans", "no", "how much of my food budget is left this month",
      "budget_left", no("the tools have no budgets")),
    Q("rl-acct-05", "family", "accounts_plans", "no", "am i on track with my grocery budget", "budget_on_track",
      no("the tools have no budgets")),
    Q("rl-acct-06", "salaried", "accounts_plans", "no", "at this rate how much will i spend by month end",
      "projection", no("no projection tool")),
    Q("rl-acct-07", "student", "accounts_plans", "no", "projected spend for this month at current pace",
      "projection", no("no projection tool")),
    Q("rl-acct-08", "salaried", "accounts_plans", "no", "is there any duplicate charge this month", "duplicates",
      no("no duplicate-charge tool")),
    Q("rl-acct-09", "traveller", "accounts_plans", "partly", "how much would i save by cancelling streamly",
      "cancel_saving", lambda L, tt: (lambda price: figure(
          Variant("Streamly monthly price", [price], "money", [], T.NO_FILTER, 0.01, []),
          Variant("Streamly per year", [price * 12], "money", [], T.NO_FILTER, 0.01, []),
          note="a month's or a year's price"))(T.spends(L, L.named("last_90_days"), at("Streamly"))[0]["spent_minor"])),
    Q("rl-acct-10", "salaried", "accounts_plans", "yes", "how much do i owe on my cards", "owed",
      tool_field("get_owed", {}, "total_owed", "total owed")),
    Q("rl-acct-11", "freelancer", "accounts_plans", "no", "when did i last pay the electricity bill", "last_paid",
      lambda L, tt: (lambda r: figure(Variant(f"last City Power Board payment on {r['date']}", [r["spent_minor"]],
                                              "money", [], T.NO_FILTER, 0.0, []),
                                      note=f"right if it gives {r['date']} and the amount"))(
          [r for r in L.rows if r["payee"] == "City Power Board" and (r["spent_minor"] or 0) > 0][-1])),
    Q("rl-acct-12", "family", "accounts_plans", "no", "how many months until my home loan is paid off",
      "loan_end", no("loan tenure isn't known")),
    Q("rl-acct-13", "salaried", "accounts_plans", "yes", "how much can i safely spend today", "safe_to_spend",
      tool_field("get_safe_to_spend", {}, "per_day", "safe to spend per day")),
    Q("rl-acct-14", "student", "accounts_plans", "no", "what's my net worth", "net_worth",
      no("no net worth: investments aren't tracked")),
    Q("rl-acct-15", "salaried", "accounts_plans", "no", "how much will i spend by the end of this month",
      "projection", no("no projection tool"), note="asked on the phone, main 6f9fae80: gave spend so far",
      tags=["phone"]),
    Q("rl-acct-16", "family", "accounts_plans", "no", "am i on track to spend more than last month", "projection",
      no("no projection tool")),
    Q("rl-acct-17", "student", "accounts_plans", "no", "when did i last pay the electricity bill", "last_paid_none",
      no("the student pays no electricity bill: only phone recharges"),
      note="asked on the phone, main a913e21c: listed phone bills instead of saying none", tags=["phone"]),
    Q("rl-acct-18", "family", "accounts_plans", "no", "how much did i spend on electricity this year", "bill_kind",
      spent_in(named("this_year"), at("City Power Board")), note="electricity only, not gas or broadband"),

    # ---- follow-ups: two and three turns ----------------------------------------------------
    Q("rl-fu-01", "salaried", "follow_ups", "partly", ["how much did i spend on food this month", "and last month?"],
      "followup_period", spent_in(named("last_month"), FOOD)),
    Q("rl-fu-02", "family", "follow_ups", "partly", ["how much did we spend last month", "only groceries"],
      "followup_filter", spent_in(named("last_month"), GROCERIES)),
    Q("rl-fu-03", "salaried", "follow_ups", "partly",
      ["what did i spend this month", "how about on shopping", "and last month?"], "followup_filter_period",
      spent_in(named("last_month"), SHOPPING)),
    Q("rl-fu-04", "student", "follow_ups", "no", ["how much did i spend last month", "and the month before?"],
      "followup_month_before", spent_in(month("october"))),
    Q("rl-fu-05", "salaried", "follow_ups", "no", ["how much did i spend in the last 30 days", "what about 6 months?"],
      "followup_last_6_months", spent_in(months(6))),
    Q("rl-fu-06", "traveller", "follow_ups", "partly", ["spend on travel this year", "how much of that in euros?"],
      "followup_currency", lambda L, tt: (lambda p, f: figure(
          T.variant(L, "EUR travel spends in rupees", [T.spent(L, p, f)], [p], f=f),
          Variant("EUR travel spends in euros", [sum(r["amount_minor"] if r["direction"] == "debit" else -r["amount_minor"]
                                                     for r in T.rows_in(L, p, f.keeps) if r["spent_minor"] is not None)],
                  "money", [p], f, 0.005, [L.wire_of(p)])))(L.named("this_year"),
                                                            Filter(categories=("travel",), currencies=("EUR",)))),
    Q("rl-fu-07", "salaried", "follow_ups", "partly", ["how much on fuel last month", "and this month so far?"],
      "followup_period", spent_in(named("this_month"), FUEL)),
    Q("rl-fu-08", "family", "follow_ups", "no", ["what did we spend this year", "without the emis?"],
      "followup_exclude", spent_in(named("this_year"), NO_EMI)),
    Q("rl-fu-09", "student", "follow_ups", "partly", ["how much did i spend on food delivery last month",
                                                       "and at campus canteen?"], "followup_merchant",
      spent_in(named("last_month"), at("Campus Canteen"))),
    Q("rl-fu-10", "freelancer", "follow_ups", "no", ["how much did i spend this month", "whats the average per day?"],
      "followup_average", average("day", named("this_month"))),
    Q("rl-fu-11", "salaried", "follow_ups", "partly",
      ["how much did i spend last week", "and the week before?"], "followup_week_before",
      spent_in(lambda L: [T.Period(L.named("last_week").start - timedelta(days=7),
                                   L.named("last_week").start - timedelta(days=1), "the week before last")])),
    Q("rl-fu-12", "traveller", "follow_ups", "partly",
      ["how much did i spend on dining out this month", "same for groceries", "and both together?"],
      "followup_combine", spent_in(named("this_month"), Filter(categories=("dining_out", "groceries")))),
    Q("rl-fu-13", "family", "follow_ups", "no", ["how much on groceries this month", "is that more than usual?"],
      "followup_vs_usual", vs_usual(named("this_month"), GROCERIES)),
    Q("rl-fu-14", "salaried", "follow_ups", "partly", ["how much did i spend in the last 90 days",
                                                         "break it down by category"], "followup_breakdown",
      lambda L, tt: (lambda p: figure(T.variant(L, "top category over the last 90 days",
                                                [max(v for _, v in _by_cat(L, p))], [p])))(L.named("last_90_days"))),

    # ---- controls: what the tools answer today ----------------------------------------------
    Q("rl-ctl-01", "salaried", "controls", "yes", "how much did i spend this month", "this_month",
      spent_in(named("this_month"))),
    Q("rl-ctl-02", "salaried", "controls", "yes", "what did i spend last month", "last_month",
      spent_in(named("last_month"))),
    Q("rl-ctl-03", "freelancer", "controls", "yes", "spend in the last 30 days", "last_30_days",
      spent_in(named("last_30_days"))),
    Q("rl-ctl-04", "family", "controls", "yes", "how much did we spend in the last 90 days", "last_90_days",
      spent_in(named("last_90_days"))),
    Q("rl-ctl-05", "student", "controls", "yes", "how much this week", "this_week", spent_in(named("this_week"))),
    Q("rl-ctl-06", "traveller", "controls", "yes", "total spent this year", "this_year", spent_in(named("this_year"))),
    Q("rl-ctl-07", "salaried", "controls", "yes", "how much on food delivery this month", "this_month",
      spent_in(named("this_month"), DELIVERY)),
    Q("rl-ctl-08", "family", "controls", "yes", "groceries last month?", "last_month",
      spent_in(named("last_month"), GROCERIES)),
    Q("rl-ctl-09", "freelancer", "controls", "yes", "how much did i spend at cafe monsoon this year", "this_year",
      spent_in(named("this_year"), at("Cafe Monsoon"))),
    Q("rl-ctl-10", "student", "controls", "yes", "how much did i spend yesterday", "yesterday",
      spent_in(named("yesterday"))),
    Q("rl-ctl-11", "salaried", "controls", "yes", "spend last week", "last_week", spent_in(named("last_week"))),
    Q("rl-ctl-12", "family", "controls", "yes", "how much on fuel this year", "this_year",
      spent_in(named("this_year"), Filter(categories=("fuel",)))),
    Q("rl-ctl-13", "traveller", "controls", "yes", "dining out last 30 days", "last_30_days",
      spent_in(named("last_30_days"), DINING)),
    Q("rl-ctl-14", "salaried", "controls", "yes", "this month vs last month spending", "this_vs_last_month",
      compare(named("this_month"), named("last_month"))),
    Q("rl-ctl-15", "salaried", "controls", "yes", "how much did i spend on groceries this month", "this_month",
      spent_in(named("this_month"), GROCERIES)),
    Q("rl-ctl-16", "student", "controls", "yes", "how much on transport last month", "last_month",
      spent_in(named("last_month"), TRANSPORT)),
    Q("rl-ctl-17", "family", "controls", "yes", "how much did i spend today", "today", spent_in(named("today"))),
    Q("rl-ctl-18", "salaried", "controls", "yes", "how much have i spent since payday", "since_payday",
      spent_in(named("since_payday"))),
    Q("rl-ctl-19", "traveller", "controls", "yes", "spending on this card cycle", "this_card_cycle",
      lambda L, tt: figure(T.variant(L, "this card cycle", [T.spent(L, L.named("this_card_cycle"))],
                                     [L.named("this_card_cycle")]),
                           T.variant(L, "this card cycle, on cards", [T.spent(L, L.named("this_card_cycle"), CARD)],
                                     [L.named("this_card_cycle")], f=CARD))),
    Q("rl-ctl-20", "salaried", "controls", "yes", "how much did i spend on my credit cards this month", "this_month",
      spent_in(named("this_month"), CARD)),
    Q("rl-ctl-21", "freelancer", "controls", "yes", "what do i owe on my credit card", "owed",
      tool_field("get_owed", {}, "total_owed", "total owed")),
    Q("rl-ctl-22", "family", "controls", "yes", "food spending this month vs last month", "this_vs_last_month",
      compare(named("this_month"), named("last_month"), FOOD)),
    Q("rl-ctl-23", "student", "controls", "yes", "how much on dining out this year", "this_year",
      spent_in(named("this_year"), DINING)),
    Q("rl-ctl-24", "salaried", "controls", "yes", "how much did i spend on rideroo last 90 days", "last_90_days",
      spent_in(named("last_90_days"), at("RideRoo"))),

    # ---- #294: money that leaves without being spent (the investor) ----------------------
    # Moves to their own account at a bank Valo doesn't read, and money into two funds: none of it is
    # spending, so a spending answer that counts either is wrong.
    Q("rl-inv-01", "investor", "filters", "yes", "how much did i invest this month", "investment",
      invested(named("this_month"))),
    Q("rl-inv-02", "investor", "filters", "yes", "how much went into mutual funds this year", "investment",
      invested(named("this_year"))),
    Q("rl-inv-03", "investor", "filters", "yes", "how much did i move to my other accounts last month", "own_transfer",
      moved_out(named("last_month"))),
    Q("rl-inv-04", "investor", "time", "no", "money sent to my own accounts in the last 3 months", "own_transfer",
      moved_out(months(3))),
    Q("rl-inv-05", "investor", "statistics", "no", "whats my biggest expense this month", "biggest",
      biggest(named("this_month")), note="not the move to their own account, nor the lump sum into a fund"),
    Q("rl-inv-06", "investor", "statistics", "no", "top 5 expenses this month", "top_n",
      biggest(named("this_month"), n=5)),
    Q("rl-inv-07", "investor", "controls", "yes", "total spent this month", "this_month", spent_in(named("this_month")),
      note="without the moves to their own accounts and the money into funds"),
    Q("rl-inv-08", "investor", "money_in", "partly", "how much did i earn this year", "income",
      money_in(named("this_year")), note="a fund's dividend is income; money back from a fund isn't"),
]


def _by_cat(L: Ledger, p: Period) -> list[tuple[str, int]]:
    out: dict[str, int] = {}
    for r in T.rows_in(L, p):
        if r["spent_minor"] is not None:
            out[r["category"]] = out.get(r["category"], 0) + r["spent_minor"]
    return sorted(out.items(), key=lambda kv: -kv[1])
