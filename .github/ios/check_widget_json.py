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


KEYS = ["defaultId", "accounts", "total", "netWorth", "recent", "breakdown", "hidden", "updated"]
# This install has no investments, so each donut of the breakdown widget is its message, with amounts hidden too.
NO_DONUT = {"message": "No investments yet", "parts": []}
BREAKDOWN = {
    "regions": {"title": "Regions", **NO_DONUT},
    "sectors": {"title": "Sectors", **NO_DONUT},
    "sizes": {"title": "Company size", **NO_DONUT},
}
PIZZA = {"id": 1, "name": "Pizza", "detail": "Main · Today", "amount": "\u22128,50\u00a0€", "kind": "EXPENSE"}
MAIN = "-8,50\u00a0€"

if "--hidden" in sys.argv:
    # The Total and the Net worth are masked and keep their cents; Main, the default account, and the transaction still show their amounts.
    hidden = load("widget-hidden.json")
    if hidden is not None:
        masked = "****\u00a0€"
        if list(hidden) != KEYS:
            problems.append(f"hidden: keys {list(hidden)}, expected {KEYS}")
        else:
            if hidden["breakdown"] != BREAKDOWN:
                problems.append(f"hidden: breakdown is {hidden['breakdown']}, expected {BREAKDOWN}")
            if hidden["hidden"] is not True:
                problems.append(f"hidden: hidden is {hidden['hidden']!r}, expected true")
            main = hidden["accounts"][0] if hidden["accounts"] else {}
            if main.get("amount") != MAIN or main.get("amountCents") != -850:
                problems.append(f"hidden: Main is {main}, expected {MAIN!r} and -850 cents, since the default account always shows")
            for name, figure in [("total", hidden["total"]), ("netWorth", hidden["netWorth"])]:
                if figure.get("amount") != masked or figure.get("amountCents") != -850:
                    problems.append(f"hidden: {name} is {figure}, expected {masked!r} and -850 cents")
            got = hidden["recent"][0] if hidden["recent"] else None
            if got != PIZZA:
                problems.append(f"hidden: recent[0] is {got!r}, expected {PIZZA!r}, since single transactions always show")
    print("\n".join(problems) or "the widget.json written with amounts hidden passed")
    sys.exit(1 if problems else 0)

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
    if snapshot["breakdown"] != BREAKDOWN:
        problems.append(f"{name}: breakdown is {snapshot['breakdown']}, expected {BREAKDOWN}")
    if snapshot["hidden"] is not False:
        problems.append(f"{name}: hidden is {snapshot['hidden']!r}, expected false, since a fresh install shows amounts")
    for figure in ("total", "netWorth"):
        if set(snapshot[figure]) != {"amount", "amountCents"}:
            problems.append(f"{name}: {figure} is {snapshot[figure]}, expected amount and amountCents")

if fresh is not None and fresh.get("recent") != []:
    problems.append(f"fresh: recent should be empty, is {fresh.get('recent')}")

if seeded is not None and list(seeded) == KEYS:
    got = seeded["recent"][0] if seeded["recent"] else None
    if got != PIZZA:
        problems.append(f"seeded: recent[0] is {got!r}, expected {PIZZA!r}")
    main = seeded["accounts"][0] if seeded["accounts"] else {}
    if main.get("amount") != MAIN or main.get("amountCents") != -850:
        problems.append(f"seeded: Main is {main}, expected {MAIN!r} and -850 cents")

print("\n".join(problems) or "all widget.json checks passed")
sys.exit(1 if problems else 0)
