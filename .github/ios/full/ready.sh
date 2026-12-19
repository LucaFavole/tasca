#!/usr/bin/env bash
# Unpacks the job "build"'s products.tgz, selects the Xcode that built it, then erases and boots the newest iPhone
# simulator. The job's next steps get UDID, XCTESTRUN and APP through $GITHUB_ENV.
set -eo pipefail
mkdir -p "$OUT"
tar -xzf products.tgz
# The Xcode that built the tests, in case the runners' newest one changed in between.
xcode="/Applications/$(cat Products/xcode-app.txt)"
[ -d "$xcode" ] || xcode=$(ls -d /Applications/Xcode_26*.app | grep -iv beta | sort -V | tail -1)
sudo xcode-select -s "$xcode"
xcodebuild -version | tee "$OUT/xcode-version.txt"
udid=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
runtimes = json.load(sys.stdin)["devices"]
ios = sorted((k for k in runtimes if ".iOS-" in k), key=lambda k: [int(p) for p in k.split(".iOS-")[1].split("-")])
print(next(d["udid"] for k in reversed(ios) for d in runtimes[k] if d["name"].startswith("iPhone")))
')
xcrun simctl list devices | grep "$udid" | tee "$OUT/simulator.txt"
echo "UDID=$udid" >> "$GITHUB_ENV"
echo "XCTESTRUN=$(ls "$PWD"/Products/*.xctestrun | head -1)" >> "$GITHUB_ENV"
echo "APP=$PWD/Products/Debug-iphonesimulator/Tasca.app" >> "$GITHUB_ENV"
xcrun simctl shutdown "$udid" 2> /dev/null || true
xcrun simctl erase "$udid"
xcrun simctl boot "$udid"
xcrun simctl bootstatus "$udid" -b
