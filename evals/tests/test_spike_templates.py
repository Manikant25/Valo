"""Unit tests for the template-learning prototype."""

from __future__ import annotations

from evals.spikes import templates

RECEIVED = "2026-03-20T13:26:40+05:30"
GOOD = {"is_txn": True, "kind": "PURCHASE", "amount": "292.00", "direction": "DEBIT", "account_last4": "8744",
        "merchant": "tiffin@zen", "ref_no": "607913128383", "balance": "46536.97", "date": "20-03-26"}
TEXT = ("Rs.292.00 debited from Zenora Bank A/c XX8744 on 20-03-26 to VPA tiffin@zen. UPI Ref No 607913128383. "
        "Avl Bal Rs.46536.97")


# ---------------------------------------------------------------- templates

def test_template_learns_and_parses_a_later_message():
    tpl = templates.learn(TEXT, "BP-ZENBNK-T", GOOD, "DEBIT", "m1")
    assert tpl is not None and tpl.sender == "ZENBNK"
    later = ("Rs.1,050.50 debited from Zenora Bank A/c XX8744 on 21-03-26 to VPA chai.stall@zen. UPI Ref No "
             "607999999999. Avl Bal Rs.45486.47")
    parsed = tpl.parse(later, RECEIVED)
    assert parsed == {"is_txn": True, "kind": None, "direction": "DEBIT", "amount": 105050, "balance": 4548647,
                      "date": "2026-03-21", "account_last4": "8744", "merchant": "chai.stall@zen",
                      "ref_no": "607999999999"}
    assert tpl.parse("Rs.50 credited to A/c XX8744", RECEIVED) is None


def test_template_refuses_values_not_in_text():
    assert templates.learn(TEXT, "BP-ZENBNK-T", dict(GOOD, merchant="somebody else"), "DEBIT") is None
    assert templates.learn(TEXT, "BP-ZENBNK-T", GOOD, None) is None


def test_sender_key():
    assert templates.sender_key("VM-TIDEBK-T") == templates.sender_key("AD-TIDEBK") == "TIDEBK"
    assert templates.sender_key("PayKite") == "PayKite"


def test_oracle_templates_are_precise_on_fixtures():
    from evals.spikes.run_templates import oracle_extractor, persona_messages
    msgs = persona_messages()["salaried"]
    res = templates.simulate(msgs, oracle_extractor, verify="confirmed")
    s = templates.summarise(res["rows"], res["templates"])
    assert s["precision_all_fields_but_kind"] == 1.0
    assert s["non_txn_matched_by_template"] == 0
    assert s["coverage_of_txn_messages"] > 0.8
