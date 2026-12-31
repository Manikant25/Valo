from __future__ import annotations

from evals.spikes import session_extraction as se


def _item(i: int, merchant: str) -> dict:
    return {"id": f"m{i}", "sender": "AX-KESTRL-S", "channel": "sms", "text": f"text {i}",
            "truth": {"merchant": merchant, "ref_no": None, "amount": 100 * i, "account_last4": None,
                      "balance": None}}


def test_sessions_cut_one_fixed_order_for_every_size():
    items = [_item(i, "x") for i in range(10)]
    three = se.sessions(items, 3)
    one = se.sessions(items, 1)
    assert [len(s) for s in three] == [3, 3, 3, 1]
    assert [i["id"] for s in three for i in s] == [i["id"] for s in one for i in s]


def test_session_messages_hold_earlier_turns_with_the_model_s_replies():
    a, b = _item(1, "a"), _item(2, "b")
    msgs = se.session_messages("SYSTEM", [(a, '{"is_txn": false}')], b)
    assert [m["role"] for m in msgs] == ["system", "user", "assistant", "user"]
    assert msgs[2]["content"] == '{"is_txn": false}'
    assert msgs[3]["content"].endswith("text 2")


def test_carried_over_counts_a_wrong_value_copied_from_the_message_before():
    items = {i["id"]: i for i in (_item(1, "CAFE ONE"), _item(2, "SHOP TWO"))}
    records = [
        {"id": "m1", "position": 1, "pred": {"merchant": "CAFE ONE"}},
        {"id": "m2", "position": 2, "pred": {"merchant": "CAFE ONE"}},
    ]
    assert se.carried_over(items, records) == 1
    records[1]["pred"] = {"merchant": "SHOP TWO"}
    assert se.carried_over(items, records) == 0
