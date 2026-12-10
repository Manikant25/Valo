#!/usr/bin/env bash
# Copies model files to the llm-bench app's external files dir on the connected phone.
# The app has to create the folder first (a folder made by adb is unreadable to the app), so this
# launches it once with suite=init. Install the app before running this.
#
# Large pushes over USB can drop the connection, so each file is pushed on its own, checked by
# size and sha256 on the device, and retried (after waiting for the device) if anything is off.
# A file that is already on the device with the right hash is skipped. Set ANDROID_SERIAL to pick
# the phone when more than one device is attached.
#
# Usage: push_models.sh <model file>...
set -euo pipefail

PKG=${PKG:-com.manikant.valo.spikes.llmbench.full}
ACTIVITY=com.manikant.valo.spikes.llmbench.BenchActivity
DIR=/sdcard/Android/data/$PKG/files/models
ATTEMPTS=${ATTEMPTS:-3}

local_sha() { shasum -a 256 "$1" | cut -d' ' -f1; }
remote_size() { adb shell stat -c %s "$DIR/$1" 2>/dev/null | tr -d '\r' || true; }
remote_sha() { adb shell sha256sum "$DIR/$1" 2>/dev/null | cut -d' ' -f1 | tr -d '\r' || true; }
free_bytes() { adb shell df -k /sdcard | awk 'NR == 2 {print $4 * 1024}' | tr -d '\r'; }

adb wait-for-device
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/$ACTIVITY" --es suite init > /dev/null
sleep 2
adb shell am force-stop "$PKG"

for model in "$@"; do
  name=$(basename "$model")
  size=$(stat -f %z "$model" 2>/dev/null || stat -c %s "$model")
  sha=$(local_sha "$model")
  if [ "$(remote_size "$name")" = "$size" ] && [ "$(remote_sha "$name")" = "$sha" ]; then
    echo "== $name already on device"
    continue
  fi
  free=$(free_bytes)
  # Keep 2 GB free on top of the file so the phone itself is never squeezed.
  if [ "$free" -lt $(( size + 2 * 1024 * 1024 * 1024 )) ]; then
    echo "Not enough space for $name: $free bytes free, $size needed" >&2
    exit 1
  fi
  ok=false
  for attempt in $(seq 1 "$ATTEMPTS"); do
    echo "== $name ($size bytes), attempt $attempt"
    adb wait-for-device
    adb shell rm -f "$DIR/$name"
    if adb push "$model" "$DIR/$name" && [ "$(remote_size "$name")" = "$size" ] \
        && [ "$(remote_sha "$name")" = "$sha" ]; then
      ok=true
      break
    fi
    echo "   push or check failed, retrying" >&2
    sleep 5
  done
  if [ "$ok" != true ]; then
    echo "Giving up on $name after $ATTEMPTS attempts" >&2
    exit 1
  fi
  echo "   verified sha256 $sha"
done
adb shell ls -l "$DIR"
