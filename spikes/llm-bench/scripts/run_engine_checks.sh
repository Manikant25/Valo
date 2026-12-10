#!/usr/bin/env bash
# Checks of the hardened LiteRT-LM engine (#72, #77) on a connected phone, into OUT_DIR:
# 1. the `engine` suite RUNS times (default 3), each in a fresh process: backend choice, GPU->CPU
#    fallback, cancel, tokenCount() and speculative decoding after a fallback;
# 2. the crash marker over two launches, twice: `crash-arm` kills its own process inside GPU init
#    (after saving its result) and `crash-arm-abort` has GPU init abort it on a file of random
#    bytes; each time `crash-verify` then reads the marker that was left and loads again.
# Then aggregate.py writes OUT_DIR/summary.json.
#
# Usage: run_engine_checks.sh [out dir]   (default evals/reports/s1/device/engine-checks)
# Needs gemma-4-E2B-it.litertlm and embeddinggemma-2-text-270m.litertlm in the app's models
# folder (push_models.sh). Set ANDROID_SERIAL to pick the phone.
#
# One crash-marker pair by hand (PKG=com.manikant.valo.spikes.llmbench.full):
#   adb shell am start -n $PKG/com.manikant.valo.spikes.llmbench.BenchActivity \
#     --es suite engine --es check crash-arm --es out engine-crash-arm.json
#   (wait for BENCH_KILL in `adb logcat -s LlmBench` and for `adb shell pidof $PKG` to print nothing)
#   adb shell am start -n $PKG/com.manikant.valo.spikes.llmbench.BenchActivity \
#     --es suite engine --es check crash-verify --es out engine-crash-verify.json
set -euo pipefail

DIR=$(cd "$(dirname "$0")" && pwd)
OUT_DIR=${1:-evals/reports/s1/device/engine-checks}
RUNS=${RUNS:-3}
MODEL=gemma-4-E2B-it.litertlm

# The backend argument only labels the files: the engine suite picks its backends per check.
"$DIR/run_bench.sh" engine gpu "$MODEL" "$RUNS" "$OUT_DIR"
for arm in crash-arm crash-arm-abort; do
  CHECK=$arm TAG=$arm "$DIR/run_bench.sh" engine gpu "$MODEL" 1 "$OUT_DIR"
  CHECK=crash-verify TAG=$arm-verify "$DIR/run_bench.sh" engine gpu "$MODEL" 1 "$OUT_DIR"
done
python3 "$DIR/aggregate.py" "$OUT_DIR"
