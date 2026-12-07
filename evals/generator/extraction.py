"""Extraction eval set for S1 Spike A.

* seen: messages in the 10 seen financial formats (plus seen noise), sampled
  from the persona fixtures.
* heldout: the same ledgers rendered in held-out formats the model never sees
  as few-shot examples.
* fewshot: a separate pool of seen-format examples (disjoint from the eval
  items) for prompts.

Each item carries the ground truth {is_txn, kind, amount, direction,
account_last4, merchant, ref_no, balance, date} with amounts in integer paise.
Sampling is round-robin across formats so every format is represented; about
a fifth of each split is noise (OTPs, promos, scams).
"""

from __future__ import annotations

import random
from datetime import timedelta

from .catalogue import Catalogue
from .render import LedgerView, NotRenderable, candidates, render_any

NOISE_SHARE = (1, 5)

ITEM_KEYS = ("id", "split", "format_id", "persona", "channel", "sender", "received_at", "class", "text",
             "truth", "ledger_ids", "related_ids", "source_message_id")


def _round_robin(order: list[str], pools: dict[str, list], n: int, take) -> list:
    out = []
    cursors = {k: 0 for k in order}
    while len(out) < n:
        progressed = False
        for k in order:
            if len(out) >= n:
                break
            pool = pools.get(k, [])
            while cursors[k] < len(pool):
                item = take(k, pool[cursors[k]])
                cursors[k] += 1
                if item is not None:
                    out.append(item)
                    progressed = True
                    break
        if not progressed:
            break
    return out


def build(ledgers: dict[str, dict], messages: dict[str, list[dict]], catalogue: Catalogue, seed: int, *,
          n_seen: int = 200, n_heldout: int = 100, fewshot_per_format: int = 3) -> tuple[list[dict], list[dict]]:
    rng = random.Random(f"valo-extraction:{seed}")
    personas = sorted(ledgers)

    # ---- seen split and few-shot pool, from the fixtures
    pools: dict[str, list[dict]] = {}
    for p in personas:
        for m in messages[p]:
            pools.setdefault(m["format_id"], []).append(m)
    for k in sorted(pools):
        rng.shuffle(pools[k])
    seen_fin = [f.id for f in catalogue.select(split="seen", noise=False)]
    seen_noise = [f.id for f in catalogue.select(split="seen", noise=True)]
    missing = [f for f in seen_fin + seen_noise if not pools.get(f)]
    if missing:
        raise ValueError(f"fixtures have no messages in seen formats {missing}")

    fewshot = []
    for fid in seen_fin:
        for m in pools[fid][:fewshot_per_format]:
            fewshot.append(_item(m, "fewshot", len(fewshot) + 1, source=m["id"]))
        pools[fid] = pools[fid][fewshot_per_format:]

    n_noise = n_seen * NOISE_SHARE[0] // NOISE_SHARE[1]
    seen_items = _round_robin(seen_fin, pools, n_seen - n_noise, lambda k, m: m)
    seen_items += _round_robin(seen_noise, pools, n_noise, lambda k, m: m)
    if len(seen_items) < n_seen:
        raise ValueError(f"only {len(seen_items)} seen messages available")
    items = [_item(m, "seen", i + 1, source=m["id"]) for i, m in enumerate(seen_items)]

    # ---- held-out split, rendered from the ledgers
    views = {p: LedgerView(ledgers[p]) for p in personas}
    held = catalogue.select(split="heldout")
    cand: dict[str, list] = {}
    for f in held:
        lst = [(p, s) for p in personas for s in candidates(f, views[p])]
        if not lst:
            raise ValueError(f"held-out format {f.id} has nothing to render from")
        rng.shuffle(lst)
        cand[f.id] = lst

    def take(fid: str, ps):
        p, subject = ps
        f = catalogue.by_id(fid)
        if f.source == "noise":
            subject = subject + timedelta(hours=rng.randint(-4, 9), minutes=rng.randint(0, 59), seconds=rng.randint(0, 59))
        try:
            msg = render_any(f, views[p], rng, subject)
        except NotRenderable:
            return None
        msg["persona"] = p
        return msg

    held_fin = [f.id for f in held if not f.is_noise]
    held_noise = [f.id for f in held if f.is_noise]
    n_noise = n_heldout * NOISE_SHARE[0] // NOISE_SHARE[1]
    held_items = _round_robin(held_fin, cand, n_heldout - n_noise, take)
    held_items += _round_robin(held_noise, cand, n_noise, take)
    if len(held_items) < n_heldout:
        raise ValueError(f"only {len(held_items)} held-out messages renderable")
    items += [_item(m, "heldout", i + 1, source=None) for i, m in enumerate(held_items)]
    return items, fewshot


def _item(m: dict, split: str, n: int, *, source: str | None) -> dict:
    row = dict(m)
    row["id"] = f"x-{split}-{n:03d}"
    row["split"] = split
    row["source_message_id"] = source
    return {k: row[k] for k in ITEM_KEYS}
