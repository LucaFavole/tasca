"""Checks the widget.json the app wrote on a fresh install (widget-fresh.json) and after the made-up expense, which is
transaction 1 (widget-seeded.json). Exits 1 on any difference. Usage: python3 check_widget_json.py <folder>"""
import json
import pathlib
import sys

folder = pathlib.Path(sys.argv[1])
problems = []


def load(name):
    path = folder / name
    if not path.exists():
        problems.append(f"{name} is missing")
        return None
    return json.loads(path.read_text(encoding="utf-8"))


KEYS = ["defaultId", "accounts", "total", "netWorth", "recent", "hidden", "updated"]
fresh, seeded = load("widget-fresh.json"), load("widget-seeded.json")

for name, snapshot in [("fresh", fresh), ("seeded", seeded)]:
    if snapshot is None:
        continue
    if list(snapshot) != KEYS:
        problems.append(f"{name}: keys {list(snapshot)}, expected {KEYS}")
        continue
    accounts = snapshot["accounts"]
    if [a.get("name") for a in accounts] != ["Main"]:
        problems.append(f"{name}: accounts {accounts}, expected only Main")
    elif snapshot["defaultId"] != accounts[0]["id"]:
        problems.append(f"{name}: defaultId {snapshot['defaultId']} is not Main")
    if snapshot["hidden"] is not False:
        problems.append(f"{name}: hidden is {snapshot['hidden']!r}, expected false, since a fresh install shows amounts")
    for figure in ("total", "netWorth"):
        if set(snapshot[figure]) != {"amount", "amountCents"}:
            problems.append(f"{name}: {figure} is {snapshot[figure]}, expected amount and amountCents")

if fresh is not None and fresh.get("recent") != []:
    problems.append(f"fresh: recent should be empty, is {fresh.get('recent')}")

if seeded is not None and list(seeded) == KEYS:
    want = {"id": 1, "name": "Pizza", "detail": "Main · Today", "amount": "−8,50 €", "kind": "EXPENSE"}
    got = seeded["recent"][0] if seeded["recent"] else None
    if got != want:
        problems.append(f"seeded: recent[0] is {got!r}, expected {want!r}")
    main = seeded["accounts"][0] if seeded["accounts"] else {}
    if main.get("amount") != "-8,50 €" or main.get("amountCents") != -850:
        problems.append(f"seeded: Main is {main}, expected -8,50 € and -850 cents")

print("\n".join(problems) or "all widget.json checks passed")
sys.exit(1 if problems else 0)
