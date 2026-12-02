#!/usr/bin/env bash
# Installs Tasca on a simulator, follows its tasca:// links warm and cold, and saves a screenshot after each step,
# the files in Documents and widget.json before and after one made-up expense. Usage: simulator-checks.sh <udid> <Tasca.app> <out>
set -euo pipefail
udid=$1 app=$2 out=$3
mkdir -p "$out"

xcrun simctl boot "$udid" 2>/dev/null || true
xcrun simctl bootstatus "$udid" -b
xcrun simctl install "$udid" "$app"

shot() { sleep "$2"; xcrun simctl io "$udid" screenshot "$out/$1.png" > /dev/null; echo "screenshot $1"; }
quit() { xcrun simctl terminate "$udid" app.tasca 2> /dev/null || true; sleep 2; }
link() { xcrun simctl openurl "$udid" "$1"; }

# A fresh install: Home, and iOS asks for notifications because the reminder starts on.
xcrun simctl launch "$udid" app.tasca
shot 01-first-launch-notification-prompt 20
data=$(xcrun simctl get_app_container "$udid" app.tasca data)
ls -la "$data/Documents" | tee "$out/documents.txt"
group=$(xcrun simctl get_app_container "$udid" app.tasca group.app.tasca || true)
echo "App Group container: ${group:-missing}" | tee "$out/app-group.txt"
cp "$group/widget.json" "$out/widget-fresh.json" || echo "no widget.json after the first launch" | tee -a "$out/app-group.txt"

# The prompt is asked once, so the second launch shows Home alone.
quit
xcrun simctl launch "$udid" app.tasca
shot 02-second-launch-home 12
link tasca://add
shot 03-warm-add-keypad 5
link tasca://open
shot 04-warm-open-stays 5

# One made-up expense, written while the app is closed, then the app's widget.json must list it.
quit
sqlite3 "$data/Documents/tasca.db" "
  INSERT INTO txn (kind, amountCents, date, accountId, categoryId, note, createdAt)
  VALUES ('EXPENSE', 850, CAST(strftime('%s', 'now') AS INTEGER) / 86400,
          (SELECT id FROM account WHERE deleted = 0 ORDER BY id LIMIT 1),
          (SELECT id FROM category WHERE kind = 'EXPENSE' ORDER BY id LIMIT 1),
          'Pizza', CAST(strftime('%s', 'now') AS INTEGER) * 1000);"
xcrun simctl launch "$udid" app.tasca
shot 05-home-with-expense 12
cp "$group/widget.json" "$out/widget-seeded.json" || echo "no widget.json after the expense" | tee -a "$out/app-group.txt"
id=$(sqlite3 "$data/Documents/tasca.db" "SELECT MAX(id) FROM txn;")
link "tasca://txn/$id"
shot 06-warm-txn-edit 5

# Cold launches: the link must survive until the Compose UI exists.
quit
link tasca://add
shot 07-cold-add-keypad 15
quit
link "tasca://txn/$id"
shot 08-cold-txn-edit 15

# Voice: iOS asks for speech recognition with the Info.plist text.
quit
link tasca://voice
shot 09-cold-voice-permission 15

python3 - "$out" "$id" << 'EOF'
import json, sys, pathlib
out, txn_id = pathlib.Path(sys.argv[1]), int(sys.argv[2])
problems = []

def load(name):
    path = out / name
    if not path.exists():
        problems.append(f"{name} is missing")
        return None
    return json.loads(path.read_text(encoding="utf-8"))

keys = ["defaultId", "accounts", "total", "netWorth", "recent", "updated"]
fresh, seeded = load("widget-fresh.json"), load("widget-seeded.json")
for name, snap in [("fresh", fresh), ("seeded", seeded)]:
    if snap is None:
        continue
    if list(snap) != keys:
        problems.append(f"{name}: keys {list(snap)}, expected {keys}")
    if [a["name"] for a in snap["accounts"]] != ["Main"]:
        problems.append(f"{name}: accounts {snap['accounts']}, expected only Main")
    if snap["defaultId"] != snap["accounts"][0]["id"]:
        problems.append(f"{name}: defaultId {snap['defaultId']} is not Main")
if fresh is not None and fresh["recent"] != []:
    problems.append(f"fresh: recent should be empty, is {fresh['recent']}")
if seeded is not None:
    want = {"id": txn_id, "name": "Pizza", "detail": "Main · Today", "amount": "−8,50 €", "kind": "EXPENSE"}
    got = seeded["recent"][0] if seeded["recent"] else None
    if got != want:
        problems.append(f"seeded: recent[0] is {got!r}, expected {want!r}")
    if seeded["accounts"][0]["amountCents"] != -850:
        problems.append(f"seeded: Main is {seeded['accounts'][0]}, expected -850 cents")

(out / "widget-checks.txt").write_text("\n".join(problems) or "all widget.json checks passed\n", encoding="utf-8")
print("\n".join(problems) or "all widget.json checks passed")
sys.exit(1 if problems else 0)
EOF
