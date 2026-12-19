#!/usr/bin/env bash
# Puts each file given in the Files app's On My iPhone, on the booted simulator $UDID, where Tasca's import picker
# finds it. The Files app makes that folder the first time it opens, so it is opened and closed first.
# Usage: to-files.sh <file>...
set -eo pipefail
xcrun simctl launch "$UDID" com.apple.DocumentsApp
sleep 8
groups=""
for _ in $(seq 10); do
  groups=$(xcrun simctl get_app_container "$UDID" com.apple.DocumentsApp groups || true)
  if echo "$groups" | grep -q LocalStorage; then break; fi
  sleep 2
done
xcrun simctl terminate "$UDID" com.apple.DocumentsApp || true
echo "# The Files app's groups"$'\n'"$groups" | tee -a "$OUT/facts.txt"
storage="$(echo "$groups" | grep LocalStorage | sed -E 's/^[^[:space:]]+[[:space:]]+//')/File Provider Storage"
mkdir -p "$storage"
for file in "$@"; do ditto "$file" "$storage/$(basename "$file")"; done
ls -la "$storage" | tee -a "$OUT/facts.txt"
