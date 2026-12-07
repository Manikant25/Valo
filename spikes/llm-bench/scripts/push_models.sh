#!/usr/bin/env bash
# Copies model files to the llm-bench app's external files dir on the connected phone.
# The app has to create the folder first (a folder made by adb is unreadable to the app), so this
# launches it once with suite=init. Install the app before running this.
#
# Usage: push_models.sh <model file>...
set -euo pipefail

PKG=com.manikant.valo.spikes.llmbench
DIR=/sdcard/Android/data/$PKG/files/models

adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/.BenchActivity" --es suite init > /dev/null
sleep 2
adb shell am force-stop "$PKG"
for model in "$@"; do
  adb push "$model" "$DIR/"
done
adb shell ls -l "$DIR"
