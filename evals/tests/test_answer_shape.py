"""The answer-shape checks (#274): length, time, tone and Markdown. Synthetic answers only."""

from evals.harness import answer_shape as shape


def test_robotic_phrases_and_emoji_are_found_whatever_the_case():
    assert shape.robotic("Based on the data provided, you spent ₹1,200. I hope this helps!") == [
        "based on the data provided", "i hope this helps", "hope this helps"]
    assert shape.robotic("As an AI, I can't say.") == ["as an ai"]
    assert shape.robotic("You spent ₹1,200 🎉") == ["emoji"]


def test_a_closing_line_that_restates_the_answer_is_filler():
    answer = "You have two recurring payments: Streamly ₹649 and TuneBox ₹119. These are the key figures for them."
    assert shape.robotic(answer) == ["filler closer"]
    assert shape.robotic("You spent ₹900 less. This shows a decrease in your spending.") == ["filler closer"]
    # A caveat as the last sentence is not filler.
    assert shape.robotic("You spent ₹900 this year. I can't work out your savings rate yet.") == []
    assert shape.robotic("This shows nothing yet.") == []
    # A closing line with a new figure adds something.
    assert shape.robotic("You spent ₹900 less. This represents a 14% decrease.") == []


def test_a_warm_plain_answer_is_not_robotic():
    assert shape.robotic("You've spent ₹1,200 on food this month, a bit more than last month.") == []
    assert shape.robotic(None) == []


def test_formats_used_are_named():
    answer = "You spent **₹1,200**.\n\n- Rent ₹900\n- Food ₹300\n\n1. One\n\n> Note\n\n### Months"
    assert shape.formats(answer) == {"used": ["bold", "bullets", "numbered", "heading", "quote"], "broken": []}


def test_a_good_table_is_used_and_not_broken():
    table = "| Month | Spent |\n|---|---:|\n| Nov | ₹900 |\n| Dec | ₹1,200 |"
    assert shape.formats(table) == {"used": ["table"], "broken": []}


def test_broken_markdown_is_named():
    assert shape.formats("You spent **₹1,200.")["broken"] == ["unclosed bold"]
    assert shape.formats("| Month | Spent |\n| Nov | ₹900 |")["broken"] == ["table without delimiter row"]
    assert shape.formats("| A | B |\n|---|---|\n| x |")["broken"] == ["table rows of different widths"]


def test_one_pipe_line_is_a_sentence_not_a_table():
    assert shape.formats("Rent | food")["used"] == []


def test_an_answer_cut_mid_sentence_is_unfinished():
    assert shape.unfinished("You spent ₹1,200 this month, mostly on")
    assert not shape.unfinished("You spent ₹1,200 this month.")
    assert not shape.unfinished("Top costs:\n- Rent ₹900")
    assert not shape.unfinished("| Month | Spent |\n|---|---|\n| Nov | ₹900 |")
    assert not shape.unfinished("You spent **₹1,200**")
    assert not shape.unfinished("")


def test_timing_reads_the_answer_turn_and_the_time_to_its_first_word():
    asked = {"outcome": "answered", "turns": [
        {"wall_ms": 800, "prompt_ms": 400, "decode_tokens": 20},
        {"wall_ms": 1000, "prompt_ms": 150.4, "decode_tokens": 42},
    ]}
    assert shape.timing(asked) == {"answer_tokens": 42, "answer_turn_ms": 1000, "first_word_ms": 950}
    assert shape.timing({"outcome": "failed", "turns": []})["first_word_ms"] is None


def test_shape_of_an_answered_reply():
    row = shape.shape({"outcome": "answered", "answer": "You spent **₹1,200**.", "turns": [
        {"wall_ms": 900, "prompt_ms": 300, "decode_tokens": 9}]})
    assert row["answer_words"] == 3
    assert row["formats"]["used"] == ["bold"]
    assert row["robotic"] == [] and not row["unfinished"]


def test_a_caveat_on_a_plain_figure_question_is_unneeded():
    asked = {"outcome": "answered", "turns": [],
             "answer": "You spent a total of ₹4,120 in March, but I cannot tell you more about that specific spending."}
    row = shape.shape(asked, "how much did I spend in March")
    assert row["unneeded_caveat"] == ["cannot tell you more", "i cannot tell"]
    assert row["stiff"] == ["a total of", "cannot"]
    assert shape.shape({**asked, "answer": "You spent ₹4,120 in March."}, "how much did I spend in March")[
        "unneeded_caveat"] == []


def test_a_caveat_is_fair_when_the_question_asked_for_more():
    asked = {"outcome": "answered", "turns": [],
             "answer": "You spent ₹4,120 this month. I can't work out a weekly average yet."}
    assert shape.shape(asked, "what is my average weekly spend")["unneeded_caveat"] == []
    assert shape.shape(asked, "how much did I spend this month")["unneeded_caveat"] == ["can't work out"]
    assert shape.asks_more("how much did I save") and not shape.asks_more("how much did I spend this quarter")
    assert shape.asks_more("food but not the hostel mess") and shape.asks_more("how much money do i have right now")
