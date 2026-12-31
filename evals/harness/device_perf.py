"""#41 on-device performance runs: one command per measurement, on a phone over adb.

    python -m evals.harness.device_perf check                 # adb, the phone, the app, the model file
    python -m evals.harness.device_perf startup               # cold start (Macrobenchmark) vs the targets
    python -m evals.harness.device_perf scroll                # Home and Activity frame timing (Macrobenchmark)
    python -m evals.harness.device_perf thermal               # 20 questions back to back, heat per question
    python -m evals.harness.device_perf first-token           # chat first token through the UI (Macrobenchmark)
    python -m evals.harness.device_perf sweep --backends cpu,gpu,npu [--models a.litertlm,b.litertlm]
    python -m evals.harness.device_perf all                   # all of the above, in that order
    python -m evals.harness.device_perf summary DIR           # the tables again, from pulled files
    python -m evals.harness.device_perf thermal --start nosession --grammar off --backlog on   # #282 variants
    python -m evals.harness.device_perf thermal --path playground   # same questions the Playground's way
    python -m evals.harness.device_perf guard RUN.summary.json [--baseline FILE]   # latency regression check
                                                              # (chat or extraction, from the run)
    python -m evals.harness.device_perf extract --count 60    # #298: extractions only, part by part

Every command checks adb first and prints a summary table at the end. Results are pulled to
`evals/reports/s5/device/<date>/` (gitignored: they come from a real phone).

What runs where:
- `startup` and `scroll` use the benchmark build (`:app:assemble<Flavor>BenchmarkRelease`), which
  installs next to the app as `<applicationId>.benchmark` with no data of its own, and the
  `:benchmarks` test APK. Cold start is checked against PROJECT §11: median time to initial
  display with the Baseline Profile under 1,500 ms, or 2,500 ms on a phone with 4 GB of RAM or less.
- `thermal`, `sweep` and `first-token` need the on-device model, which only debug builds carry:
  they install the debug build over the app already on the phone (`adb install -r`, data kept).
  If the installed app is signed with another key, the script stops: it never uninstalls and
  never clears data. The model file must be in the app's `files/models/` (see `check`).
- `thermal` and `sweep` start the debug app's `PerfRunActivity` with `adb shell am start`, which
  runs N of the spot check's questions through the chat's tool loop on the real model and logs per
  question time to first token, decode tok/s, total time, tool and argument correctness, thermal
  status and headroom, battery temperature. They wait for `<name>.done` and pull
  `<name>.jsonl/.csv/.summary.json`.
- `sweep` runs the same questions once per backend × model file × MTP setting; a backend that
  doesn't load (NPU on a phone without an NPU build) is recorded as failed, not fatal.
- Gradle's connected tasks are not used: they uninstall the app under test afterwards. Tests run
  with `adb shell am instrument`.

Every thermal/sweep run also times each question's stages (#282): context, waiting for the session,
model load, session open, the pick turn (first token, runtime prefill, decode), the tool, the answer
turn, retries and checks. `thermal` prints their p50/p90. `guard` compares a run's time to first answer
and total p50 with the committed baseline (`evals/reports/s5/latency/`) and fails past +15%. For an
`extract` run it compares the whole extraction's p50 and p90 with `extraction-baseline.json` instead,
and also fails when fewer messages parsed than in the baseline.

`extract` (#298) asks no questions: it reads `--count` of the spot check's synthetic messages that need
the model, back to back through the app's extractor, and prints each part's p50/p90 (parent session
open, first token, the runtime's prefill and decode, parse, close) and whether later messages
got slower than the first ones. A thermal run with `--backlog on` prints the same for its backlog.

Before a thermal run, let the phone cool (the run waits up to `--cool` seconds for thermal status 0);
for off-cable numbers use `--delay 60` and pull the cable after starting. Only one run at a time.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import shlex
import subprocess
import sys
import time
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REPORTS = ROOT / "evals" / "reports" / "s5" / "device"
APP_ID = "com.manikant.valo"
TEST_PACKAGE = "com.manikant.valo.benchmarks"
RUNNER = f"{TEST_PACKAGE}/androidx.test.runner.AndroidJUnitRunner"
PERF_ACTIVITY = "com.manikant.valo.feature.debug.impl.perf.PerfRunActivity"
BENCH_PACKAGE = "com.manikant.valo.benchmarks"
MODEL_FILE = "gemma-4-E2B-it.litertlm"

# PROJECT §11 cold-start targets, on time to initial display (median, Baseline Profile).
COLD_START_TARGET_MS = 1_500
COLD_START_TARGET_SMALL_MS = 2_500
# A "4 GB" phone reports less than 4 GiB as MemTotal (the kernel and carve-outs keep some).
SMALL_PHONE_MAX_MB = 4_608

USER = ["--user", "0"]  # A second profile on the phone makes pm/am fail without it.


# ---------------------------------------------------------------------------------------------
# Pure helpers (unit-tested in evals/tests/test_device_perf.py)


def package(flavor: str) -> str:
    return APP_ID if flavor == "play" else f"{APP_ID}.{flavor}"


def meminfo_total_mb(meminfo: str) -> int | None:
    for line in meminfo.splitlines():
        if line.startswith("MemTotal:"):
            return int(line.split()[1]) // 1024
    return None


def cold_start_target_ms(total_mb: int | None) -> int:
    return COLD_START_TARGET_SMALL_MS if total_mb is not None and total_mb <= SMALL_PHONE_MAX_MB else COLD_START_TARGET_MS


@dataclass(frozen=True)
class PerfConfig:
    """One PerfRunActivity run: its intent extras (see PerfRunConfig.kt)."""

    name: str
    count: int = 20
    backend: str = "auto"
    model: str | None = None
    mtp: str = "default"
    delay_s: int = 0
    cool_s: int = 0
    gap_ms: int = 0
    start: str = "warm"
    grammar: str = "on"
    backlog: str = "off"
    path: str = "chat"
    warmup_ms: int = 0
    context_ready: str = "on"
    mode: str = "questions"

    def extras(self) -> list[str]:
        args = ["--es", "out", self.name, "--es", "count", str(self.count), "--es", "backend", self.backend,
                "--es", "mtp", self.mtp, "--es", "delayS", str(self.delay_s), "--es", "coolS", str(self.cool_s),
                "--es", "gapMs", str(self.gap_ms), "--es", "start", self.start, "--es", "grammar", self.grammar,
                "--es", "backlog", self.backlog, "--es", "path", self.path, "--es", "warmupMs", str(self.warmup_ms),
                "--es", "contextReady", self.context_ready, "--es", "mode", self.mode]
        if self.model:
            args += ["--es", "model", self.model]
        return args


def sweep_plan(backends: list[str], models: list[str | None], mtps: list[str], *, count: int, cool_s: int,
               stamp: str) -> list[PerfConfig]:
    """Every backend × model × MTP setting; MTP only varies on GPU (it is never on for CPU/NPU)."""
    plan = []
    for model in models:
        stem = Path(model).stem if model else "default-model"
        for backend in backends:
            for mtp in (mtps if backend == "gpu" else ["default"]):
                suffix = "" if mtp == "default" else f"-mtp{mtp}"
                plan.append(PerfConfig(name=f"sweep-{stamp}-{backend}-{safe(stem)}{suffix}", count=count,
                                       backend=backend, model=model, mtp=mtp, cool_s=cool_s))
    return plan


def safe(text: str) -> str:
    return "".join(c if c.isalnum() or c in "._-" else "_" for c in text)


def benchmark_results(data: dict) -> list[dict]:
    """Macrobenchmark's JSON, one row per test: medians of single metrics, percentiles of sampled ones."""
    rows = []
    for bench in data.get("benchmarks", []):
        row = {"test": bench.get("name"), "class": bench.get("className", "").rsplit(".", 1)[-1]}
        for metric, values in bench.get("metrics", {}).items():
            row[metric] = values.get("median")
        for metric, values in bench.get("sampledMetrics", {}).items():
            for p in ("P50", "P90", "P99"):
                if p in values:
                    row[f"{metric}_{p.lower()}"] = values[p]
        rows.append(row)
    return rows


def startup_table(rows: list[dict], target_ms: int) -> tuple[list[str], list[list]]:
    headers = ["test", "TTID median ms", "TTFD median ms", f"target < {target_ms} ms"]
    out = []
    for r in rows:
        if r["class"] != "StartupBenchmark":
            continue
        ttid = r.get("timeToInitialDisplayMs")
        # The target is on the Baseline Profile run (what users get); the others are context.
        verdict = ("met" if ttid is not None and ttid < target_ms else "MISSED") if r["test"] == "startupBaselineProfile" \
            else "-"
        out.append([r["test"], fmt(ttid), fmt(r.get("timeToFullDisplayMs")), verdict])
    return headers, out


def scroll_table(rows: list[dict]) -> tuple[list[str], list[list]]:
    headers = ["test", "frame CPU p50 ms", "p90", "p99", "overrun p50 ms", "p90", "p99"]
    out = [[r["test"], fmt(r.get("frameDurationCpuMs_p50")), fmt(r.get("frameDurationCpuMs_p90")),
            fmt(r.get("frameDurationCpuMs_p99")), fmt(r.get("frameOverrunMs_p50")), fmt(r.get("frameOverrunMs_p90")),
            fmt(r.get("frameOverrunMs_p99"))] for r in rows if r["class"] == "ScrollBenchmark"]
    return headers, out


def first_token_table(rows: list[dict]) -> tuple[list[str], list[list]]:
    headers = ["test", "first token median ms", "answer median ms"]
    out = [[r["test"], fmt(r.get("ValoChatFirstTokenFirstMs") or r.get("ValoChatFirstTokenMs")),
            fmt(r.get("ValoChatAnswerFirstMs") or r.get("ValoChatAnswerMs"))]
           for r in rows if r["class"] == "ChatFirstTokenBenchmark"]
    return headers, out


PERF_HEADERS = ["run", "backend", "model", "load ms", "n", "tool", "args", "TTFT p50", "TTFT p90", "total p50",
                "decode tok/s p50", "min", "decode last5/first5", "thermal max", "first throttled", "headroom max",
                "battery max °C", "plugged", "error"]


def perf_row(summary: dict) -> list:
    m = summary.get("metrics", {})
    t = m.get("thermal", {})
    s = m.get("slowdown", {})
    return [summary.get("name"), summary.get("backend") or summary.get("config", {}).get("backend"),
            summary.get("model_file") or summary.get("config", {}).get("model") or "-", fmt(summary.get("load_ms")),
            m.get("questions", 0), pct(m.get("tool_selection")), pct(m.get("argument_accuracy")),
            fmt(m.get("ttft_p50_ms")), fmt(m.get("ttft_p90_ms")), fmt(m.get("total_p50_ms")),
            fmt(m.get("decode_tok_s_p50")), fmt(m.get("decode_tok_s_min")), fmt(s.get("decode_tok_s_last5_over_first5")),
            fmt(t.get("status_max")), fmt(t.get("first_throttled_question")), fmt(t.get("headroom_max")),
            fmt(t.get("battery_temp_max_c")), "yes" if t.get("plugged_any") else "no", summary.get("error") or ""]


# The stages a perf row's `stages` carries (PerfRow.stages, QuestionTimings.breakdown), in the order
# they happen; what fills the wait before the first answer text comes first.
STAGE_ROWS = [
    ("first_answer_ms", "first answer text (send to first words)"),
    ("total_ms", "whole answer"),
    ("setup_ms", "host loading the model (cold)"),
    ("context_ms", "context: snapshot, terms, examples"),
    ("examples_ms", "  of which example retrieval (embedder)"),
    ("ledger_ready_ms", "ledger change: context made ready (before the question)"),
    ("ledger_ms", "the tools' ledger"),
    ("session_wait_ms", "waiting for the prepared session"),
    ("model_load_ms", "model load"),
    ("session_open_ms", "session open on the question's path"),
    ("session_prepared_open_ms", "session open (background or path)"),
    ("pick_ttft_ms", "pick turn: first token"),
    ("pick_prefill_ms", "pick turn: runtime prefill"),
    ("pick_prefill_tokens", "pick turn: prefill tokens"),
    ("pick_decode_ms", "pick turn: decode"),
    ("pick_decode_tokens", "pick turn: decode tokens"),
    ("pick_decode_tok_s", "pick turn: decode tok/s"),
    ("tool_ms", "tool run"),
    ("answer_ttft_ms", "answer turn: first token"),
    ("answer_prefill_ms", "answer turn: runtime prefill"),
    ("answer_prefill_tokens", "answer turn: prefill tokens"),
    ("answer_decode_ms", "answer turn: decode"),
    ("answer_decode_tokens", "answer turn: decode tokens"),
    ("answer_decode_tok_s", "answer turn: decode tok/s"),
    ("retry_turns", "retry turns (grounding, period, invalid)"),
    ("retry_ms", "retry turns' time"),
    ("check_ms", "grounding and period checks"),
    ("other_ms", "rest (events, flow overhead)"),
]


# An extraction's parts (#298: ExtractionTimings.breakdown), in the order they happen.
EXTRACTION_ROWS = [
    ("total_ms", "whole extraction"),
    ("session_open_ms", "session open (system prompt read in; ~0 on an open one)"),
    ("session_turn", "which message of its session"),
    ("parent_open_ms", "parent session open (fork runs, before #298 step 2)"),
    ("fork_ms", "fork of the parent (before #298 step 2)"),
    ("fork_index", "which fork of its parent (before #298 step 2)"),
    ("ttft_ms", "turn: first token"),
    ("prefill_ms", "turn: runtime prefill"),
    ("before_prefill_ms", "turn: first token past prefill (constraint, setup)"),
    ("prefill_tokens", "turn: prefill tokens"),
    ("decode_ms", "turn: decode"),
    ("decode_tokens", "turn: decode tokens"),
    ("decode_tok_s", "turn: decode tok/s"),
    ("turn_ms", "turn: send to last token"),
    ("parse_ms", "JSON parse"),
    ("close_ms", "session close"),
    ("other_ms", "rest"),
    ("prompt_chars", "user turn length (chars)"),
    ("examples", "same-sender examples"),
    ("reply_chars", "reply length (chars)"),
]


def extraction_table(summary: dict) -> tuple[list[str], list[list]]:
    stages = summary.get("extraction", {}).get("stages", {})
    rows = [[label, key, fmt(stages[key].get("n")), fmt(stages[key].get("p50")), fmt(stages[key].get("p90"))]
            for key, label in EXTRACTION_ROWS if key in stages]
    return ["extraction part", "key", "n", "p50", "p90"], rows


def extraction_lines(summary: dict) -> str:
    """Outcomes and slowdowns of a run's extractions, one line each."""
    extraction = summary.get("extraction", {})
    outcomes = ", ".join(f"{k} {v}" for k, v in extraction.get("outcomes", {}).items() if v)
    slowdown = ", ".join(f"{k.removesuffix('_last5_over_first5')} {fmt(v)}"
                         for k, v in extraction.get("slowdown", {}).items())
    return (f"extractions: {fmt(extraction.get('extractions'))} ({outcomes or 'none'})\n"
            f"last 5 over first 5: {slowdown or '-'}")


def print_extraction(summary: dict) -> None:
    if summary.get("extraction", {}).get("stages"):
        print("\n" + render(*extraction_table(summary)))
        print(extraction_lines(summary))


def stage_table(summary: dict) -> tuple[list[str], list[list]]:
    stages = summary.get("metrics", {}).get("stages", {})
    rows = [[label, key, fmt(stages[key].get("n")), fmt(stages[key].get("p50")), fmt(stages[key].get("p90"))]
            for key, label in STAGE_ROWS if key in stages]
    return ["stage", "key", "n", "p50", "p90"], rows


# The latency guard (#282 step 3): a run fails when its p50 time to the first answer text or its p50
# whole-answer time is more than this much above the baseline's.
GUARD_TOLERANCE = 0.15
GUARD_KEYS = ("first_answer_ms", "total_ms")
BASELINE = ROOT / "evals" / "reports" / "s5" / "latency" / "baseline.json"


def guard(run: dict, baseline: dict, tolerance: float = GUARD_TOLERANCE) -> tuple[bool, list[list]]:
    """Compares a run's summary with the baseline's p50s; True when none regressed past the tolerance."""
    ok = True
    rows = []
    run_stages = run.get("metrics", {}).get("stages", {})
    base_stages = baseline.get("metrics", {}).get("stages", {})
    for key in GUARD_KEYS:
        now = (run_stages.get(key) or {}).get("p50")
        then = (base_stages.get(key) or {}).get("p50")
        if now is None or then is None or then <= 0:
            rows.append([key, fmt(then), fmt(now), "-", "no data"])
            ok = False
            continue
        change = now / then - 1
        passed = change <= tolerance
        ok = ok and passed
        rows.append([key, fmt(then), fmt(now), f"{change * 100:+.0f}%", "ok" if passed else "REGRESSED"])
    return ok, rows


# The extraction guard (#298 step 3): p50 is a typical message, p90 the one that opens a session.
EXTRACTION_GUARD_KEYS = (("total_ms", "p50"), ("total_ms", "p90"))
EXTRACTION_BASELINE = ROOT / "evals" / "reports" / "s5" / "latency" / "extraction-baseline.json"


def is_extraction_run(run: dict) -> bool:
    return run.get("config", {}).get("mode") == "extract"


def parsed_share(run: dict) -> float | None:
    extraction = run.get("extraction", {})
    total = extraction.get("extractions")
    return extraction.get("outcomes", {}).get("parsed", 0) / total if total else None


def guard_extraction(run: dict, baseline: dict, tolerance: float = GUARD_TOLERANCE) -> tuple[bool, list[list]]:
    """Compares an extract run with the extraction baseline: each part's time within the tolerance,
    and no lower share of messages parsed. True when nothing regressed."""
    ok = True
    rows = []
    run_stages = run.get("extraction", {}).get("stages", {})
    base_stages = baseline.get("extraction", {}).get("stages", {})
    for key, stat in EXTRACTION_GUARD_KEYS:
        label = f"extraction {key} {stat}"
        now = (run_stages.get(key) or {}).get(stat)
        then = (base_stages.get(key) or {}).get(stat)
        if now is None or then is None or then <= 0:
            rows.append([label, fmt(then), fmt(now), "-", "no data"])
            ok = False
            continue
        change = now / then - 1
        passed = change <= tolerance
        ok = ok and passed
        rows.append([label, fmt(then), fmt(now), f"{change * 100:+.0f}%", "ok" if passed else "REGRESSED"])
    now, then = parsed_share(run), parsed_share(baseline)
    passed = now is not None and then is not None and now >= then
    ok = ok and passed
    rows.append(["extraction parsed", pct(then), pct(now), "-", "ok" if passed else "REGRESSED"])
    return ok, rows


def fmt(value) -> str:
    if value is None:
        return "-"
    if isinstance(value, float):
        return f"{value:,.1f}" if abs(value) < 100 else f"{value:,.0f}"
    if isinstance(value, int) and not isinstance(value, bool):
        return f"{value:,}"
    return str(value)


def pct(value) -> str:
    return "-" if value is None else f"{value * 100:.0f}%"


def render(headers: list[str], rows: list[list]) -> str:
    cells = [headers] + [[str(c) for c in r] for r in rows]
    widths = [max(len(row[i]) for row in cells) for i in range(len(headers))]
    lines = [" | ".join(c.ljust(w) for c, w in zip(row, widths)) for row in cells]
    lines.insert(1, "-+-".join("-" * w for w in widths))
    return "\n".join(lines)


# ---------------------------------------------------------------------------------------------
# The phone


class DeviceError(RuntimeError):
    pass


@dataclass
class Phone:
    serial: str
    dry_run: bool = False
    log: list[str] = field(default_factory=list)

    def adb(self, *args: str, check: bool = True, timeout: float | None = 600) -> str:
        cmd = ["adb", "-s", self.serial, *args]
        self.log.append(shlex.join(cmd))
        if self.dry_run:
            print("  $", shlex.join(cmd))
            return ""
        done = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        if check and done.returncode != 0:
            raise DeviceError(f"{shlex.join(cmd)} failed: {done.stdout}{done.stderr}".strip())
        return done.stdout + done.stderr

    def shell(self, command: str, check: bool = True, timeout: float | None = 600) -> str:
        return self.adb("shell", command, check=check, timeout=timeout)

    def files_dir(self, pkg: str) -> str:
        return f"/sdcard/Android/data/{pkg}/files"


def pick_device(serial: str | None) -> str:
    out = subprocess.run(["adb", "devices"], capture_output=True, text=True, check=True).stdout
    devices = [line.split()[0] for line in out.splitlines()[1:] if line.strip().endswith("device")]
    if serial:
        if serial not in devices:
            raise DeviceError(f"{serial} is not attached (attached: {devices or 'none'})")
        return serial
    if len(devices) != 1:
        raise DeviceError(f"Need exactly one phone on adb, found {len(devices)}; pass --serial")
    return devices[0]


_BUILT: set[str] = set()


def gradle(*tasks: str, dry_run: bool = False) -> None:
    """Runs the Gradle tasks not already run by this command."""
    tasks = tuple(t for t in tasks if t not in _BUILT)
    if not tasks:
        return
    _BUILT.update(tasks)
    cmd = [str(ROOT / "gradlew"), "-q", *tasks]
    print("  $", shlex.join(cmd))
    if not dry_run:
        subprocess.run(cmd, cwd=ROOT, check=True)


def install(phone: Phone, apk: Path, *, test_only: bool = True) -> None:
    """`adb install -r`: replaces the app and keeps its data. Never uninstalls."""
    args = ["install", "-r", *(["-t"] if test_only else []), *USER, str(apk)]
    out = phone.adb(*args, check=False)
    if "Success" not in out and not phone.dry_run:
        if "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in out or "signatures do not match" in out:
            raise DeviceError(f"{apk.name}: the installed app is signed with another key. This script never "
                              "uninstalls (the app's data would go); install from the machine that built it.")
        raise DeviceError(f"install {apk.name} failed: {out.strip()}")


def apk(module: str, flavor: str, build_type: str) -> Path:
    name = "benchmarks" if module == "benchmarks" else "app"
    return ROOT / module / "build" / "outputs" / "apk" / flavor / build_type / f"{name}-{flavor}-{build_type}.apk"


def install_debug(phone: Phone, flavor: str, *, build: bool) -> str:
    if build:
        gradle(f":app:assemble{flavor.capitalize()}Debug", dry_run=phone.dry_run)
    install(phone, apk("app", flavor, "debug"))
    return package(flavor)


def install_benchmarks(phone: Phone, flavor: str, *, build: bool, with_app: bool) -> None:
    if build:
        tasks = [f":benchmarks:assemble{flavor.capitalize()}BenchmarkRelease"]
        if with_app:
            tasks.insert(0, f":app:assemble{flavor.capitalize()}BenchmarkRelease")
        gradle(*tasks, dry_run=phone.dry_run)
    if with_app:
        install(phone, apk("app", flavor, "benchmarkRelease"))
    install(phone, apk("benchmarks", flavor, "benchmarkRelease"))


def instrument(phone: Phone, test_class: str, target: str, out: Path, extra: dict[str, str] | None = None) -> list[dict]:
    media = f"/sdcard/Android/media/{BENCH_PACKAGE}"
    phone.shell(f"rm -rf {media}/*", check=False)  # Last run's JSON and Perfetto traces.
    args = {"class": f"com.manikant.valo.benchmarks.{test_class}", "targetAppId": target,
            "androidx.benchmark.output.enable": "true", **(extra or {})}
    cmd = ["am", "instrument", "-w", "-r", *USER]
    for key, value in args.items():
        cmd += ["-e", key, value]
    cmd.append(RUNNER)
    output = phone.shell(shlex.join(cmd), timeout=3_600)
    (out / f"{test_class}.instrument.txt").write_text(output)
    if "FAILURES!!!" in output or "INSTRUMENTATION_FAILED" in output or "Process crashed" in output:
        print(f"  {test_class}: test failures, see {out / (test_class + '.instrument.txt')}")
    names = [n for n in phone.shell(f"ls {media}", check=False).split() if n.endswith("benchmarkData.json")]
    rows = []
    for name in names:
        # Every test class writes the same file name: keep one per class.
        local = out / f"{test_class}-{name}"
        phone.adb("pull", f"{media}/{name}", str(local))
        if local.exists():
            rows += benchmark_results(json.loads(local.read_text()))
    return rows


def perf_run(phone: Phone, pkg: str, config: PerfConfig, out: Path, timeout_s: int) -> dict:
    perf = f"{phone.files_dir(pkg)}/perf"
    phone.shell(f"rm -f {perf}/{config.name}.*", check=False)
    phone.shell(shlex.join(["am", "force-stop", *USER, pkg]))
    phone.shell(shlex.join(["am", "start", *USER, "-n", f"{pkg}/{PERF_ACTIVITY}", *config.extras()]))
    what = "extractions" if config.mode == "extract" else "questions"
    print(f"  {config.name}: started ({config.count} {what}, backend {config.backend}, model "
          f"{config.model or 'default'}, mtp {config.mtp}); waiting for {config.name}.done")
    deadline = time.monotonic() + timeout_s
    while not phone.dry_run:
        if f"{config.name}.done" in phone.shell(f"ls {perf}", check=False):
            break
        if time.monotonic() > deadline:
            raise DeviceError(f"{config.name} didn't finish within {timeout_s} s")
        time.sleep(10)
    summary = {}
    for suffix in ("jsonl", "csv", "extraction.jsonl", "summary.json"):
        phone.adb("pull", f"{perf}/{config.name}.{suffix}", str(out / f"{config.name}.{suffix}"), check=False)
    path = out / f"{config.name}.summary.json"
    if path.exists():
        summary = json.loads(path.read_text())
        phone.shell(f"rm -f {perf}/{config.name}.*", check=False)
    return summary


# ---------------------------------------------------------------------------------------------
# Commands


def cmd_check(phone: Phone, args) -> dict:
    props = {key: phone.shell(f"getprop {key}").strip() for key in ("ro.product.model", "ro.soc.model",
                                                                     "ro.build.version.release")}
    total_mb = meminfo_total_mb(phone.shell("cat /proc/meminfo"))
    pkg = package(args.flavor)
    installed = pkg in phone.shell(shlex.join(["pm", "list", "packages", *USER, pkg]))
    models = phone.shell(f"ls {phone.files_dir(pkg)}/models", check=False)
    thermal = phone.shell("dumpsys thermalservice", check=False)
    status = next((line.split(":")[1].strip() for line in thermal.splitlines() if "Thermal Status" in line), "?")
    info = {"model": props["ro.product.model"], "soc": props["ro.soc.model"], "android": props["ro.build.version.release"],
            "ram_mb": total_mb, "cold_start_target_ms": cold_start_target_ms(total_mb), "package": pkg,
            "installed": installed, "model_file": MODEL_FILE in models, "thermal_status": status}
    print(render(["check", "value"], [[k, fmt(v)] for k, v in info.items()]))
    if not info["model_file"]:
        print(f"\n  No {MODEL_FILE} in {phone.files_dir(pkg)}/models: thermal, sweep and first-token need it.\n"
              f"  adb push {MODEL_FILE} {phone.files_dir(pkg)}/models/")
    return info


def cmd_startup(phone: Phone, args, out: Path) -> list[dict]:
    install_benchmarks(phone, args.flavor, build=not args.no_build, with_app=True)
    rows = instrument(phone, "StartupBenchmark", package(args.flavor) + ".benchmark", out)
    total_mb = meminfo_total_mb(phone.shell("cat /proc/meminfo"))
    print(render(*startup_table(rows, cold_start_target_ms(total_mb))))
    return rows


def cmd_scroll(phone: Phone, args, out: Path) -> list[dict]:
    install_benchmarks(phone, args.flavor, build=not args.no_build, with_app=True)
    rows = instrument(phone, "ScrollBenchmark", package(args.flavor) + ".benchmark", out)
    print(render(*scroll_table(rows)))
    return rows


def cmd_first_token(phone: Phone, args, out: Path) -> list[dict]:
    pkg = install_debug(phone, args.flavor, build=not args.no_build) if not args.no_install else package(args.flavor)
    install_benchmarks(phone, args.flavor, build=not args.no_build, with_app=False)
    extra = {"androidx.benchmark.suppressErrors": "DEBUGGABLE", "valoIterations": str(args.iterations)}
    rows = instrument(phone, "ChatFirstTokenBenchmark", pkg, out, extra)
    print(render(*first_token_table(rows)))
    return rows


def cmd_thermal(phone: Phone, args, out: Path) -> list[dict]:
    pkg = install_debug(phone, args.flavor, build=not args.no_build) if not args.no_install else package(args.flavor)
    variant = "".join(f"-{v}" for v in (args.path if args.path != "chat" else None,
                                         args.start if args.start != "warm" else None,
                                         "nogrammar" if args.grammar == "off" else None,
                                         "backlog" if args.backlog == "on" else None,
                                         f"warmup{args.warmup}" if args.warmup else None,
                                         "nocontextready" if args.context_ready == "off" else None) if v)
    config = PerfConfig(name=f"thermal-{args.backend.replace(',', '+')}{variant}-{stamp()}", count=args.count,
                        backend=args.backend, model=args.model, mtp=args.mtp, delay_s=args.delay, cool_s=args.cool,
                        gap_ms=args.gap, start=args.start, grammar=args.grammar, backlog=args.backlog,
                        path=args.path, warmup_ms=args.warmup, context_ready=args.context_ready)
    summary = perf_run(phone, pkg, config, out, args.timeout)
    print(render(PERF_HEADERS, [perf_row(summary)]))
    if summary.get("metrics", {}).get("stages"):
        print("\n" + render(*stage_table(summary)))
    print_extraction(summary)
    return [summary]


def cmd_extract(phone: Phone, args, out: Path) -> list[dict]:
    pkg = install_debug(phone, args.flavor, build=not args.no_build) if not args.no_install else package(args.flavor)
    config = PerfConfig(name=f"extract-{args.backend.replace(',', '+')}-{stamp()}", count=args.count,
                        backend=args.backend, model=args.model, mtp=args.mtp, delay_s=args.delay, cool_s=args.cool,
                        mode="extract")
    summary = perf_run(phone, pkg, config, out, args.timeout)
    print(f"{summary.get('name')}: backend {summary.get('backend') or '-'}, load {fmt(summary.get('load_ms'))} ms"
          + (f", error {summary['error']}" if summary.get("error") else ""))
    print_extraction(summary)
    return [summary]


def cmd_sweep(phone: Phone, args, out: Path) -> list[dict]:
    pkg = install_debug(phone, args.flavor, build=not args.no_build) if not args.no_install else package(args.flavor)
    models = [m.strip() for m in args.models.split(",")] if args.models else [None]
    plan = sweep_plan([b.strip() for b in args.backends.split(",")], models, [m.strip() for m in args.mtps.split(",")],
                      count=args.count, cool_s=args.cool, stamp=stamp())
    summaries = []
    for config in plan:
        try:
            summaries.append(perf_run(phone, pkg, config, out, args.timeout))
        except DeviceError as e:
            print(f"  {config.name}: {e}")
            summaries.append({"name": config.name, "error": str(e), "config": {"backend": config.backend}})
    print(render(PERF_HEADERS, [perf_row(s) for s in summaries]))
    return summaries


def cmd_summary(directory: Path) -> None:
    bench = [r for f in sorted(directory.glob("*benchmarkData.json")) for r in benchmark_results(json.loads(f.read_text()))]
    if any(r["class"] == "StartupBenchmark" for r in bench):
        check = directory / "check.json"
        total_mb = json.loads(check.read_text()).get("ram_mb") if check.exists() else None
        print(render(*startup_table(bench, cold_start_target_ms(total_mb))) + "\n")
    if any(r["class"] == "ScrollBenchmark" for r in bench):
        print(render(*scroll_table(bench)) + "\n")
    if any(r["class"] == "ChatFirstTokenBenchmark" for r in bench):
        print(render(*first_token_table(bench)) + "\n")
    perf = [json.loads(f.read_text()) for f in sorted(directory.glob("*.summary.json"))]
    if perf:
        print(render(PERF_HEADERS, [perf_row(s) for s in perf]))
    for s in perf:
        if s.get("metrics", {}).get("stages"):
            print(f"\n{s.get('name')}\n" + render(*stage_table(s)))
        if s.get("extraction", {}).get("stages"):
            print(f"\n{s.get('name')}")
            print_extraction(s)


def cmd_guard(run_path: Path, baseline_path: Path | None) -> int:
    run = json.loads(run_path.read_text())
    extracting = is_extraction_run(run)
    baseline = json.loads((baseline_path or (EXTRACTION_BASELINE if extracting else BASELINE)).read_text())
    ok, rows = guard_extraction(run, baseline) if extracting else guard(run, baseline)
    print(render(["check", "baseline", "run", "change", f"within +{GUARD_TOLERANCE * 100:.0f}%"], rows))
    return 0 if ok else 1


def stamp() -> str:
    return dt.datetime.now().strftime("%H%M%S")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["check", "startup", "scroll", "thermal", "first-token", "sweep", "all",
                                            "summary", "guard", "extract"])
    parser.add_argument("directory", nargs="?", type=Path,
                        help="summary: a folder of pulled results; guard: a run's .summary.json")
    parser.add_argument("--baseline", type=Path,
                        help="guard: the baseline summary; default the chat or extraction one, by the run")
    parser.add_argument("--start", default="warm", choices=["warm", "nosession", "cold"],
                        help="thermal: warm (session prepared), nosession (model loaded, no session) or cold "
                             "(model unloaded before each question)")
    parser.add_argument("--grammar", default="on", choices=["on", "off"],
                        help="thermal: off sends pick turns without their JSON schema (timing only)")
    parser.add_argument("--backlog", default="off", choices=["on", "off"],
                        help="thermal: on keeps the extractor reading synthetic messages during the questions")
    parser.add_argument("--path", default="chat", choices=["chat", "bare", "playground"],
                        help="thermal: chat (the tool loop), bare (one plain turn, no system prompt, on the chat's "
                             "model) or playground (the same on the Playground's in-process engine)")
    parser.add_argument("--context-ready", default="on", choices=["on", "off"],
                        help="thermal: on gets each question's context ready first, as a ledger change does")
    parser.add_argument("--warmup", type=int, default=0,
                        help="thermal: ms between getting ready (as when typing starts) and each question")
    parser.add_argument("--gap", type=int, default=0, help="thermal: ms between questions (default 0)")
    parser.add_argument("--serial", help="adb serial, when more than one phone is attached")
    parser.add_argument("--flavor", choices=["play", "full"], default="play",
                        help="which app (play: com.manikant.valo, full: com.manikant.valo.full); default play")
    parser.add_argument("--out", type=Path, help="where results go; default evals/reports/s5/device/<date>")
    parser.add_argument("--no-build", action="store_true", help="install the APKs already built")
    parser.add_argument("--no-install", action="store_true", help="thermal/sweep/first-token: use the app as installed")
    parser.add_argument("--dry-run", action="store_true", help="print the adb and Gradle commands only")
    parser.add_argument("--count", type=int, default=20,
                        help="questions per thermal/sweep run, extractions per extract run (default 20)")
    parser.add_argument("--backend", default="auto", help="thermal: auto (the app's GPU→CPU), cpu, gpu or npu")
    parser.add_argument("--model", help="thermal: a model file in the app's files/models/ instead of the app's")
    parser.add_argument("--mtp", default="default", choices=["default", "on", "off"], help="thermal: MTP on GPU")
    parser.add_argument("--backends", default="cpu,gpu,npu", help="sweep: backends to compare (default cpu,gpu,npu)")
    parser.add_argument("--models", help="sweep: model files in files/models/, comma-separated (default: the app's)")
    parser.add_argument("--mtps", default="default", help="sweep: MTP settings for GPU runs, e.g. on,off")
    parser.add_argument("--delay", type=int, default=0, help="thermal: seconds before starting (to pull the cable)")
    parser.add_argument("--cool", type=int, default=300, help="seconds to wait for thermal status 0 before a run")
    parser.add_argument("--iterations", type=int, default=5, help="first-token: Macrobenchmark iterations")
    parser.add_argument("--timeout", type=int, default=3_600, help="seconds one perf run may take")
    args = parser.parse_args(argv)

    if args.command == "summary":
        if not args.directory:
            parser.error("summary needs a directory")
        cmd_summary(args.directory)
        return 0
    if args.command == "guard":
        if not args.directory:
            parser.error("guard needs a run's .summary.json")
        return cmd_guard(args.directory, args.baseline)

    try:
        phone = Phone(pick_device(args.serial), dry_run=args.dry_run)
        out = args.out or REPORTS / dt.date.today().isoformat()
        out.mkdir(parents=True, exist_ok=True)
        info = cmd_check(phone, args)
        (out / "check.json").write_text(json.dumps(info, indent=2) + "\n")
        steps = {"startup": cmd_startup, "scroll": cmd_scroll, "thermal": cmd_thermal, "first-token": cmd_first_token,
                 "sweep": cmd_sweep, "extract": cmd_extract}
        everything = [name for name in steps if name != "extract"]
        order = everything if args.command == "all" else [] if args.command == "check" else [args.command]
        for name in order:
            print(f"\n== {name}")
            steps[name](phone, args, out)
        print(f"\nResults in {out}")
        return 0
    except (DeviceError, subprocess.CalledProcessError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
