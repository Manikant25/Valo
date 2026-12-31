"""A client for `tools-cli`, the JVM process that runs Valo's shared Kotlin code for the evals.

Build it once with `./gradlew :tools-cli:installDist`; `VALO_TOOLS_CLI` can point at another
build. One process serves a whole run: one JSON request per line in, one response per line out.

Every request has an `op`, and may have an `id` that the response echoes. Every response has `ok`;
a failed request answers `{"ok": false, "error": ...}` and the process carries on.

Ops that read a ledger take `persona` (salaried, freelancer, student, family: generator v1) and
an optional `today` (ISO date, default the persona's last day, 2026-12-31). The ledger is the
persona's inbox up to `today` read as the app reads it, through the India pack's templates (what
no template reads stands in for the model, read as a perfect extractor would), then the real
reconciler, merchant resolver and engines.

- `call`: `tool`, `args`, optional `question` (its fuzzy terms set the filter, as in the app)
  -> `status` (done | rejected), `call` (as run, after normalising), `result` (the JSON the model reads)
- `snapshot` -> `snapshot`, the money snapshot text every prompt carries
- `instruments` -> `instruments`: [{id, truth_id, type, last4}], the ledger's ids with the
  generator's id for each, to score questions written against the ground truth
- `context`: `question`, optional `examples` (retrieved | fixed | none), `snapshot` (bool),
  `history` ([{question, answer}]) -> `system`, `message`, `tokens`, `snapshot`, `examples`, `terms`
- `parse`: `reply` -> `kind` (call | answer | malformed) with `call`, `text` or `reason`
- `ground`: `question`, `answer`, `calls` ([{tool, args}]), optional `snapshot`, `history`
  -> `grounded`, `ungrounded` (numbers no source gives), `runs`
- `gate`: `text` -> `verdict` (pass | scam | out_of_scope) with `rule` or `topic`
- `scam`: `text`, optional `from_phone` -> `rule` (null when no scam rule matches)
- `ask`: `question`, optional `examples`, `snapshot`, `history` ([{question, answer}], the chat so
  far, oldest first, as the app passes it) -> `gate` (pass | scam | out_of_scope); for a
  question that passes, the app's tool loop on the model at `VALO_LLM_URL` (llama-server):
  `outcome` (answered | failed), `answer`, `grounding` (first_try | retried | template), `reason`,
  `runs` (each call as run, with its result), `wall_ms` and `turns` (per model turn: wall_ms,
  prefill and decode tokens, prompt_ms, constrained)
- `ledger` -> `today`, `home_currency`, `ranges` (every named range as {start, end}, null when it
  can't be worked out) and `rows`: every transaction as the tools read it (date, kind, direction,
  category, payee, instrument, channel, amount_minor, home_minor, spent_minor: what it adds to the
  Spent view). For benchmarks whose expected figures the tools can't express yet (#271).
- `extract`: `text`, `sender`, `received_at` (ISO instant), optional `channel` (sms | notification)
  -> `result` (accepted | notice | needs_review | dropped | duplicate), `class`, `rule`, and
  `extraction` or `notice`, amounts as {minor, currency}, and `model_asked`. Templates only by
  default; with `model: true`, a message the templates leave for the model goes to the S1
  extractor on the model at `VALO_LLM_URL` and the pipeline validates its answer (`model_ms`).
  With `answer` (a model reply from an earlier run), that reply is read and validated instead,
  with no server. Each message runs on a fresh pipeline: no same-sender examples, no balance chain.
"""

from __future__ import annotations

import json
import os
import subprocess
from pathlib import Path
from typing import Any

REPO = Path(__file__).resolve().parents[2]
DEFAULT_BINARY = REPO / "tools-cli" / "build" / "install" / "tools-cli" / "bin" / "tools-cli"


class ToolsCliError(RuntimeError):
    """A request the CLI answered with `ok: false`."""


def binary() -> Path:
    return Path(os.environ.get("VALO_TOOLS_CLI", DEFAULT_BINARY))


def available() -> bool:
    return binary().is_file()


class ToolsCli:
    """One `tools-cli` process. Use as a context manager; requests run one at a time, in order."""

    def __init__(self, path: Path | None = None, env: dict[str, str] | None = None):
        self.path = path or binary()
        self.env = env
        if not self.path.is_file():
            raise FileNotFoundError(f"{self.path} not found: run ./gradlew :tools-cli:installDist")
        self._proc: subprocess.Popen[str] | None = None
        self._next_id = 0

    def __enter__(self) -> ToolsCli:
        self._proc = subprocess.Popen(
            [str(self.path)],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            text=True,
            encoding="utf-8",
            bufsize=1,
            env=self.env,
        )
        return self

    def __exit__(self, *exc: object) -> None:
        self.close()

    def close(self) -> None:
        if self._proc is None:
            return
        assert self._proc.stdin is not None
        self._proc.stdin.close()
        self._proc.wait(timeout=30)
        self._proc = None

    def request(self, op: str, **fields: Any) -> dict:
        """Sends one request and returns its response; raises ToolsCliError when it failed."""
        if self._proc is None:
            raise RuntimeError("use ToolsCli as a context manager")
        assert self._proc.stdin is not None and self._proc.stdout is not None
        self._next_id += 1
        sent_id = self._next_id
        self._proc.stdin.write(json.dumps({"id": sent_id, "op": op, **fields}, ensure_ascii=False) + "\n")
        self._proc.stdin.flush()
        line = self._proc.stdout.readline()
        if not line:
            raise ToolsCliError(f"tools-cli exited (code {self._proc.poll()})")
        response = json.loads(line)
        if response.get("id") != sent_id:
            raise ToolsCliError(f"response {response.get('id')} for request {sent_id}")
        if not response["ok"]:
            raise ToolsCliError(response["error"])
        return response

    def call(self, persona: str, tool: str, args: dict, *, question: str | None = None,
             today: str | None = None) -> dict:
        return self.request("call", **_some(persona=persona, tool=tool, args=args, question=question, today=today))

    def snapshot(self, persona: str, *, today: str | None = None) -> str:
        return self.request("snapshot", **_some(persona=persona, today=today))["snapshot"]

    def instruments(self, persona: str, *, today: str | None = None) -> dict[str, str]:
        """Generator instrument id -> the ledger's id for it."""
        found = self.request("instruments", **_some(persona=persona, today=today))["instruments"]
        return {i["truth_id"]: i["id"] for i in found if i["truth_id"]}

    def context(self, persona: str, question: str, *, examples: str = "retrieved", snapshot: bool = True,
                history: list[dict] | None = None, today: str | None = None) -> dict:
        return self.request("context", **_some(persona=persona, question=question, examples=examples,
                                                 snapshot=snapshot, history=history, today=today))

    def parse(self, reply: str) -> dict:
        return self.request("parse", reply=reply)

    def ground(self, persona: str, question: str, answer: str, calls: list[dict], *, snapshot: bool = True,
               history: list[dict] | None = None, today: str | None = None) -> dict:
        return self.request("ground", **_some(persona=persona, question=question, answer=answer, calls=calls,
                                                snapshot=snapshot, history=history, today=today))

    def gate(self, text: str) -> dict:
        return self.request("gate", text=text)

    def scam(self, text: str, *, from_phone: bool = False) -> str | None:
        return self.request("scam", text=text, from_phone=from_phone)["rule"]

    def extract(self, text: str, sender: str, received_at: str, *, channel: str = "sms",
                model: bool = False, answer: str | None = None) -> dict:
        """`answer`: a model reply from an earlier run, read as the app reads one (no server needed)."""
        fields = {"answer": answer} if answer is not None else {}
        return self.request("extract", text=text, sender=sender, received_at=received_at, channel=channel,
                            model=model, **fields)


def _some(**fields: Any) -> dict:
    """The fields that are set: an absent one takes the CLI's default."""
    return {k: v for k, v in fields.items() if v is not None}
