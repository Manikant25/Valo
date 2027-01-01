"""Ground-truth ledger simulation.

Walks a persona day by day from a fixed start date and posts every money
movement as a ledger entry in integer paise, with the running balance of the
instrument it hits. Asset instruments (bank, UPI Lite, wallet, cash) hold
money; liability instruments (credit card, BNPL) carry the amount owed.
Moves between the user's own instruments (internal transfers, card and BNPL
bill payments, UPI Lite/wallet top-ups, ATM to cash) are posted as two linked
entries with the same reference.

Own accounts elsewhere and investments (a persona with `own_elsewhere` or `events`, #294): a
transfer to the user's own account at a bank Valo doesn't read is an INTERNAL_TRANSFER debit with no
credit leg, printed under one of the names a bank prints for the holder (`print`: "imps" prints the
name, "upi" the UPI ID with the name on the app's notification, "upi_id" the UPI ID only; an entry's
`notify` says whether that notification arrives). Money put into a fund (a mandate, a fixed rule or
an event with `kind` INVESTMENT) and money paid back out of one are INVESTMENT entries; a dividend
is INCOME. Personas without these keys have none of them.

Foreign currencies (a persona with `fx`): a card spend abroad is posted in
rupees, the amount the card bills, with an `fx` field giving what was spent
({currency, amount_minor, rate}); the bill is amount_minor x rate rounded half
to even to the paisa, exactly as the app converts with the same rate. The
cross-currency markup is a FEE entry of its own whose `fx_markup_of` names the
spend. The day's rates go to the ledger as `fx_rates`. Personas without `fx`
have none of these keys.

Determinism: all randomness comes from one random.Random seeded with a string
(stable across processes and Python versions), with integer draws only. The
exchange rates come from a second one, so they never shift the ledger's draws.
"""

from __future__ import annotations

import calendar
import heapq
import random
from collections import defaultdict
from datetime import date, datetime, timedelta
from fractions import Fraction

from .dates import IST, iso
from .world import ISSUERS, party

ASSET_TYPES = {"BANK_ACCOUNT", "UPI_LITE", "WALLET", "CASH"}
LIABILITY_TYPES = {"CREDIT_CARD", "BNPL"}
QUARTER_END_MONTHS = (3, 6, 9, 12)
INTEREST_PER_QUARTER = (675, 100_000)   # 2.7% a year on the balance at quarter end
CARD_INTEREST_PER_CYCLE = (3, 100)      # 3% a month on the unpaid part of the last bill
SMS_CHARGES_PAISE = 1770                # Rs 15 + 18% GST per quarter
MIN_DUE_FLOOR_PAISE = 20_000
RATE_SCALE = 10_000                     # rates have four decimals: rupees per unit x 10^4


def _rs(x: int) -> int:
    return x * 100


class Simulator:
    def __init__(self, persona: dict, seed: int, start: date, days: int):
        self.p = persona
        self.key = persona["key"]
        self.prefix = self.key[:3]
        self.seed = seed
        self.start = start
        self.days = days
        self.end = start + timedelta(days=days)  # exclusive
        self.rng = random.Random(f"valo-ledger:{seed}:{self.key}")
        self._order = 0
        self._queue: dict[date, list] = defaultdict(list)
        self._today: date | None = None
        self._heap: list = []
        self.now: datetime = datetime.combine(start, datetime.min.time(), IST)
        self.inst: dict[str, dict] = {}
        self.bal: dict[str, int] = {}
        self.entries: list[dict] = []
        self.cycles: list[dict] = []
        self.mandates: list[dict] = []
        self.pending: list[dict] = []
        self.skipped: list[dict] = []
        self._refs: set[str] = set()
        self._last4: set[str] = set()
        self._build_instruments()
        self._build_mandates()
        self._income_plan = self._plan_irregular_income()
        self.fx_rates = self._plan_fx_rates()

    # ---------------------------------------------------------------- helpers

    def randint(self, lo: int, hi: int) -> int:
        return self.rng.randint(lo, hi)

    def chance(self, per_mille: int) -> bool:
        return self.rng.randrange(1000) < per_mille

    def count(self, per_mille: int) -> int:
        return per_mille // 1000 + (1 if self.chance(per_mille % 1000) else 0)

    def weighted(self, options: list[tuple]):
        total = sum(o[-1] for o in options)
        r = self.rng.randrange(total)
        for o in options:
            r -= o[-1]
            if r < 0:
                return o
        raise AssertionError

    def digits(self, n: int) -> str:
        return "".join(str(self.rng.randrange(10)) for _ in range(n))

    def schedule(self, day: date, h: int, m: int, s: int, fn) -> bool:
        if not (self.start <= day < self.end):
            return False
        self._order += 1
        item = (h, m, s, self._order, fn)
        if day == self._today:
            heapq.heappush(self._heap, item)
        else:
            self._queue[day].append(item)
        return True

    def new_ref(self, channel: str, t: datetime, inst: dict) -> str | None:
        issuer = ISSUERS.get(inst.get("issuer") or "", {})
        doy = t.timetuple().tm_yday
        while True:
            if channel in ("upi", "upi_lite", "autopay", "imps", "debit_card"):
                ref = f"{t.year % 10}{doy:03d}{t.hour:02d}{self.digits(6)}"
            elif channel == "neft":
                ref = f"{issuer.get('code', 'XXXX')[:4]}N{t.year % 100:02d}{doy:03d}{self.digits(7)}"
            elif channel == "netbanking":
                ref = f"NB{self.digits(10)}"
            elif channel == "nach":
                ref = f"NACH{self.digits(9)}"
            elif channel in ("atm", "card"):
                ref = self.digits(6)
            elif channel == "wallet":
                ref = f"PK{t.year % 100:02d}{self.digits(8)}"
            elif channel == "bnpl":
                ref = f"LL{self.digits(9)}"
            elif channel in ("interest", "charge"):
                ref = self.digits(10)
            elif channel == "cash":
                return None
            else:
                raise ValueError(channel)
            if ref not in self._refs:
                self._refs.add(ref)
                return ref

    def new_last4(self) -> str:
        while True:
            v = f"{self.rng.randrange(1000, 10000)}"
            if v not in self._last4:
                self._last4.add(v)
                return v

    # ------------------------------------------------------------ build setup

    def _build_instruments(self):
        for spec in self.p["instruments"]:
            typ = spec["type"]
            last4 = self.new_last4() if typ in ("BANK_ACCOUNT", "DEBIT_CARD", "CREDIT_CARD") else None
            issuer = spec.get("issuer")
            label = spec["label"] + (f" ••{last4}" if last4 else "")
            if typ in LIABILITY_TYPES:
                opening = spec.get("opening_outstanding_paise", 0)
            elif "opening_paise" in spec:
                opening = spec["opening_paise"]
            else:
                opening = _rs(spec.get("opening_rs", 0))
            inst = {
                "id": spec["id"],
                "type": typ,
                "issuer": issuer,
                "issuer_name": ISSUERS[issuer]["name"] if issuer else None,
                "last4": last4,
                "label": label,
                "funded_by": spec.get("funded_by"),
                "rupay": bool(spec.get("rupay", False)),
                "credit_limit_paise": _rs(spec["limit_rs"]) if "limit_rs" in spec else None,
                "statement_day": spec.get("statement_day"),
                "bill_days": spec.get("bill_days"),
                "due_offset_days": spec.get("due_offset_days"),
                "balance_semantics": "owed" if typ in LIABILITY_TYPES else ("held" if typ in ASSET_TYPES else None),
                "opening_balance_paise": opening if typ in ASSET_TYPES | LIABILITY_TYPES else None,
                "_spec": spec,
            }
            if spec.get("statements") is False:
                inst["statements"] = False  # the user never imports its statement
            self.inst[inst["id"]] = inst
            if typ in ASSET_TYPES | LIABILITY_TYPES:
                self.bal[inst["id"]] = opening

    def debit_card_for(self, bank_id: str) -> str | None:
        for i in self.inst.values():
            if i["type"] == "DEBIT_CARD" and i["funded_by"] == bank_id:
                return i["id"]
        return None

    def _build_mandates(self):
        for n, spec in enumerate(self.p.get("mandates", []), start=1):
            inst = self.inst[spec["instrument"]]
            issuer = ISSUERS[inst["issuer"]]
            if inst["type"] == "CREDIT_CARD":
                channel = "card"
            else:
                channel = spec.get("channel", "autopay")
            created = date.fromisoformat(spec["created_on"]) if "created_on" in spec else self.start - timedelta(days=40 + 30 * n)
            p = party(spec["party"])
            schedule = [{"from": created.isoformat(), "amount_paise": _rs(spec["amount_rs"])}]
            for ch in spec.get("price_changes", []):
                schedule.append({"from": ch["from"], "amount_paise": _rs(ch["amount_rs"])})
            self.mandates.append({
                "id": f"{self.prefix}-mnd{n}",
                "merchant": p["name"],
                "merchant_key": spec["party"],
                "category": p.get("category"),
                "instrument_id": inst["id"],
                "channel": channel,
                "kind": spec.get("kind", "PURCHASE"),
                "frequency": "monthly",
                "day_of_month": spec["day"],
                "max_amount_paise": max(s["amount_paise"] for s in schedule),
                "amounts": schedule,
                "created_on": created.isoformat(),
                "mandate_ref": f"{issuer['code'][:4]}{self.digits(16)}",
                "pre_debit_notice": spec.get("notice", False),
            })

    def _plan_irregular_income(self) -> dict[date, list[dict]]:
        plan: dict[date, list[dict]] = defaultdict(list)
        for rule in self.p.get("income", []):
            if rule["type"] != "irregular":
                continue
            y, m = self.start.year, self.start.month
            while date(y, m, 1) < self.end:
                k = self.randint(*rule["per_month"])
                last = calendar.monthrange(y, m)[1]
                for d in sorted(self.rng.sample(range(1, last + 1), k)):
                    client, channel = self.rng.choice(rule["clients"])
                    gross = self.randint(rule["gross_rs"][0] // 500, rule["gross_rs"][1] // 500) * 500
                    net = _rs(gross) * (100 - rule["tds_pct"]) // 100
                    plan[date(y, m, d)].append({"rule": rule, "party": client, "channel": channel, "amount": net})
                m += 1
                if m == 13:
                    y, m = y + 1, 1
        return plan

    def _plan_fx_rates(self) -> dict[str, dict[str, int]]:
        """currency -> ISO day -> rupees per unit x RATE_SCALE, for every day of the window."""
        fx = self.p.get("fx")
        if not fx:
            return {}
        rng = random.Random(f"valo-fx:{self.seed}:{self.key}")
        level = {c: parse_rate(r) for c, r in sorted(fx["rates"].items())}
        out: dict[str, dict[str, int]] = {c: {} for c in level}
        for i in range(self.days):
            day = (self.start + timedelta(days=i)).isoformat()
            for c in level:
                if i:
                    level[c] += rng.randint(-fx["step"], fx["step"])
                out[c][day] = level[c]
        return out

    def trip_on(self, day: date) -> dict | None:
        return next((t for t in self.p.get("trips", []) if t["from"] <= day.isoformat() <= t["to"]), None)

    # ---------------------------------------------------------------- posting

    def post(self, inst_id: str, kind: str, direction: str, amount: int, channel: str, *,
             party_key: str | None = None, merchant: str | None = None, vpa: str | None = None,
             category: str | None = None, via: str | None = None, ref: str | None = None,
             links: list | None = None, mandate_id: str | None = None, installment: str | None = None,
             counter_last4: str | None = None, note: str | None = None, check: bool = True) -> dict | None:
        assert isinstance(amount, int) and amount > 0, amount
        inst = self.inst[inst_id]
        typ = inst["type"]
        b = self.bal[inst_id]
        if direction == "DEBIT":
            if typ in ASSET_TYPES:
                if check and b < amount:
                    return None
                nb = b - amount
            else:
                if check and b + amount > inst["credit_limit_paise"]:
                    return None
                nb = b + amount
        else:
            nb = b + amount if typ in ASSET_TYPES else b - amount
        self.bal[inst_id] = nb
        if party_key:
            p = party(party_key)
            merchant = merchant or p["name"]
            vpa = vpa or (p.get("vpa") if channel in ("upi", "upi_lite", "autopay") else None)
            category = category or p.get("category")
        if ref is None:
            ref = self.new_ref(channel, self.now, inst)
        e = {
            "id": f"{self.prefix}-t{len(self.entries) + 1:04d}",
            "at": iso(self.now),
            "instrument_id": inst_id,
            "via_instrument_id": via,
            "kind": kind,
            "direction": direction,
            "amount_paise": amount,
            "channel": channel,
            "merchant": merchant,
            "merchant_key": party_key,
            "vpa": vpa,
            "category": category,
            "ref_no": ref,
            "balance_after_paise": nb,
            "links": list(links or []),
            "mandate_id": mandate_id,
            "emi_installment": installment,
            "counter_last4": counter_last4,
            "note": note,
        }
        self.entries.append(e)
        return e

    def move(self, kind: str, from_id: str, to_id: str, amount: int, from_channel: str, to_channel: str, *,
             debit_merchant: str | None, debit_vpa: str | None = None, credit_merchant: str | None = None,
             note: str | None = None, credit_links: list | None = None, check: bool = True):
        """Money between two of the user's own instruments: two linked entries, one reference."""
        src, dst = self.inst[from_id], self.inst[to_id]
        ref = self.new_ref(from_channel, self.now, src)
        via = self.debit_card_for(from_id) if from_channel == "atm" else None
        d = self.post(from_id, kind, "DEBIT", amount, from_channel, merchant=debit_merchant, vpa=debit_vpa,
                      ref=ref, via=via, counter_last4=dst["last4"], note=note, check=check,
                      category="cash" if kind == "ATM_WITHDRAWAL" else None)
        if d is None:
            return None
        c = self.post(to_id, kind, "CREDIT", amount, to_channel, merchant=credit_merchant, ref=ref,
                      counter_last4=src["last4"], note=note, links=credit_links,
                      category="cash" if kind == "ATM_WITHDRAWAL" else None)
        d["links"].append({"type": "TRANSFER_PAIR", "to": c["id"]})
        c["links"].insert(0, {"type": "TRANSFER_PAIR", "to": d["id"]})
        return d, c

    def skip(self, what: str, **kw):
        self.skipped.append({"at": iso(self.now), "what": what, **kw})

    # ------------------------------------------------------------------- run

    def run(self) -> dict:
        for i in range(self.days):
            day = self.start + timedelta(days=i)
            self._today = day
            self._heap = self._queue.pop(day, [])
            heapq.heapify(self._heap)
            self._plan_day(day, i)
            while self._heap:
                h, m, s, _, fn = heapq.heappop(self._heap)
                self.now = datetime(day.year, day.month, day.day, h, m, s, tzinfo=IST)
                fn()
        return self._result()

    def _time(self, h0: int, h1: int) -> tuple[int, int, int]:
        h = self.randint(h0, max(h0, h1 - 1))
        return h, self.randint(0, 59), self.randint(0, 59)

    def _plan_day(self, day: date, i: int):
        last_day = calendar.monthrange(day.year, day.month)[1]

        for inst in self.inst.values():
            if inst["type"] == "CREDIT_CARD" and inst["statement_day"] == day.day:
                self.schedule(day, 0, 30, 0, lambda inst=inst: self._statement(inst))
            if inst["type"] == "BNPL" and day.day in inst["bill_days"]:
                self.schedule(day, 0, 45, 0, lambda inst=inst: self._statement(inst))

        for rule in self.p.get("income", []):
            if rule["type"] == "monthly":
                target = last_day if rule["day"] == "last" else rule["day"]
                if day.day == target:
                    h, m, s = self._time(rule["hour"], rule["hour"] + 1)
                    self.schedule(day, h, m, s, lambda rule=rule: self._income(rule["party"], rule["to"], rule["channel"], _rs(rule["amount_rs"])))
            elif rule["type"] == "random":
                if self.chance(rule["rate"]):
                    lo, hi = rule["amount_rs"]
                    step = rule.get("step", 1)
                    amount = _rs(self.randint(lo // step, hi // step) * step)
                    who = self.rng.choice(rule["parties"])
                    h, m, s = self._time(9, 22)
                    self.schedule(day, h, m, s, lambda rule=rule, who=who, amount=amount: self._income(who, rule["to"], rule["channel"], amount))
        for item in self._income_plan.get(day, []):
            h, m, s = self._time(10, 18)
            self.schedule(day, h, m, s, lambda item=item: self._income(item["party"], item["rule"]["to"], item["channel"], item["amount"], sweep=item["rule"].get("sweep")))

        for rule in self.p.get("transfers", []):
            if day.day == rule["day"]:
                h, m, s = self._time(9, 12)
                self.schedule(day, h, m, s, lambda rule=rule: self._transfer(rule["from"], rule["to"], _rs(rule["amount_rs"]), rule["channel"], rule.get("note")))

        for rule in self.p.get("own_elsewhere", {}).get("transfers", []):
            if day.month == rule["month"] and day.day == rule["day"]:
                h, m, s = self._time(9, 21)
                self.schedule(day, h, m, s, lambda rule=rule: self._own_elsewhere(rule))

        for ev in self.p.get("events", []):
            if ev["on"] == day.isoformat():
                h, m, s = self._time(ev["hour"], ev["hour"] + 1)
                self.schedule(day, h, m, s, lambda ev=ev: self._event(ev))

        for rule in self.p.get("fixed", []):
            due = False
            if "every_days" in rule:
                due = i >= rule["first_index"] and (i - rule["first_index"]) % rule["every_days"] == 0
            elif day.day == rule["day"]:
                due = "months" not in rule or day.month in rule["months"]
            if due:
                h, m, s = self._time(8, 21)
                self.schedule(day, h, m, s, lambda rule=rule: self._fixed(rule))

        for rule in self.p.get("card_emis", []):
            if day.day == rule["day"]:
                base = date.fromisoformat(rule["from_month"] + "-01") if "from_month" in rule else self.start
                months = (day.year - base.year) * 12 + day.month - base.month
                n = rule["first_installment"] + months
                if 0 <= months and n <= rule["of"]:
                    self.schedule(day, 2, self.randint(0, 59), self.randint(0, 59),
                                  lambda rule=rule, n=n: self.post(rule["card"], "EMI", "DEBIT", _rs(rule["amount_rs"]), "card",
                                                                   party_key=rule["party"], category="emi_loans",
                                                                   installment=f"{n}/{rule['of']}", check=False))

        for rule in self.p.get("card_fees", []):
            if day.month == rule["month"] and day.day == rule["day"]:
                self.schedule(day, 0, 20, 0, lambda rule=rule: self.post(rule["card"], "FEE", "DEBIT", rule["amount_paise"], "charge",
                                                                       merchant=rule["merchant"], category="fees_interest",
                                                                       check=False))

        for mnd in self.mandates:
            if day.day == mnd["day_of_month"] and date.fromisoformat(mnd["created_on"]) < day:
                h, m, s = self._time(6, 9)
                self.schedule(day, h, m, s, lambda mnd=mnd: self._mandate(mnd))

        for rule in self.p.get("atm", []):
            if day.day == rule["day"]:
                h, m, s = self._time(17, 21)
                self.schedule(day, h, m, s, lambda rule=rule: self._atm(rule))

        trip = self.trip_on(day)
        for rule in (trip or {}).get("spend", []):
            for _ in range(self.count(rule["rate"])):
                minor = self.randint(*rule["amt"])
                h, m, s = self._time(*rule["hours"])
                self.schedule(day, h, m, s, lambda trip=trip, rule=rule, minor=minor: self._fx_spend(trip["card"], rule["party"], minor))
        for item in (trip or {}).get("fixed", []):
            if item["on"] == day.isoformat():
                self.schedule(day, item["hour"], self.randint(0, 59), self.randint(0, 59),
                              lambda trip=trip, item=item: self._fx_spend(trip["card"], item["party"], item["amount_minor"]))
        for sub in self.p.get("fx_subscriptions", []):
            if day.day == sub["day"]:
                self.schedule(day, 3, self.randint(0, 59), self.randint(0, 59),
                              lambda sub=sub: self._fx_spend(sub["card"], sub["party"], sub["amount_minor"]))

        for rule in [] if trip else self.p["spend"]:
            for _ in range(self.count(rule["rate"])):
                via = self.weighted(rule["via"])
                amount = self._spend_amount(rule)
                h, m, s = self._time(*rule["hours"])
                self.schedule(day, h, m, s, lambda rule=rule, via=via, amount=amount: self._spend(rule, via, amount))

        for idx, delay in self.p.get("failed", []):
            if idx == i:
                rules = [r for r in self.p["spend"] if any(self.inst[v[0]]["type"] == "BANK_ACCOUNT" and v[1] == "upi" for v in r["via"])]
                rule = self.rng.choice(rules)
                via = next(v for v in rule["via"] if self.inst[v[0]]["type"] == "BANK_ACCOUNT" and v[1] == "upi")
                amount = self._spend_amount(rule)
                h, m, s = self._time(*rule["hours"])
                self.schedule(day, h, m, s, lambda rule=rule, via=via, amount=amount, delay=delay: self._failed(rule, via, amount, delay))

        if day.month in QUARTER_END_MONTHS and day.day == last_day:
            for inst in self.inst.values():
                if inst["type"] == "BANK_ACCOUNT":
                    self.schedule(day, 22, 5, 0, lambda inst=inst: self._interest(inst))
                    if inst["_spec"].get("sms_charges"):
                        self.schedule(day, 22, 35, 0, lambda inst=inst: self._fee(inst))

    def _spend_amount(self, rule: dict) -> int:
        lo, hi = rule["amt"]
        step = rule.get("step", 1)
        rupees = self.randint(lo // step, hi // step) * step
        paise = self.rng.randrange(100) if rule.get("paise") and self.chance(700) else 0
        return _rs(rupees) + paise

    # ---------------------------------------------------------------- events

    def _income(self, who: str, to: str, channel: str, amount: int, sweep: dict | None = None):
        self.post(to, "INCOME", "CREDIT", amount, channel, party_key=who, category=None)
        if sweep and amount >= _rs(sweep["min_rs"]):
            moved = amount * sweep["pct"] // 100 // 10_000 * 10_000
            tomorrow = self.now.date() + timedelta(days=1)
            h, m, s = self._time(9, 12)
            self.schedule(tomorrow, h, m, s, lambda: self._transfer(to, sweep["to"], moved, sweep["channel"], "tax pot"))

    def _transfer(self, src: str, dst: str, amount: int, channel: str, note: str | None):
        holder = self.p["holder"]
        if self.move("INTERNAL_TRANSFER", src, dst, amount, channel, channel, debit_merchant=holder,
                     debit_vpa=f"{holder.split()[0].lower()}.{self.inst[dst]['last4']}@{ISSUERS[self.inst[dst]['issuer']]['vpa']}",
                     credit_merchant=holder, note=note) is None:
            self.skip("transfer", amount_paise=amount, src=src)

    def _own_elsewhere(self, rule: dict):
        """A move to the holder's own account at a bank Valo doesn't read: no credit leg arrives."""
        spec = self.p["own_elsewhere"]
        printing = rule["print"]
        channel = "imps" if printing == "imps" else "upi"
        amount = _rs(rule["amount_rs"])
        e = self.post(spec["from"], "INTERNAL_TRANSFER", "DEBIT", amount, channel,
                      merchant=rule.get("name", self.p["holder"]), vpa=spec["vpa"] if channel == "upi" else None,
                      counter_last4=spec["last4"] if channel == "imps" else None,
                      note=f"to own account at {ISSUERS[spec['bank']]['name']}")
        if e is None:
            self.skip("own_elsewhere", amount_paise=amount)
        elif channel == "upi":
            e["notify"] = printing == "upi"

    def _event(self, ev: dict):
        """A one-off posting on a fixed day: a lump sum into a fund, a redemption, a dividend."""
        amount = _rs(ev["amount_rs"]) + ev.get("paise", 0)
        if self.post(ev["instrument"], ev["kind"], ev["direction"], amount, ev["channel"], party_key=ev["party"]) is None:
            self.skip("event", party=ev["party"], amount_paise=amount)

    def _fixed(self, rule: dict):
        if isinstance(rule["amount_rs"], tuple):
            lo, hi = rule["amount_rs"]
            amount = _rs(self.randint(lo, hi)) + (self.rng.randrange(100) if rule.get("paise") else 0)
        else:
            amount = _rs(rule["amount_rs"])
        inst = self.inst[rule["from"]]
        via = self.debit_card_for(inst["id"]) if rule["channel"] == "debit_card" else None
        e = self.post(inst["id"], rule.get("kind", "PURCHASE"), "DEBIT", amount, rule["channel"], party_key=rule["party"],
                      category=rule.get("category"), via=via,
                      counter_last4=self.digits(4) if rule["channel"] == "imps" else None)
        if e is None:
            self.skip("fixed", party=rule["party"], amount_paise=amount)

    def _ensure_funds(self, inst: dict, amount: int) -> bool:
        if self.bal[inst["id"]] >= amount:
            return True
        unit = _rs(inst["_spec"]["topup_rs"])
        top = unit
        while self.bal[inst["id"]] + top < amount:
            top += unit
        bank = inst["funded_by"]
        app = ISSUERS[inst["issuer"]]
        if inst["type"] == "UPI_LITE":
            merchant, vpa, to_channel = "UPI Lite", f"upilite@{app['vpa']}", "upi_lite"
        else:
            merchant, vpa, to_channel = f"{app['name']} Wallet", f"addmoney@{app['vpa']}", "wallet"
        return self.move("TOPUP", bank, inst["id"], top, "upi", to_channel, debit_merchant=merchant, debit_vpa=vpa) is not None

    def _spend(self, rule: dict, via: tuple, amount: int):
        inst_id, channel, _ = via
        inst = self.inst[inst_id]
        if inst["type"] in ("UPI_LITE", "WALLET") and not self._ensure_funds(inst, amount):
            self.skip("spend", party=rule["party"], amount_paise=amount, reason="top-up failed")
            return
        dc = self.debit_card_for(inst_id) if channel == "debit_card" else None
        e = self.post(inst_id, "PURCHASE", "DEBIT", amount, channel, party_key=rule["party"], category=rule.get("category"), via=dc)
        if e is None:
            self.skip("spend", party=rule["party"], amount_paise=amount, reason="insufficient")
            return
        p = party(rule["party"])
        if p.get("returns") and channel not in ("cash",) and self.chance(self.p.get("refund_rate", 0)):
            refund = amount if self.chance(650) else amount * self.randint(30, 70) // 100
            delay = self.randint(4, 9)
            when = self.now.date() + timedelta(days=delay)
            h, m, s = self._time(10, 20)
            if not self.schedule(when, h, m, s, lambda e=e, refund=refund: self._refund(e, refund)):
                self.pending.append({"type": "REFUND", "for_txn_id": e["id"], "amount_paise": refund,
                                     "expected_on": when.isoformat()})

    def _fx_spend(self, card_id: str, party_key: str, minor: int):
        """A card spend in the merchant's currency, billed in rupees at the day's rate, then the markup."""
        currency = party(party_key)["currency"]
        rate = self.fx_rates[currency][self.now.date().isoformat()]
        billed = round(Fraction(minor * rate, RATE_SCALE))
        e = self.post(card_id, "PURCHASE", "DEBIT", billed, "card", party_key=party_key)
        if e is None:
            self.skip("fx_spend", party=party_key, amount_paise=billed)
            return
        e["fx"] = {"currency": currency, "amount_minor": minor, "rate": format_rate(rate)}
        markup = self.p["fx"].get("markup")
        if markup and card_id in markup["cards"]:
            fee = round(Fraction(billed * markup["permille"], 1000))
            fee += round(Fraction(fee * markup["gst_pct"], 100))
            f = self.post(card_id, "FEE", "DEBIT", fee, "charge", merchant=markup["merchant"], category="fees_interest",
                          check=False)
            f["fx_markup_of"] = e["id"]

    def _refund(self, orig: dict, amount: int):
        self.post(orig["instrument_id"], "REFUND", "CREDIT", amount, orig["channel"], party_key=orig["merchant_key"],
                  category=orig["category"], via=orig["via_instrument_id"],
                  links=[{"type": "REFUND_OF", "to": orig["id"]}])

    def _failed(self, rule: dict, via: tuple, amount: int, delay: int):
        inst_id, channel, _ = via
        e = self.post(inst_id, "FAILED", "DEBIT", amount, channel, party_key=rule["party"], category=rule.get("category"),
                      note="UPI payment failed after the debit; reversal expected")
        if e is None:
            self.skip("failed", amount_paise=amount)
            return
        retry = self.now + timedelta(minutes=self.randint(3, 9))
        if retry.date() == self.now.date():
            self.schedule(retry.date(), retry.hour, retry.minute, retry.second, lambda: self._spend(rule, via, amount))
        when = self.now.date() + timedelta(days=delay)
        h, m, s = self._time(9, 19)
        if not self.schedule(when, h, m, s, lambda e=e: self.post(e["instrument_id"], "REVERSAL", "CREDIT", e["amount_paise"], "upi",
                                                                   party_key=e["merchant_key"], category=e["category"], ref=e["ref_no"],
                                                                   links=[{"type": "REVERSAL_OF", "to": e["id"]}])):
            self.pending.append({"type": "REVERSAL", "for_txn_id": e["id"], "amount_paise": amount, "expected_on": when.isoformat()})

    def _mandate(self, mnd: dict):
        today = self.now.date().isoformat()
        amount = [a for a in mnd["amounts"] if a["from"] <= today][-1]["amount_paise"]
        e = self.post(mnd["instrument_id"], mnd["kind"], "DEBIT", amount, mnd["channel"], party_key=mnd["merchant_key"],
                      category=mnd["category"], mandate_id=mnd["id"], check=mnd["kind"] != "EMI")
        if e is None:
            self.skip("mandate", mandate=mnd["id"], amount_paise=amount)

    def _atm(self, rule: dict):
        bank = self.inst[rule["from"]]
        issuer = ISSUERS[bank["issuer"]]
        if self.move("ATM_WITHDRAWAL", rule["from"], rule["to"], _rs(rule["amount_rs"]), "atm", "cash",
                     debit_merchant=f"{issuer['short'][:4]} ATM {self.p['city']}") is None:
            self.skip("atm", amount_paise=_rs(rule["amount_rs"]))

    def _interest(self, inst: dict):
        amount = self.bal[inst["id"]] * INTEREST_PER_QUARTER[0] // INTEREST_PER_QUARTER[1]
        if amount > 0:
            self.post(inst["id"], "INTEREST", "CREDIT", amount, "interest")

    def _fee(self, inst: dict):
        self.post(inst["id"], "FEE", "DEBIT", SMS_CHARGES_PAISE, "charge", merchant="SMS Alert Charges",
                  category="fees_interest", check=False)

    def _statement(self, inst: dict):
        today = self.now.date()
        mine = [c for c in self.cycles if c["instrument_id"] == inst["id"]]
        if inst["type"] == "CREDIT_CARD" and mine:
            prev = mine[-1]
            unpaid = prev["total_due_paise"] - prev["paid_paise"]
            if unpaid > 0 and date.fromisoformat(prev["due_date"]) < today:
                interest = unpaid * CARD_INTEREST_PER_CYCLE[0] // CARD_INTEREST_PER_CYCLE[1]
                self.post(inst["id"], "INTEREST", "DEBIT", interest, "interest", merchant="Finance Charges",
                          category="fees_interest", check=False)
        total = self.bal[inst["id"]]
        if total <= 0:
            return
        if inst["type"] == "CREDIT_CARD":
            min_due = min(total, max(total * 5 // 100, MIN_DUE_FLOOR_PAISE))
        else:
            min_due = total
        due = today + timedelta(days=inst["due_offset_days"])
        cycle = {
            "id": f"{inst['id']}-cyc{len(mine) + 1}",
            "instrument_id": inst["id"],
            "statement_date": today.isoformat(),
            "due_date": due.isoformat(),
            "total_due_paise": total,
            "min_due_paise": min_due,
            "paid_paise": 0,
        }
        self.cycles.append(cycle)
        pay = inst["_spec"]["pay"]
        amount = total
        if pay["rule"] == "partial_first" and not mine:
            amount = min(total, min_due + _rs(pay["extra_rs"]))
        when = due - timedelta(days=pay["lead_days"])
        h, m, s = self._time(18, 22) if inst["type"] == "CREDIT_CARD" else self._time(10, 12)
        self.schedule(when, h, m, s, lambda: self._pay_bill(inst, cycle, amount))

    def _pay_bill(self, inst: dict, cycle: dict, amount: int):
        pay = inst["_spec"]["pay"]
        issuer = ISSUERS[inst["issuer"]]
        if inst["type"] == "CREDIT_CARD":
            merchant = f"{issuer['name']} Credit Card"
        else:
            merchant = issuer["name"]
        res = self.move("CARD_BILL_PAYMENT", pay["from"], inst["id"], amount, pay["channel"], pay["channel"],
                        debit_merchant=merchant, debit_vpa=f"{issuer['vpa']}.bill@{issuer['vpa']}",
                        credit_links=[{"type": "PAYS_CYCLE", "to": cycle["id"]}])
        if res is None:
            self.skip("bill", instrument=inst["id"], amount_paise=amount)
            return
        cycle["paid_paise"] += amount

    # ---------------------------------------------------------------- output

    def _result(self) -> dict:
        instruments = []
        for inst in self.inst.values():
            out = {k: v for k, v in inst.items() if not k.startswith("_")}
            out["closing_balance_paise"] = self.bal.get(inst["id"])
            instruments.append(out)
        kinds: dict[str, int] = defaultdict(int)
        for e in self.entries:
            kinds[e["kind"]] += 1
        p = self.p
        out = {
            "persona": p["key"],
            "seed": self.seed,
            "start_date": self.start.isoformat(),
            "days": self.days,
            "end_date": (self.end - timedelta(days=1)).isoformat(),
            "currency": "INR",
            "amount_unit": "paise",
            "profile": {
                "holder": p["holder"],
                "city": p["city"],
                "description": p["description"],
                "upi_app": p["upi_app"],
                "goals": [
                    {"id": g["id"], "name": g["name"], "target_paise": _rs(g["target_rs"]),
                     "target_date": g["target_date"], "tracking": g["tracking"]}
                    for g in p.get("goals", [])
                ],
            },
            "instruments": instruments,
            "mandates": self.mandates,
            "cycles": self.cycles,
            "transactions": self.entries,
            "pending_at_end": self.pending,
            "summary": {
                "transactions": len(self.entries),
                "by_kind": dict(sorted(kinds.items())),
                "skipped_for_insufficient_funds": len(self.skipped),
            },
        }
        if self.fx_rates:
            out["fx_rates"] = {c: {d: format_rate(r) for d, r in days.items()} for c, days in self.fx_rates.items()}
        return out


def parse_rate(text: str) -> int:
    """'90.4200' -> 904200 (rupees per unit x RATE_SCALE); exactly four decimals."""
    whole, frac = text.split(".")
    assert len(frac) == 4, text
    return int(whole) * RATE_SCALE + int(frac)


def format_rate(rate: int) -> str:
    return f"{rate // RATE_SCALE}.{rate % RATE_SCALE:04d}"


def simulate(persona: dict, seed: int, start: date, days: int) -> dict:
    return Simulator(persona, seed, start, days).run()
