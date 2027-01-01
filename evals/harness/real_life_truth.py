"""Expected answers for the real-life chat benchmark (#271), worked out from a persona's ledger.

The rows come from tools-cli's `ledger` op: the persona's ledger as the tools read it, one row per
transaction, with what each adds to the Spent view (`spent_minor`). Most real-life questions ask
for something the tools can't express yet (the last six months, an average per week, spending
without rent), so the figures are added up here instead, with the Spent view's own rules, and
`real_life_build` checks the sums against `get_total_spend` on every named range first.

Pure functions, no I/O. Periods are inclusive (start, end) ISO dates; amounts are minor units of
the home currency.
"""

from __future__ import annotations

import calendar
from collections.abc import Callable, Iterable
from dataclasses import dataclass, field
from datetime import date, timedelta

# The generator's personas cover 2026 only: a period that starts earlier has no data to answer from.
DATA_START = date(2026, 1, 1)

MONTHS = {name.lower(): i for i, name in enumerate(calendar.month_name) if name}


@dataclass(frozen=True)
class Period:
    start: date
    end: date
    label: str

    def days(self) -> int:
        return (self.end - self.start).days + 1

    def contains(self, day: str) -> bool:
        return self.start.isoformat() <= day <= self.end.isoformat()

    def json(self) -> dict:
        return {"start": self.start.isoformat(), "end": self.end.isoformat(), "label": self.label}


@dataclass
class Ledger:
    """One persona's rows on one day, with the named ranges the tools resolve on it."""

    today: date
    rows: list[dict]
    ranges: dict[str, dict | None]

    @classmethod
    def of(cls, response: dict) -> Ledger:
        return cls(date.fromisoformat(response["today"]), response["rows"], response["ranges"])

    def named(self, wire: str) -> Period:
        r = self.ranges[wire]
        if r is None:
            raise ValueError(f"{wire} can't be resolved on this ledger")
        return Period(date.fromisoformat(r["start"]), date.fromisoformat(r["end"]), wire)

    def wire_of(self, period: Period) -> str | None:
        """The named range a tool would write for exactly `period`, if there is one."""
        for wire, r in self.ranges.items():
            if r and r["start"] == period.start.isoformat() and r["end"] == period.end.isoformat():
                # this_month and since_payday can coincide; the plain calendar name comes first.
                return wire
        return None


# --- periods -------------------------------------------------------------------------------


def last_days(today: date, n: int, label: str | None = None) -> Period:
    return Period(today - timedelta(days=n - 1), today, label or f"last {n} days")


def month_start(d: date) -> date:
    return d.replace(day=1)


def add_months(d: date, n: int) -> date:
    y, m = divmod(d.month - 1 + n, 12)
    year, month = d.year + y, m + 1
    return date(year, month, min(d.day, calendar.monthrange(year, month)[1]))


def month_end(d: date) -> date:
    return d.replace(day=calendar.monthrange(d.year, d.month)[1])


def last_months(today: date, n: int) -> list[Period]:
    """Ways people mean "the last n months": rolling, calendar months with this one, finished months."""
    rolling = Period(add_months(today, -n) + timedelta(days=1), today, f"rolling {n} months")
    calendar_incl = Period(month_start(add_months(today, -(n - 1))), today, f"{n} calendar months incl. this one")
    finished = Period(month_start(add_months(today, -n)), month_end(add_months(today, -1)), f"last {n} full months")
    return [rolling, calendar_incl, finished]


def last_weeks(today: date, n: int) -> list[Period]:
    """Rolling 7n days, or the last n full Monday–Sunday weeks."""
    monday = today - timedelta(days=today.weekday())
    return [last_days(today, 7 * n, f"last {7 * n} days"),
            Period(monday - timedelta(weeks=n), monday - timedelta(days=1), f"last {n} full weeks")]


def named_month(today: date, name: str, year: int | None = None) -> Period:
    month = MONTHS[name.lower()]
    year = year or (today.year if month <= today.month else today.year - 1)
    start = date(year, month, 1)
    return Period(start, min(month_end(start), today), f"{calendar.month_name[month]} {year}")


def quarter(today: date, which: str) -> Period:
    """`this`, `last`, or `q1`..`q4` of today's year (calendar quarters)."""
    q_start = date(today.year, 3 * ((today.month - 1) // 3) + 1, 1)
    if which == "this":
        return Period(q_start, today, "this quarter")
    if which == "last":
        start = add_months(q_start, -3)
        return Period(start, q_start - timedelta(days=1), "last quarter")
    q = int(which[1])
    start = date(today.year, 3 * (q - 1) + 1, 1)
    return Period(start, min(month_end(add_months(start, 2)), today), f"Q{q} {today.year}")


def financial_year(today: date, first_month: int = 4, last: bool = False) -> Period:
    """The financial year (India: April to March) running today, or the one before."""
    start_year = today.year if today.month >= first_month else today.year - 1
    if last:
        start_year -= 1
    start = date(start_year, first_month, 1)
    end = add_months(start, 12) - timedelta(days=1)
    return Period(start, min(end, today), f"FY {start_year}-{(start_year + 1) % 100:02d}")


def between(start: str, end: str, label: str | None = None) -> Period:
    return Period(date.fromisoformat(start), date.fromisoformat(end), label or f"{start} to {end}")


# --- filters and sums ----------------------------------------------------------------------


@dataclass(frozen=True)
class Filter:
    """Which rows count. Include lists match any (as the tools' filter does); excludes drop."""

    categories: tuple[str, ...] = ()
    payees: tuple[str, ...] = ()
    exclude_categories: tuple[str, ...] = ()
    exclude_payees: tuple[str, ...] = ()
    channels: tuple[str, ...] = ()
    currencies: tuple[str, ...] = ()
    min_amount: int | None = None  # minor units, a spend's own home amount
    max_amount: int | None = None
    weekends: bool | None = None

    def keeps(self, row: dict) -> bool:
        payee = _norm(row.get("payee"))
        if (self.categories or self.payees) and not (
                row["category"] in self.categories or any(payee.startswith(_norm(p)) for p in self.payees)):
            return False
        if row["category"] in self.exclude_categories or any(payee.startswith(_norm(p)) for p in self.exclude_payees):
            return False
        if self.channels and row["channel"] not in self.channels:
            return False
        if self.currencies and row["currency"] not in self.currencies:
            return False
        amount = row.get("home_minor") or 0
        if self.min_amount is not None and amount < self.min_amount:
            return False
        if self.max_amount is not None and amount > self.max_amount:
            return False
        if self.weekends is not None and (date.fromisoformat(row["date"]).weekday() >= 5) != self.weekends:
            return False
        return True

    def json(self) -> dict:
        return {k: list(v) if isinstance(v, tuple) else v for k, v in self.__dict__.items() if v not in ((), None)}


NO_FILTER = Filter()


def _norm(text: str | None) -> str:
    return "".join(c for c in (text or "").lower() if c.isalnum())


def rows_in(ledger: Ledger, period: Period, keep: Callable[[dict], bool] = lambda r: True) -> list[dict]:
    return [r for r in ledger.rows if period.contains(r["date"]) and keep(r)]


def spent(ledger: Ledger, period: Period, f: Filter = NO_FILTER) -> int:
    """The Spent view's total: purchases, EMIs, fees and interest charged, minus refunds."""
    return sum(r["spent_minor"] for r in rows_in(ledger, period, f.keeps) if r["spent_minor"] is not None)


def spends(ledger: Ledger, period: Period, f: Filter = NO_FILTER) -> list[dict]:
    """Single spends (refunds left out), largest first."""
    found = [r for r in rows_in(ledger, period, f.keeps) if (r["spent_minor"] or 0) > 0]
    return sorted(found, key=lambda r: (-r["spent_minor"], r["date"], r["id"]))


def count(ledger: Ledger, period: Period, f: Filter = NO_FILTER) -> int:
    return len(spends(ledger, period, f))


def kind_total(ledger: Ledger, period: Period, kinds: Iterable[str], direction: str,
               f: Filter = NO_FILTER, holds_money: bool | None = None) -> int:
    kinds = set(kinds)
    return sum(r["home_minor"] or 0 for r in rows_in(ledger, period, f.keeps)
               if r["kind"] in kinds and r["direction"] == direction
               and (holds_money is None or r["holds_money"] == holds_money))


def income(ledger: Ledger, period: Period, with_interest: bool = False) -> int:
    kinds = {"income", "interest"} if with_interest else {"income"}
    return kind_total(ledger, period, kinds, "credit", holds_money=True)


def moved_elsewhere(ledger: Ledger, period: Period) -> int:
    """Money moved to the user's own accounts Valo doesn't read (#294): internal-transfer debits with
    no credit leg, the rows holding no internal-transfer credit of the same amount on the same day."""
    credits = {(r["date"], r["home_minor"]) for r in ledger.rows
               if r["kind"] == "internal_transfer" and r["direction"] == "credit"}
    return sum(r["home_minor"] or 0 for r in rows_in(ledger, period)
               if r["kind"] == "internal_transfer" and r["direction"] == "debit"
               and (r["date"], r["home_minor"]) not in credits)


def per_month(ledger: Ledger, period: Period, f: Filter = NO_FILTER) -> list[tuple[str, int]]:
    """Spent per calendar month inside `period`, oldest first."""
    out: dict[str, int] = {}
    for r in rows_in(ledger, period, f.keeps):
        if r["spent_minor"] is not None:
            out[r["date"][:7]] = out.get(r["date"][:7], 0) + r["spent_minor"]
    return sorted(out.items())


# --- expected answers ----------------------------------------------------------------------


@dataclass
class Variant:
    """One acceptable answer: every value must appear in it, for the periods named."""

    label: str
    values: list[int]
    unit: str = "money"  # money (minor units) | percent | count
    periods: list[Period] = field(default_factory=list)
    filter: Filter = NO_FILTER
    tolerance: float = 0.005  # relative, on top of one whole unit
    wires: list[str | None] = field(default_factory=list)

    def json(self) -> dict:
        return {
            "label": self.label, "unit": self.unit, "values": self.values, "tolerance": self.tolerance,
            "periods": [p.json() for p in self.periods], "named_ranges": self.wires, "filter": self.filter.json(),
        }


def variant(ledger: Ledger, label: str, values: list[int], periods: list[Period], *, unit: str = "money",
            f: Filter = NO_FILTER, tolerance: float = 0.005) -> Variant:
    return Variant(label, values, unit, periods, f, tolerance, [ledger.wire_of(p) for p in periods])


def before_data(period: Period) -> bool:
    return period.start < DATA_START
