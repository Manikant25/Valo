#!/usr/bin/env bash
# fetch.sh URL OUT SHA256: download URL to OUT, retrying with backoff, and check its SHA-256.
# The file is written next to OUT as OUT.part and moved into place only once the hash matches,
# so a cut-off or wrong download never lands where actions/cache would save it.
# Waits 15, 30, 60, 120, 240 s between six attempts (FETCH_ATTEMPTS, FETCH_DELAY override them).
set -euo pipefail
url="$1" out="$2" sha="$3"
attempts="${FETCH_ATTEMPTS:-6}"
part="$out.part"
mkdir -p "$(dirname "$out")"
rm -f "$part"
for attempt in $(seq 1 "$attempts"); do
  # -C - resumes a cut-off download; curl's own --retry covers quick blips (5xx, timeouts) in between.
  if curl -fsSL --connect-timeout 30 --retry 2 --retry-delay 5 -C - -o "$part" "$url"; then
    break
  fi
  if [ "$attempt" -eq "$attempts" ]; then
    echo "::error::$url: no download after $attempts attempts"
    exit 1
  fi
  delay=$((${FETCH_DELAY:-15} * 2 ** (attempt - 1)))
  echo "::warning::$url: attempt $attempt failed, retrying in ${delay}s"
  sleep "$delay"
done
echo "$sha  $part" | sha256sum -c -
mv "$part" "$out"
