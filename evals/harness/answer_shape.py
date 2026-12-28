"""The shape of an answer (#274): how long it is, how long it took, how it reads, and its Markdown.

Answers have no word cap any more: their length follows the question, and they may use Markdown
(bold for the key figure, a list for three or more points, a table for several items across two
or more values). What the evals watch so that doesn't go wrong:

- **Length and time:** the answer's words and tokens, the answer turn's decode time, and the time
  to its first word (every earlier turn plus the answer turn's prefill; llama-server answers whole,
  so the first token comes right after the prefill).
- **Unfinished answers:** one that stops mid-sentence (a token ceiling hit, say).
- **Robotic answers:** stock bot phrases ("As an AI", "Based on the data provided", "I hope this
  helps", ...). The owner asked for warm answers that read like a person, not a bot.
- **Formatting:** which Markdown an answer uses, and what is broken in it (an unclosed `**`, a
  table without its delimiter row or with rows of different widths). The chat draws broken Markdown
  as words, never as syntax, but a broken table loses its columns.
"""

from __future__ import annotations

import re

# Stock phrases of a bot, not of a person. Lowercase; matched as substrings of the lowercased answer.
ROBOTIC_PHRASES = (
    "as an ai",
    "as a language model",
    "as an assistant",
    "i am an ai",
    "i'm an ai",
    "based on the data provided",
    "based on the provided data",
    "based on the information",
    "i can certainly",
    "hello there",
    "that's a great",
    "that's a thoughtful",
    "based on the results",
    "based on the result",
    "according to the data",
    "according to the results",
    "here is the information you requested",
    "here's the information you requested",
    "i hope this helps",
    "hope this helps",
    "let me know if you have any other questions",
    "let me know if you need anything else",
    "feel free to ask",
    "is there anything else i can help",
    "thank you for your question",
    "great question",
    "certainly!",
    "i apologize for any inconvenience",
    "the tool returned",
    "the tool could",
    "the tool only",
    "this tool",
    "the result shows",
    "the data shows",
)

_EMOJI = re.compile("[\U0001F300-\U0001FAFF\u2600-\u27BF]")


# A last sentence that only restates the answer ("These are the key figures for your recurring
# payments.", "This shows a decrease in your spending."): filler the owner doesn't want.
_FILLER_CLOSER = re.compile(
    r"^(?:these are the|this shows|this represents|this means that|this is a summary|overall,|in summary|"
    r"in short,|to summari[sz]e)\b")


def robotic(answer: str | None) -> list[str]:
    """The stock bot phrases in an answer, a filler closing sentence, and "emoji" when it has any."""
    text = (answer or "").lower().replace("’", "'")
    found = [p for p in ROBOTIC_PHRASES if p in text]
    sentences = [s.strip() for s in re.split(r"(?<=[.!?])\s+|\n+", text.strip()) if s.strip()]
    # Only when it adds nothing: "This represents a 14% decrease." gives a new figure, so it stays.
    if len(sentences) > 1 and _FILLER_CLOSER.match(sentences[-1]) and not any(c.isdigit() for c in sentences[-1]):
        found.append("filler closer")
    if _EMOJI.search(answer or ""):
        found.append("emoji")
    return found


_BOLD = re.compile(r"\*\*[^*\n]+\*\*")
_BULLET = re.compile(r"^\s*[-*+]\s+\S", re.M)
_NUMBERED = re.compile(r"^\s*\d{1,3}[.)]\s+\S", re.M)
_HEADING = re.compile(r"^\s*#{1,6}\s+\S", re.M)
_QUOTE = re.compile(r"^\s*>\s?\S", re.M)
_TABLE_LINE = re.compile(r"^\s*\|.*\|\s*$")
_DELIMITER = re.compile(r"^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$")


def formats(answer: str | None) -> dict:
    """The Markdown an answer uses (`used`) and what is broken in it (`broken`)."""
    text = answer or ""
    used = [name for name, pattern in (("bold", _BOLD), ("bullets", _BULLET), ("numbered", _NUMBERED),
                                        ("heading", _HEADING), ("quote", _QUOTE)) if pattern.search(text)]
    broken = []
    if text.replace("`", "").count("**") % 2:
        broken.append("unclosed bold")
    for table in _tables(text):
        if "table" not in used:
            used.append("table")
        if len(table) < 2 or not _DELIMITER.match(table[1]):
            broken.append("table without delimiter row")
        elif len({_cells(line) for line in table}) > 1:
            broken.append("table rows of different widths")
    return {"used": used, "broken": broken}


def _tables(text: str) -> list[list[str]]:
    tables, current = [], []
    for line in text.splitlines():
        if _TABLE_LINE.match(line):
            current.append(line)
        elif current:
            tables.append(current)
            current = []
    if current:
        tables.append(current)
    # One pipe line alone is a sentence with pipes in it, not a table.
    return [t for t in tables if len(t) >= 2]


def _cells(line: str) -> int:
    return len(line.strip().strip("|").split("|"))


_ENDS = re.compile(r"""[.!?…:)"'*`%|]\s*$""")


def unfinished(answer: str | None) -> bool:
    """Whether an answer stops mid-sentence. A list item or table row may end it without a full stop."""
    text = (answer or "").rstrip()
    if not text:
        return False
    last = text.splitlines()[-1]
    return not (_ENDS.search(text) or _BULLET.match(last) or _NUMBERED.match(last) or _TABLE_LINE.match(last)
                or last.strip()[-1:].isdigit())


def timing(asked: dict) -> dict:
    """The answer turn's tokens and time, and the time to the answer's first word, from tools-cli's turns."""
    turns = asked.get("turns") or []
    if asked.get("outcome") != "answered" or not turns:
        return {"answer_tokens": None, "answer_turn_ms": None, "first_word_ms": None}
    last = turns[-1]
    before = sum(t.get("wall_ms") or 0 for t in turns[:-1])
    prompt = last.get("prompt_ms")
    return {
        "answer_tokens": last.get("decode_tokens"),
        "answer_turn_ms": last.get("wall_ms"),
        "first_word_ms": round(before + prompt) if prompt is not None else None,
    }


# A tail that says what the answer can't tell, and stiff wording, on a question that asked for one
# figure (#274): "…, but I cannot tell you more about that specific spending.", "this result does
# not give a breakdown". A caveat belongs only where the question asked for something more.
_CAVEATS = (
    "cannot tell you more", "can't tell you more", "this result does not", "this result doesn't",
    "does not give a breakdown", "doesn't give a breakdown", "cannot tell you the rest", "can't tell you the rest",
    "cannot provide", "i cannot tell", "i can't tell you", "can't work out", "cannot work out",
    "cannot calculate", "can't calculate", "don't have the", "do not have the",
)
_STIFF = ("a total of", "this result", "cannot")

# Words that ask for more than one figure: an average, a split, savings, a comparison, a reason.
_ASKS_MORE = re.compile(
    r"\b(average|avg|median|mean|per (day|week|month)|daily|weekly|monthly|split|break ?down|by (category|card|"
    r"account|merchant|month|week)|each|which|top|most|least|biggest|largest|smallest|share|percent|%|rate|"
    r"save|saved|savings|income|earn|compare|vs|versus|than|why|how come|excluding|except|apart from|without|"
    r"how many|count|convert|in (usd|eur|euros?|dollars?)|but not|other than|right now|have right|balance|"
    r"limit|net ?worth)\b")


def caveats(answer: str | None) -> list[str]:
    text = (answer or "").lower().replace("’", "'")
    return [c for c in _CAVEATS if c in text]


def stiff(answer: str | None) -> list[str]:
    text = (answer or "").lower()
    return [w for w in _STIFF if w in text]


def asks_more(question: str | None) -> bool:
    """Whether a question asks for more than one figure, so a caveat may be fair."""
    return bool(_ASKS_MORE.search((question or "").lower()))


def shape(asked: dict, question: str | None = None) -> dict:
    """Every shape field of one `ask` reply, for an eval row."""
    answer = asked.get("answer") if asked.get("outcome") == "answered" else None
    return {
        "answer_words": len(answer.split()) if answer else None,
        **timing(asked),
        "unfinished": unfinished(answer),
        "robotic": robotic(answer),
        "stiff": stiff(answer),
        # A caveat on a question that asked for one figure: the kind the owner wants gone.
        "unneeded_caveat": caveats(answer) if question is not None and not asks_more(question) else [],
        "formats": formats(answer),
    }
