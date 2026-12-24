#!/usr/bin/env bash
# Erases the simulator $UDID and installs $APP on it, opens Tasca once so that it makes its database, then adds one
# made-up expense, transaction 1, which the light check's tests open. Notifications stay unanswered: the light check's
# testNotificationsRefused refuses them. Prints the app's data folder.
set -eo pipefail
xcrun simctl shutdown "$UDID" 2> /dev/null || true
xcrun simctl erase "$UDID"
xcrun simctl boot "$UDID"
xcrun simctl bootstatus "$UDID" -b > /dev/null
xcrun simctl install "$UDID" "$APP"
xcrun simctl launch "$UDID" app.tasca > /dev/null
sleep 20
xcrun simctl terminate "$UDID" app.tasca || true
data=$(xcrun simctl get_app_container "$UDID" app.tasca data)
sqlite3 "$data/Documents/tasca.db" "
  INSERT INTO txn (kind, amountCents, date, accountId, categoryId, note, createdAt)
  VALUES ('EXPENSE', 850, CAST(strftime('%s', 'now') AS INTEGER) / 86400,
          (SELECT id FROM account WHERE deleted = 0 ORDER BY id LIMIT 1),
          (SELECT id FROM category WHERE kind = 'EXPENSE' ORDER BY id LIMIT 1),
          'Pizza', CAST(strftime('%s', 'now') AS INTEGER) * 1000);"
echo "$data"
