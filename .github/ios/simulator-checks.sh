#!/usr/bin/env bash
# Installs Tasca on a fresh simulator, saves screenshots, the files in Documents and widget.json before and after one
# made-up expense, which becomes transaction 1, then checks widget.json. Usage: simulator-checks.sh <udid> <Tasca.app> <out>
set -euo pipefail
udid=$1 app=$2 out=$3
mkdir -p "$out"

xcrun simctl boot "$udid" 2>/dev/null || true
xcrun simctl bootstatus "$udid" -b
xcrun simctl install "$udid" "$app"

shot() { sleep "$2"; xcrun simctl io "$udid" screenshot "$out/$1.png" > /dev/null; echo "screenshot $1"; }
quit() { xcrun simctl terminate "$udid" app.tasca 2> /dev/null || true; sleep 2; }
# Waits up to 90 seconds for the app to write widget.json with $1 true of it, since a slow runner can take far longer
# than usual. On timeout it returns anyway, so the copy and the check below still report what is there.
wait_widget() {
  for _ in $(seq 45); do
    python3 -c "import json, sys; sys.exit(0 if $1 else 1)" "$group/widget.json" 2> /dev/null && return
    sleep 2
  done
  echo "widget.json still not as expected after 90 s" | tee -a "$out/app-group.txt"
}

# A fresh install: Home, and iOS asks for notifications because the reminder starts on.
xcrun simctl launch "$udid" app.tasca
shot 01-first-launch-notification-prompt 20
data=$(xcrun simctl get_app_container "$udid" app.tasca data)
ls -la "$data/Documents" | tee "$out/documents.txt"
group=$(xcrun simctl get_app_container "$udid" app.tasca group.app.tasca || true)
echo "App Group container: ${group:-missing}" | tee "$out/app-group.txt"
wait_widget "json.load(open(sys.argv[1])) is not None"
cp "$group/widget.json" "$out/widget-fresh.json" || echo "no widget.json after the first launch" | tee -a "$out/app-group.txt"

# One made-up expense, written while the app is closed, then the app's widget.json must list it.
quit
sqlite3 "$data/Documents/tasca.db" "
  INSERT INTO txn (kind, amountCents, date, accountId, categoryId, note, createdAt)
  VALUES ('EXPENSE', 850, CAST(strftime('%s', 'now') AS INTEGER) / 86400,
          (SELECT id FROM account WHERE deleted = 0 ORDER BY id LIMIT 1),
          (SELECT id FROM category WHERE kind = 'EXPENSE' ORDER BY id LIMIT 1),
          'Pizza', CAST(strftime('%s', 'now') AS INTEGER) * 1000);"
xcrun simctl launch "$udid" app.tasca
wait_widget "json.load(open(sys.argv[1]))['recent']"
shot 02-home-with-expense 2
cp "$group/widget.json" "$out/widget-seeded.json" || echo "no widget.json after the expense" | tee -a "$out/app-group.txt"
quit
python3 "$(dirname "$0")/check_widget_json.py" "$out" | tee "$out/widget-checks.txt"
