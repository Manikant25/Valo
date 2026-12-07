#!/usr/bin/env bash
# Runs one benchmark suite of the llm-bench app N times on a connected phone, one fresh process
# per run, and pulls each run's JSON into OUT_DIR. Also samples `dumpsys meminfo` from the host
# (peak TOTAL PSS, which includes GPU memory the app can't see itself) and, for the battery
# suite, the system's batterystats power estimate for the app.
#
# Usage: run_bench.sh <llm|battery|embed> <cpu|gpu> <model file name> <runs> <out dir>
# Models must already be in /sdcard/Android/data/$PKG/files/models/ (adb push; never in the APK).
#
# Battery over USB: the phone is charging, so `dumpsys battery unplug` only makes the system
# account as if on battery (batterystats then estimates per-app drain from CPU time and the
# device power profile). The fuel gauge numbers in the run JSON are recorded but are not a
# real discharge measurement.
set -euo pipefail

SUITE=$1
BACKEND=$2
MODEL=$3
RUNS=$4
OUT_DIR=$5
PKG=com.manikant.valo.spikes.llmbench
REMOTE=/sdcard/Android/data/$PKG/files/results
TIMEOUT_S=${TIMEOUT_S:-1800}

mkdir -p "$OUT_DIR"

peak_pss_kb() {
  adb shell dumpsys meminfo "$PKG" 2>/dev/null | awk '/TOTAL PSS:/ {print $3; exit} /^ *TOTAL / {print $2; exit}'
}

for run in $(seq 1 "$RUNS"); do
  name="$SUITE-$BACKEND-run$run.json"
  echo "== $name"
  adb shell am force-stop "$PKG"
  adb shell rm -f "$REMOTE/$name"
  adb logcat -c
  if [ "$SUITE" = battery ]; then
    adb shell dumpsys battery unplug
    adb shell dumpsys batterystats --reset > /dev/null
  fi
  adb shell am start -n "$PKG/.BenchActivity" \
    --es suite "$SUITE" --es backend "$BACKEND" --es model "$MODEL" --ei run "$run" --es out "$name" > /dev/null

  peak=0
  start=$(date +%s)
  status=timeout
  while [ $(( $(date +%s) - start )) -lt "$TIMEOUT_S" ]; do
    sleep 3
    if adb shell ls "$REMOTE/$name" > /dev/null 2>&1; then status=done; break; fi
    if [ -z "$(adb shell pidof "$PKG" || true)" ]; then status=crashed; break; fi
    pss=$(peak_pss_kb || true)
    if [ -n "$pss" ] && [ "$pss" -gt "$peak" ] 2>/dev/null; then peak=$pss; fi
  done

  if [ "$SUITE" = battery ]; then
    adb shell dumpsys batterystats "$PKG" > "$OUT_DIR/${name%.json}.batterystats.txt" || true
    adb shell dumpsys battery reset
  fi
  adb logcat -d -s LlmBench:I AndroidRuntime:E DEBUG:F libc:F litertlm:* > "$OUT_DIR/${name%.json}.log" || true
  uid=$(adb shell cmd package list packages -U "$PKG" | sed -n 's/.*uid://p' | tr -d '\r')
  printf '{"status": "%s", "host_peak_total_pss_kb": %s, "uid": "%s"}\n' "$status" "$peak" "$uid" \
    > "$OUT_DIR/${name%.json}.host.json"
  if [ "$status" = done ]; then adb pull "$REMOTE/$name" "$OUT_DIR/$name" > /dev/null; fi
  echo "   $status, host peak PSS ${peak} kB"
done
adb shell am force-stop "$PKG"
