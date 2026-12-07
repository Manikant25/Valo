"""Start, probe and stop one llama-server, and talk to it over HTTP (urllib only).

Spike runs use one server at a time. The model registry pins the GGUF files and
the sampling settings so every run is reproducible: greedy decoding, thinking
off, a fixed seed.
"""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import time
import urllib.error
import urllib.request
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path

MODEL_DIR = Path(os.environ.get("VALO_MODEL_DIR", Path.home() / ".cache" / "valo-models"))


@dataclass(frozen=True)
class ModelSpec:
    key: str
    file: str
    family: str
    params: str          # as published; Gemma 4 E2B is ~2B effective, ~5B with per-layer embeddings
    chat_kwargs: dict    # passed as chat_template_kwargs on every request


MODELS: dict[str, ModelSpec] = {
    "gemma4-e2b": ModelSpec("gemma4-e2b", "gemma-4-E2B-it-Q4_K_M.gguf", "gemma4", "E2B (~2.3B effective)",
                            {"enable_thinking": False}),
    "qwen3.5-2b": ModelSpec("qwen3.5-2b", "Qwen3.5-2B-Q4_K_M.gguf", "qwen3.5", "2B",
                            {"enable_thinking": False}),
    "qwen3.5-0.8b": ModelSpec("qwen3.5-0.8b", "Qwen3.5-0.8B-Q4_K_M.gguf", "qwen3.5", "0.8B",
                              {"enable_thinking": False}),
}

SEED = 42


def server_version() -> str:
    exe = shutil.which("llama-server")
    if not exe:
        return "unavailable"
    out = subprocess.run([exe, "--version"], capture_output=True, text=True, timeout=30)
    lines = [ln.strip() for ln in (out.stdout + out.stderr).splitlines() if ln.strip().startswith("version")]
    return lines[0] if lines else "unknown"


class LlamaClient:
    def __init__(self, base_url: str, model: ModelSpec, timeout: float = 300.0):
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout = timeout

    def _post(self, path: str, body: dict) -> dict:
        data = json.dumps(body).encode("utf-8")
        req = urllib.request.Request(self.base_url + path, data=data,
                                     headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            detail = e.read().decode("utf-8", "replace")
            raise RuntimeError(f"HTTP {e.code} from {path}: {detail[:500]}") from e

    def health(self) -> bool:
        try:
            with urllib.request.urlopen(self.base_url + "/health", timeout=5) as resp:
                return resp.status == 200
        except (urllib.error.URLError, ConnectionError, TimeoutError):
            return False

    def count_tokens(self, text: str) -> int:
        return len(self._post("/tokenize", {"content": text})["tokens"])

    def chat(self, messages: list[dict], *, json_schema: dict | None = None, tools: list[dict] | None = None,
             max_tokens: int = 256) -> dict:
        """One greedy chat completion. Returns content, tool_calls, token usage and server timings."""
        body = {
            "messages": messages,
            "temperature": 0.0,
            "top_k": 1,
            "seed": SEED,
            "max_tokens": max_tokens,
            "cache_prompt": True,
            "chat_template_kwargs": self.model.chat_kwargs,
        }
        if json_schema is not None:
            body["response_format"] = {"type": "json_schema", "json_schema": {"name": "out", "schema": json_schema}}
        if tools is not None:
            body["tools"] = tools
            body["tool_choice"] = "auto"
            body["parse_tool_calls"] = True
        t0 = time.monotonic()
        resp = self._post("/v1/chat/completions", body)
        wall_ms = (time.monotonic() - t0) * 1000
        choice = resp["choices"][0]
        msg = choice.get("message", {})
        timings = resp.get("timings", {})
        usage = resp.get("usage", {})
        return {
            "content": msg.get("content") or "",
            "reasoning": msg.get("reasoning_content") or "",
            "tool_calls": msg.get("tool_calls") or [],
            "finish_reason": choice.get("finish_reason"),
            "prompt_tokens": usage.get("prompt_tokens"),
            "completion_tokens": usage.get("completion_tokens"),
            "prompt_ms": timings.get("prompt_ms"),
            "prompt_n": timings.get("prompt_n"),
            "predicted_ms": timings.get("predicted_ms"),
            "predicted_n": timings.get("predicted_n"),
            "wall_ms": round(wall_ms, 1),
        }


@contextmanager
def llama_server(model: ModelSpec, *, port: int = 8931, parallel: int = 4, ctx_per_slot: int = 8192,
                 log_path: Path | None = None):
    """Run llama-server for `model` and yield a client; always stops the server."""
    exe = shutil.which("llama-server")
    if not exe:
        raise RuntimeError("llama-server not found on PATH")
    gguf = MODEL_DIR / model.file
    if not gguf.exists():
        raise FileNotFoundError(gguf)
    cmd = [exe, "-m", str(gguf), "--port", str(port), "--host", "127.0.0.1",
           "-np", str(parallel), "-c", str(parallel * ctx_per_slot), "-ngl", "99",
           "--jinja", "--reasoning", "off", "--reasoning-budget", "0", "--temp", "0", "--seed", str(SEED), "--no-webui"]
    log = open(log_path, "w") if log_path else subprocess.DEVNULL
    proc = subprocess.Popen(cmd, stdout=log, stderr=subprocess.STDOUT)
    client = LlamaClient(f"http://127.0.0.1:{port}", model)
    try:
        deadline = time.monotonic() + 180
        while not client.health():
            if proc.poll() is not None:
                raise RuntimeError(f"llama-server exited with {proc.returncode}; see {log_path}")
            if time.monotonic() > deadline:
                raise TimeoutError("llama-server did not become healthy in 180 s")
            time.sleep(0.5)
        yield client
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=30)
        except subprocess.TimeoutExpired:
            proc.kill()
        if log_path:
            log.close()
