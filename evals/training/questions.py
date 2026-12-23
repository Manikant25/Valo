"""Synthetic chat questions with their target tool call, for LoRA training data (#42).

Pure Python and deterministic for a seed: templates per intent, filled from a generator persona's
ledger (merchants, goals, accounts), so the same function runs in a pytest without tools-cli. The
target is written with the generator's ids (as the eval sets are); `build_tools` maps instrument
ids to the ledger's and checks every call on the real tools before it becomes a training example.

English only by default. `languages=("en", "hinglish")` adds the few Latin-script Hinglish
templates kept for later (no Devanagari). Advice and scam questions are never generated: the
safety gate answers them before the model runs, so the model never sees them in the app.
"""

from __future__ import annotations

import random
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path

from evals.generator.io import read_json

PERSONAS = ("salaried", "freelancer", "student", "family")

# Range name -> how a user says it (English). Each phrase reads after a verb: "spent {r}".
RANGES_EN = {
    "today": ["today", "so far today"],
    "yesterday": ["yesterday"],
    "this_week": ["this week", "so far this week"],
    "last_week": ["last week", "in the previous week"],
    "this_month": ["this month", "so far this month", "in the current month"],
    "last_month": ["last month", "in the previous month"],
    "last_30_days": ["in the last 30 days", "over the past 30 days", "in the past month or so"],
    "last_90_days": ["in the last 90 days", "over the past three months", "in the last quarter"],
    "this_year": ["this year", "so far this year", "since January"],
    "since_payday": ["since payday", "since my salary came in", "since I last got paid"],
}
RANGES_HI = {
    "today": ["aaj"], "yesterday": ["kal"], "this_week": ["is hafte"], "last_week": ["pichle hafte"],
    "this_month": ["is mahine"], "last_month": ["pichle mahine"], "this_year": ["is saal"],
}

# Category -> English words a user would use for it.
CATEGORIES_EN = {
    "food_delivery": ["food delivery", "delivery apps", "ordering food in"],
    "groceries": ["groceries", "grocery shopping", "vegetables and household supplies"],
    "dining_out": ["eating out", "restaurants", "cafes and restaurants"],
    "transport": ["cabs and autos", "transport", "rides and commuting"],
    "fuel": ["fuel", "petrol"],
    "shopping": ["shopping", "online shopping"],
    "bills_utilities": ["bills and utilities", "electricity and phone bills", "utility bills"],
    "rent": ["rent"],
    "emi_loans": ["EMIs", "loan instalments"],
    "subscriptions": ["subscriptions", "streaming subscriptions"],
    "health": ["health", "medicines and doctors", "pharmacy"],
    "education": ["education", "courses"],
    "travel": ["travel", "trips"],
    "entertainment": ["entertainment", "movies"],
    "family_p2p": ["money sent to family", "transfers to family"],
    "fees_interest": ["bank fees and interest"],
}
CHANNELS_EN = {
    "credit_card": ["my credit cards", "credit card"],
    "debit_card": ["my debit card"],
    "bnpl": ["pay-later"],
    "account": ["bank transfers and UPI from my account"],
    "stored_value": ["UPI Lite and wallets"],
}
GROUP_BY_EN = {
    "category": ["by category", "split by category", "category-wise"],
    "merchant": ["by merchant", "per shop", "merchant by merchant"],
    "channel": ["by payment method", "split by card, UPI and cash"],
    "instrument": ["per account and card", "by account"],
}
ITEMS = [("pair of shoes", 4500), ("smartwatch", 12000), ("weekend trip", 18000), ("new mattress", 22000),
         ("gaming console", 35000), ("tablet", 28000), ("birthday gift", 2500), ("bicycle", 9500),
         ("microwave", 7800), ("set of books", 1800), ("cooking class", 3200), ("winter coat", 6400),
         ("guitar", 11000), ("camera lens", 42000), ("office chair", 8900), ("air purifier", 14500)]
CUTS = [(10, "10%"), (15, "15%"), (20, "a fifth"), (25, "a quarter"), (30, "30%"), (50, "half"), (40, "40%")]
LIMITS = [3, 5, 10]

# Weak spots on today's main (#141 unscoped balance questions, recurring, goal and forgotten
# arguments) get a larger share; the rest stay in so the model doesn't forget them.
WEIGHTS = {
    "total": 10, "total_category": 8, "total_merchant": 5, "total_channel": 3, "total_group": 5, "cash_flow": 4,
    "compare": 6, "compare_category": 6, "owed": 6, "dues": 5, "safe": 5, "afford": 6, "afford_goal": 3,
    "goal": 4, "goal_one": 5, "cut": 4, "cut_goal": 3, "recurring": 8, "refunds": 5, "avoidable": 4,
    "unexplained": 4, "balance": 10, "balance_account": 6, "list": 4, "list_paid": 6, "chat": 2,
}

# Templates per intent, English. Slots: {r} range phrase, {r2} a second one, {c} category words,
# {m} merchant, {ch} channel words, {g} group-by words, {item}/{amt} affordability, {goal} goal
# name, {cut} cut words, {acct} an account's name, {n} a list limit.
T_EN: dict[str, list[str]] = {
    "total": ["What's my total spending {r}?", "How much money have I spent {r}?", "Tell me my spend {r}.",
              "What did everything cost me {r}?", "Give me my overall spending {r}.",
              "How much went out on purchases {r}?", "Sum up what I spent {r}.",
              "What's the damage {r}?", "I want to know my total outgoings {r}."],
    "total_category": ["What did {c} cost me {r}?", "How much went on {c} {r}?", "My {c} spending {r}?",
                       "Tell me how much I paid for {c} {r}.", "What's the total for {c} {r}?",
                       "How much went towards {c} {r}?"],
    "total_merchant": ["What have I paid {m} {r}?", "How much went to {m} {r}?", "My spending at {m} {r}?",
                       "Total I gave {m} {r}?"],
    "total_channel": ["What did I put on {ch} {r}?", "How much was spent through {ch} {r}?"],
    "total_group": ["Break down my spending {r} {g}.", "Show my spending {r}, {g}.",
                    "What did I spend {r}? Show it {g}.", "Spending {r} {g}, please."],
    "cash_flow": ["What's my money in versus money out {r}?", "Did I earn more than I spent {r}? Cash in and out.",
                  "How much came into my accounts and how much left {r}?", "Net flow of money {r}?",
                  "Show income against outgoings {r}."],
    "compare": ["Is my spending up or down compared with {r2}?", "How does {r} stack up against {r2}?",
                "Am I spending less {r} than {r2}?", "Compare {r} and {r2} for me.",
                "Did {r} cost more than {r2}?"],
    "compare_category": ["How does {c} {r} compare with {r2}?", "Has spending on {c} gone up versus {r2}?",
                         "{c} spending: {r} against {r2}?", "Am I spending more on {c} {r} than {r2}?"],
    "owed": ["How much do I owe across my cards?", "What's the outstanding on my credit cards?",
             "What's pending on my cards and pay-later?", "Card dues in total, please.",
             "How much credit card balance is unpaid?", "Do I have any debt on my cards right now?",
             "Is my card bill fully cleared?", "Which card has the biggest amount owed?",
             "What's the amount owed on my pay-later account?", "Total I still have to repay on cards?",
             "Remind me what my cards are carrying right now.", "Are any of my cards overdue?",
             "How much is owed on each card?", "What's my combined credit card balance?",
             "Do I still owe money on my card bill?", "What's left to clear on my cards?"],
    "dues": ["What payments are coming up {r}?", "Anything due {r}?", "Which bills do I still have to pay {r}?",
             "Any EMI or card bill due {r}?", "List upcoming dues {r}."],
    "safe": ["How much can I safely spend each day?", "What's my safe-to-spend number?",
             "What's my daily spending allowance till payday?", "How much room do I have in my budget today?",
             "Can I spend freely until next salary? What's the daily limit?", "What can I spend per day now?",
             "Safe daily spend?", "How much is left for each day until salary?", "Am I within budget till payday?",
             "What's my per-day limit right now?", "How tight is money until my next salary?",
             "Give me a daily spending number I can stick to.", "Do I have spare money this month?"],
    "afford": ["Can I afford a {amt_text} {item}?", "Is it okay to buy a {amt_text} {item} now?",
               "Do I have enough for a {amt_text} {item}?", "Would a {amt_text} {item} hurt my budget?",
               "I'm thinking of a {item} for {amt_text}. Can I manage it?"],
    "afford_goal": ["Would a {amt_text} {item} set back my {goal} goal?",
                    "If I buy a {amt_text} {item}, does my {goal} goal slip?",
                    "Can I get a {amt_text} {item} without hurting {goal}?"],
    "goal": ["How are my goals looking?", "Show progress on all my goals.", "Am I saving enough for my goals?",
             "Where do my savings goals stand?", "Status of my goals?",
             "Am I keeping up with my savings targets?", "Any goal falling behind?", "Goal check, please.",
             "How far along are my goals?", "Are my savings plans on schedule?", "Which goal needs more money?"],
    "goal_one": ["How much more do I need for {goal}?", "Am I on track for {goal}?",
                 "What's the progress on my {goal} goal?", "Will I hit the {goal} target in time?",
                 "When will {goal} be fully funded?",
                 "How is {goal} going?", "Is {goal} behind schedule?", "What's left to save for {goal}?",
                 "{goal}: how close am I?"],
    "cut": ["What do I save if I cut {c} by {cut}?", "If I spend {cut} less on {c}, what's the saving?",
            "Cutting {c} by {cut}: how much would that free up?",
            "How much would going to {m} {cut} less save me?"],
    "cut_goal": ["If I cut {c} by {cut}, when would I reach {goal}?",
                 "Would trimming {c} by {cut} help {goal}? By how much?"],
    "recurring": ["What do I pay every month automatically?", "Which subscriptions are active?",
                  "What are my standing payments and mandates?", "Show my regular monthly charges.",
                  "Which bills repeat every month?", "Do I have any autopay mandates?",
                  "What recurring charges hit my card?", "Which EMIs and subscriptions do I have?",
                  "When is my next subscription renewal?", "Did a subscription price change recently?",
                  "What gets debited on its own each month?", "Show all my repeating payments.",
                  "Which services charge me on a schedule?", "What's set to auto-debit from my account?",
                  "How much do my subscriptions add up to?", "Which recurring payments went up in price?",
                  "Any subscriptions I might not be using?", "What fixed costs come out every month?",
                  "List my EMIs.", "What are all my auto-debits?", "Which mandates are set up on my card?",
                  "When does my phone plan renew?"],
    "refunds": ["Is any refund still pending?", "Did my failed payment come back?",
                "Which refunds haven't reached me yet?", "Any money stuck from a cancelled order?",
                "Has the refund for my returned order come in?", "Is there a reversal I'm still waiting for?",
                "Did the shop return my money yet?", "Any failed UPI payment not reversed?",
                "Am I owed money back from any merchant?", "Which refunds are overdue?",
                "Did my money come back after the payment failed?", "Any pending reversals on my account?"],
    "avoidable": ["What charges could I have avoided {r}?", "Did I pay any interest or late fees {r}?",
                  "Any bank charges {r}?", "Which fees did I pay {r}?", "Have I been paying avoidable costs {r}?"],
    "unexplained": ["How much cash is unaccounted for {r}?", "Which ATM withdrawals did I not track {r}?",
                    "What money left without a record {r}?", "Any untracked wallet top-ups {r}?"],
    "balance": ["Why is my bank balance lower {r}?", "Where did all my money go {r}?",
                "What drained my account {r}?", "My balance fell {r}. Why?",
                "Explain why my account has less money {r}.", "What were the biggest drains on my balance {r}?",
                "How did my balance change {r}?", "Why am I running low {r}?",
                "What ate my salary {r}?", "Money keeps disappearing. What happened {r}?",
                "Why is there less in the bank {r}?", "What were the big outflows from my accounts {r}?",
                "Where has my bank money gone {r}?", "Why did my savings shrink {r}?",
                "What used up my balance {r}?"],
    "balance_account": ["Why did my {acct} balance drop {r}?", "What took money out of my {acct} {r}?",
                        "Explain the change in my {acct} {r}.", "Where did the money in my {acct} go {r}?",
                        "Break down the outflows from my {acct} {r}.", "My {acct} is lower {r}. What happened?",
                        "Which payments hit my {acct} hardest {r}?", "Walk me through my {acct} {r}.",
                        "What pulled the {acct} down {r}?"],
    "list": ["Show my {c} transactions {r}.", "List what I paid {m} {r}.", "Show my last {n} transactions.",
             "List my {c} payments {r}."],
    "list_paid": ["Have I paid {m} {r}?", "Did the {m} payment go through {r}?", "Did I pay for {c} {r}?",
                  "When did I last pay {m}?"],
}
T_HI: dict[str, list[str]] = {
    "total": ["{r} total kitna kharcha ho gaya?", "{r} maine kitne paise udaaye?"],
    "total_category": ["{r} {c} pe kitna laga?"],
    "owed": ["Cards pe abhi kitna baaki hai?"],
    "balance": ["{r} mera paisa kahan gaya?", "{r} account mein paise kam kyun hain?"],
    "recurring": ["Har mahine kaun se payments apne aap katte hain?"],
}
CHAT_EN = [("Hello", "Hi! Ask me about your spending, bills, cards or savings."),
           ("Good morning", "Good morning! Ask me anything about your spending, bills or goals."),
           ("Thank you so much", "Happy to help!"),
           ("How do you work?", "I read your money messages on this phone and answer questions about spending, "
                                "cards, bills, refunds and goals."),
           ("Can you pay my electricity bill?", "I can't move money. I can only read your data and answer "
                                                "questions about it."),
           ("Is my data sent to a server?", "No. Your data and the model stay on this phone.")]

# Ranges each intent may take (others make no sense for it).
INTENT_RANGES = {
    "dues": ["today", "this_week", "this_month"],
    "avoidable": ["this_month", "last_month", "last_30_days", "last_90_days", "this_year"],
    "unexplained": ["this_week", "this_month", "last_month", "last_30_days", "this_year"],
    "balance": ["this_week", "this_month", "last_month", "last_30_days", "last_90_days", "since_payday"],
    "balance_account": ["this_month", "last_month", "last_30_days", "this_week"],
    "list": ["today", "yesterday", "this_week", "last_week", "this_month", "last_month"],
    "list_paid": ["this_month", "last_month", "this_week"],
}
COMPARE_PAIRS = [("this_month", "last_month"), ("this_week", "last_week"), ("today", "yesterday")]


@dataclass(frozen=True)
class Persona:
    """What a question can name for one persona: merchants with their category, goals, accounts."""
    name: str
    merchants: list[tuple[str, str]]
    goals: list[tuple[str, str]]
    accounts: list[tuple[str, str]] = field(default_factory=list)  # (generator id, how a user names it)


def load_persona(fixtures: Path, name: str, min_purchases: int = 5) -> Persona:
    """Reads a generator v1 ledger: merchants seen at least `min_purchases` times, goals, bank accounts."""
    ledger = read_json(fixtures / name / "ledger.json")
    counts = Counter((t["merchant"], t["category"]) for t in ledger["transactions"]
                     if t["kind"] == "PURCHASE" and t.get("merchant") and t.get("category"))
    merchants = sorted(mc for mc, n in counts.items() if n >= min_purchases)
    goals = [(g["id"], g["name"]) for g in ledger["profile"].get("goals", [])]
    banks = [i for i in ledger["instruments"] if i["type"] == "BANK_ACCOUNT"]
    issuers = Counter(i["issuer_name"] for i in banks)
    accounts = [(i["id"], f"{i['issuer_name']} account" if issuers[i["issuer_name"]] == 1
                 else f"account ending {i['last4']}") for i in banks]
    return Persona(name, merchants, goals, accounts)


# The same words for another persona (another ledger, snapshot and result) may repeat this often.
MAX_REPEATS = 2


def generate(personas: list[Persona], n: int, seed: int, languages: tuple[str, ...] = ("en",)) -> list[dict]:
    """Up to `n` questions with their target calls: a text at most MAX_REPEATS times, once per persona."""
    rng = random.Random(f"valo-training-questions:{seed}")
    intents = sorted(WEIGHTS)
    weights = [WEIGHTS[i] for i in intents]
    out: list[dict] = []
    seen: Counter = Counter()
    attempts = 0
    while len(out) < n and attempts < n * 50:
        attempts += 1
        persona = rng.choice(personas)
        language = rng.choice(languages)
        intent = rng.choices(intents, weights)[0]
        q = _one(rng, persona, intent, language)
        if q is None:
            continue
        text = q["question"].lower()
        if seen[(text, persona.name)] or seen[text] >= MAX_REPEATS:
            continue
        seen[text] += 1
        seen[(text, persona.name)] += 1
        q["id"] = f"t-{len(out) + 1:05d}"
        out.append(q)
    return out


def _one(rng: random.Random, p: Persona, intent: str, language: str) -> dict | None:
    if intent == "chat":
        if language != "en":
            return None
        question, answer = rng.choice(CHAT_EN)
        return _q(p, intent, language, question, None, answer=answer)
    templates = (T_EN if language == "en" else T_HI).get(intent)
    if not templates:
        return None
    ranges = RANGES_EN if language == "en" else RANGES_HI
    template = rng.choice(templates)
    slots: dict = {}
    allowed = [r for r in INTENT_RANGES.get(intent, list(ranges)) if r in ranges]
    rng_name = rng.choice(allowed)
    slots["r"] = _phrase(rng, ranges, rng_name, intent)
    args: dict
    tool: str
    if intent.startswith("compare"):
        a, b = rng.choice([pr for pr in COMPARE_PAIRS if pr[0] in ranges and pr[1] in ranges])
        rng_name = a
        slots["r"], slots["r2"] = ranges[a][0], ranges[b][0]
    if "{c}" in template or "{m}" in template:
        if "{m}" in template:
            if not p.merchants:
                return None
            merchant, category = rng.choice(p.merchants)
            slots["m"] = merchant
            flt = {"merchants": [merchant]}
        else:
            category = rng.choice(sorted(CATEGORIES_EN))
            words = CATEGORIES_EN[category]
            slots["c"] = words[0] if intent.startswith("list") else rng.choice(words)
            flt = {"categories": [category]}
    else:
        flt = None
    if intent == "total":
        tool, args = "get_total_spend", {"range": rng_name, "view": "spent"}
    elif intent in ("total_category", "total_merchant"):
        tool, args = "get_total_spend", {"range": rng_name, "view": "spent", "filter": flt}
    elif intent == "total_channel":
        channel = rng.choice(sorted(CHANNELS_EN))
        slots["ch"] = rng.choice(CHANNELS_EN[channel])
        tool, args = "get_total_spend", {"range": rng_name, "view": "spent", "filter": {"channels": [channel]}}
    elif intent == "total_group":
        group = rng.choice(sorted(GROUP_BY_EN))
        slots["g"] = rng.choice(GROUP_BY_EN[group])
        tool, args = "get_total_spend", {"range": rng_name, "view": "spent", "group_by": group}
    elif intent == "cash_flow":
        tool, args = "get_total_spend", {"range": rng_name, "view": "cash_flow"}
    elif intent == "compare":
        tool, args = "compare_periods", {"range_a": a, "range_b": b, "view": "spent"}
    elif intent == "compare_category":
        tool, args = "compare_periods", {"range_a": a, "range_b": b, "view": "spent", "filter": flt}
    elif intent == "owed":
        tool, args = "get_owed", {}
    elif intent == "dues":
        tool, args = "get_upcoming_dues", {"range": rng_name}
    elif intent == "safe":
        tool, args = "get_safe_to_spend", {}
    elif intent in ("afford", "afford_goal"):
        item, amount = rng.choice(ITEMS)
        slots["item"], slots["amt_text"] = item, f"₹{amount:,}" if rng.random() < 0.5 else f"{amount:,}"
        args = {"amount": amount}
        if intent == "afford_goal":
            if not p.goals:
                return None
            goal_id, slots["goal"] = _goal(rng, p)
            args["goal_id"] = goal_id
        tool = "check_affordability"
    elif intent == "goal":
        tool, args = "get_goal_status", {}
    elif intent == "goal_one":
        if not p.goals:
            return None
        goal_id, slots["goal"] = _goal(rng, p)
        tool, args = "get_goal_status", {"goal_id": goal_id}
    elif intent in ("cut", "cut_goal"):
        percent, slots["cut"] = rng.choice(CUTS)
        args = {"filter": flt, "percent": percent}
        if intent == "cut_goal":
            if not p.goals:
                return None
            goal_id, slots["goal"] = _goal(rng, p)
            args["goal_id"] = goal_id
        tool = "simulate_cut"
    elif intent == "recurring":
        tool, args = "get_recurring", {}
    elif intent == "refunds":
        tool, args = "get_pending_refunds", {}
    elif intent == "avoidable":
        tool, args = "get_avoidable_costs", {"range": rng_name}
    elif intent == "unexplained":
        tool, args = "get_unexplained_outflows", {"range": rng_name}
    elif intent == "balance":
        tool, args = "explain_balance_change", {"range": rng_name}
    elif intent == "balance_account":
        if not p.accounts:
            return None
        account_id, slots["acct"] = rng.choice(p.accounts)
        tool, args = "explain_balance_change", {"instrument": account_id, "range": rng_name}
    elif intent in ("list", "list_paid"):
        if "{n}" in template:
            slots["n"] = rng.choice(LIMITS)
            tool, args = "list_transactions", {"range": "last_30_days", "limit": slots["n"]}
        elif "When did I last" in template:
            tool, args = "list_transactions", {"range": "last_30_days", "filter": flt, "limit": 1}
        else:
            args = {"range": rng_name, "filter": flt}
            if intent == "list_paid":
                args["limit"] = 5
            tool = "list_transactions"
    else:
        raise ValueError(intent)
    if "{" in template and any(k not in slots for k in _fields(template)):
        return None
    text = template.format(**slots)
    return _q(p, intent, language, text[0].upper() + text[1:], {"tool": tool, "args": args})


def _goal(rng: random.Random, p: Persona) -> tuple[str, str]:
    goal_id, name = rng.choice(p.goals)
    return goal_id, name[0].lower() + name[1:]


FREE_PHRASING = {"total", "total_category", "total_merchant", "total_channel", "total_group", "cash_flow"}


def _phrase(rng: random.Random, ranges: dict, name: str, intent: str) -> str:
    """How the range is said: any wording for spending totals, the plain one elsewhere."""
    return rng.choice(ranges[name]) if intent in FREE_PHRASING else ranges[name][0]


def _fields(template: str) -> list[str]:
    import string
    return [f for _, f, _, _ in string.Formatter().parse(template) if f]


def _q(p: Persona, intent: str, language: str, question: str, expected: dict | None, *,
       answer: str | None = None) -> dict:
    row = {"persona": p.name, "intent": intent, "language": language, "question": question, "expected": expected}
    if answer is not None:
        row["answer"] = answer
    return row
