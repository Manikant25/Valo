#!/usr/bin/env bash
# Runs one benchmark suite of the llm-bench app N times on a connected phone, one fresh process
# per run, and pulls each run's JSON into OUT_DIR. Also samples `dumpsys meminfo` from the host
# (peak TOTAL PSS, which includes GPU memory the app can't see itself) and, for the battery
# suite, the system's batterystats power estimate for the app.
#
# Usage: run_bench.sh <load|decode|llm|battery|embed|engine> <cpu|gpu> <model file name> <runs> <out dir>
# Optional: SPEC=on turns speculative decoding on (GPU only: the engine keeps it off on CPU);
# FRESH_CACHE=all|first empties the runtime's cache dir before every run or only the first (cold load).
# CHECK=<ids> picks the engine suite's checks (comma-separated; see run_engine_checks.sh).
# TAG=<word> goes into the result file names, to keep variants of one suite apart in one folder.
# Models must already be in /sdcard/Android/data/$PKG/files/models/ (adb push; never in the APK).
# The app's build flavour adds ".full" to the package name. Set ANDROID_SERIAL to pick the phone.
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
PKG=${PKG:-com.manikant.valo.spikes.llmbench.full}
ACTIVITY=com.manikant.valo.spikes.llmbench.BenchActivity
REMOTE=/sdcard/Android/data/$PKG/files/results
TIMEOUT_S=${TIMEOUT_S:-1800}
# Seconds to let the phone cool down before each run after the first.
COOLDOWN_S=${COOLDOWN_S:-0}
THERMAL_WAIT_S=${THERMAL_WAIT_S:-600}
# Stop a run when the phone's free memory falls below this, before the system starts killing
# other apps (a runaway model can take most of the RAM).
MIN_AVAILABLE_KB=${MIN_AVAILABLE_KB:-1572864}
SPEC=${SPEC:-}
FRESH_CACHE=${FRESH_CACHE:-}
CHECK=${CHECK:-}

mkdir -p "$OUT_DIR"

peak_pss_kb() {
  adb shell dumpsys meminfo "$PKG" 2>/dev/null | awk '/TOTAL PSS:/ {print $3; exit} /^ *TOTAL / {print $2; exit}'
}

mem_available_kb() {
  adb shell cat /proc/meminfo 2>/dev/null | awk '/^MemAvailable:/ {print $2; exit}'
}

# Device state as a JSON object: thermal status (0 = none ... 6 = shutdown), the AP and skin
# temperatures, battery level and charging state, and free memory.
device_state() {
  local thermal battery meminfo
  thermal=$(adb shell dumpsys thermalservice 2>/dev/null | tr -d '\r')
  battery=$(adb shell dumpsys battery 2>/dev/null | tr -d '\r')
  meminfo=$(adb shell cat /proc/meminfo 2>/dev/null | tr -d '\r')
  printf '{"time": "%s", "thermal_status": %s, "ap_temp_c": %s, "skin_temp_c": %s, "battery_level_pct": %s, "battery_temp_c": %s, "usb_powered": %s, "ac_powered": %s, "mem_total_kb": %s, "mem_available_kb": %s}' \
    "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
    "$(awk '/^Thermal Status:/ {print $3; exit}' <<< "$thermal")" \
    "$(awk -F'[=,]' '/Current temperatures from HAL/ {f = 1} f && /mName=AP,/ {print $2; exit}' <<< "$thermal")" \
    "$(awk -F'[=,]' '/Current temperatures from HAL/ {f = 1} f && /mName=SKIN,/ {print $2; exit}' <<< "$thermal")" \
    "$(awk '/^  level:/ {print $2; exit}' <<< "$battery")" \
    "$(awk '/^  temperature:/ {print $2 / 10; exit}' <<< "$battery")" \
    "$(awk '/USB powered:/ {print $3; exit}' <<< "$battery")" \
    "$(awk '/AC powered:/ {print $3; exit}' <<< "$battery")" \
    "$(awk '/^MemTotal:/ {print $2; exit}' <<< "$meminfo")" \
    "$(awk '/^MemAvailable:/ {print $2; exit}' <<< "$meminfo")"
}

thermal_status() {
  adb shell dumpsys thermalservice 2>/dev/null | tr -d '\r' | awk '/^Thermal Status:/ {print $3; exit}'
}

# Waits (up to THERMAL_WAIT_S) until the system reports no thermal throttling (status 0).
wait_cool() {
  local waited=0
  while [ "$(thermal_status)" != 0 ] && [ "$waited" -lt "$THERMAL_WAIT_S" ]; do
    echo "   thermal status $(thermal_status), waiting"
    sleep 30
    waited=$(( waited + 30 ))
  done
}

# Never leave the phone believing it is unplugged if the script stops early.
if [ "$SUITE" = battery ]; then trap 'adb shell dumpsys battery reset > /dev/null 2>&1 || true' EXIT; fi

for run in $(seq 1 "$RUNS"); do
  name="$SUITE-$BACKEND${TAG:+-$TAG}-run$run.json"
  echo "== $name"
  if [ "$run" -gt 1 ] && [ "$COOLDOWN_S" -gt 0 ]; then sleep "$COOLDOWN_S"; fi
  wait_cool
  adb shell am force-stop "$PKG"
  adb shell rm -f "$REMOTE/$name"
  adb logcat -c
  before=$(device_state)
  if [ "$SUITE" = battery ]; then
    adb shell dumpsys battery unplug
    adb shell dumpsys batterystats --reset > /dev/null
  fi
  fresh=false
  if [ "$FRESH_CACHE" = all ] || { [ "$FRESH_CACHE" = first ] && [ "$run" = 1 ]; }; then fresh=true; fi
  adb shell am start -n "$PKG/$ACTIVITY" \
    --es suite "$SUITE" --es backend "$BACKEND" --es model "$MODEL" --ei run "$run" --es out "$name" \
    --es spec "${SPEC:-default}" --ez freshCache "$fresh" ${CHECK:+--es check "$CHECK"} > /dev/null

  peak=0
  min_avail=$(mem_available_kb || echo 0)
  start=$(date +%s)
  status=timeout
  while [ $(( $(date +%s) - start )) -lt "$TIMEOUT_S" ]; do
    sleep 3
    if adb shell ls "$REMOTE/$name" > /dev/null 2>&1; then status=done; break; fi
    if [ -z "$(adb shell pidof "$PKG" || true)" ]; then status=crashed; break; fi
    pss=$(peak_pss_kb || true)
    if [ -n "$pss" ] && [ "$pss" -gt "$peak" ] 2>/dev/null; then peak=$pss; fi
    avail=$(mem_available_kb || true)
    if [ -n "$avail" ] && [ "$avail" -lt "$min_avail" ] 2>/dev/null; then min_avail=$avail; fi
    if [ -n "$avail" ] && [ "$avail" -lt "$MIN_AVAILABLE_KB" ] 2>/dev/null; then
      adb shell am force-stop "$PKG"
      status=stopped_low_memory
      break
    fi
  done

  after=$(device_state)
  if [ "$SUITE" = battery ]; then
    adb shell dumpsys batterystats "$PKG" > "$OUT_DIR/${name%.json}.batterystats.txt" || true
    adb shell dumpsys battery reset
  fi
  adb logcat -d -s LlmBench:I AndroidRuntime:E DEBUG:F libc:F litertlm:* > "$OUT_DIR/${name%.json}.log" || true
  uid=$(adb shell cmd package list packages --user 0 -U "$PKG" | sed -n 's/.*uid://p' | tr -d '\r')
  printf '{"status": "%s", "host_peak_total_pss_kb": %s, "min_mem_available_kb": %s, "uid": "%s", "before": %s, "after": %s}\n' \
    "$status" "$peak" "$min_avail" "$uid" "$before" "$after" \
    > "$OUT_DIR/${name%.json}.host.json"
  if [ "$status" = done ]; then adb pull "$REMOTE/$name" "$OUT_DIR/$name" > /dev/null; fi
  echo "   $status, host peak PSS ${peak} kB"
done
adb shell am force-stop "$PKG"
