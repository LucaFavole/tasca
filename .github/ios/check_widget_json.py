"""Checks the widget.json the app wrote on a fresh install (widget-fresh.json) and after the made-up expense, which is
transaction 1 (widget-seeded.json). Exits 1 on any difference. Usage: python3 check_widget_json.py <folder>"""
import datetime
import json
import pathlib
import re
import sys

folder = pathlib.Path(sys.argv[1])
problems = []


def load(name):
    path = folder / name
    if not path.exists():
        problems.append(f"{name} is missing")
        return None
    return json.loads(path.read_text(encoding="utf-8"))


KEYS = ["defaultId", "accounts", "total", "netWorth", "recent", "days", "breakdown", "netWorthChart", "hidden", "updated"]
CHART_KEYS = ["range", "message", "x", "values", "low", "high", "lowLabel", "highLabel", "description", "color"]
# This install has no investments, so each donut of the breakdown widget is its message, with amounts hidden too.
NO_DONUT = {"message": "No investments yet", "parts": []}
BREAKDOWN = {
    "regions": {"title": "Regions", **NO_DONUT},
    "sectors": {"title": "Sectors", **NO_DONUT},
    "sizes": {"title": "Company size", **NO_DONUT},
}
PIZZA = {"id": 1, "name": "Pizza", "detail": "Main · Today", "amount": "\u22128,50\u00a0€", "kind": "EXPENSE"}
MAIN = "-8,50\u00a0€"


def check_days(name, snapshot):
    """The days the recent rows' lines are written for: the day written and the 3 after, one a day."""
    written = snapshot["days"]
    try:
        if not all(re.fullmatch(r"\d{4}-\d{2}-\d{2}", d) for d in written):
            raise ValueError
        days = [datetime.date.fromisoformat(d) for d in written]
    except (TypeError, ValueError):
        return [f"{name}: days is {written!r}, expected yyyy-MM-dd dates"]
    if len(days) != 4 or any((b - a).days != 1 for a, b in zip(days, days[1:])):
        return [f"{name}: days is {snapshot['days']}, expected the day written and the 3 after"]
    return []


def check_pizza(name, recent):
    """The made-up expense, of the day written: its line reads Today, then Yesterday, then its date for good."""
    got = dict(recent[0]) if recent else None
    details = got.pop("details", None) if got else None
    found = [] if got == PIZZA else [f"{name}: recent[0] is {got!r}, expected {PIZZA!r} with its details"]
    four = details if isinstance(details, list) and len(details) == 4 else [None] * 4
    later = four[2] if isinstance(four[2], str) else ""
    if four[:2] != ["Main · Today", "Main · Yesterday"] or four[3] != later \
            or not later.startswith("Main · ") or later.endswith(("Today", "Yesterday", "Tomorrow")):
        found.append(f"{name}: recent[0] details are {details!r}, expected Today, Yesterday, then its date twice")
    return found


def check_chart(name, chart, hidden):
    """The net worth line on a fresh install, whose range is All: either no day recorded yet, or the days the app
    recorded since it was installed, ending today at the right, on a scale that holds them, labelled unless hidden."""
    if list(chart) != CHART_KEYS:
        return [f"{name}: netWorthChart keys {list(chart)}, expected {CHART_KEYS}"]
    found = []
    if chart["range"] != "All":
        found.append(f"{name}: netWorthChart range is {chart['range']!r}, expected 'All' on a fresh install")
    if not str(chart["color"]).startswith("#") or len(chart["color"]) != 7:
        found.append(f"{name}: netWorthChart color is {chart['color']!r}, expected #RRGGBB")
    if chart["message"] is not None:
        if chart["message"] != "No days recorded yet" or chart["x"] or chart["values"] or chart["low"] is not None:
            found.append(f"{name}: netWorthChart is {chart}, expected no line with the message 'No days recorded yet'")
        return found
    x, values = chart["x"], chart["values"]
    if not values or len(x) != len(values) or any(not 0 <= p <= 1 for p in x) or x[-1] != 1:
        found.append(f"{name}: netWorthChart x {x} and values {values} should pair up, within 0 to 1, ending at 1")
    elif not chart["low"] <= min(values) <= max(values) <= chart["high"]:
        found.append(f"{name}: netWorthChart scale {chart['low']} to {chart['high']} does not hold {values}")
    labelled = chart["lowLabel"] is not None and chart["highLabel"] is not None
    if labelled == hidden:
        found.append(f"{name}: netWorthChart labels {chart['lowLabel']!r} and {chart['highLabel']!r} with hidden {hidden}")
    if hidden and "€" in chart["description"]:
        found.append(f"{name}: netWorthChart description {chart['description']!r} reads an amount while amounts are hidden")
    return found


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
            # Single transactions always show their amounts.
            problems.extend(check_pizza("hidden", hidden["recent"]))
            problems.extend(check_days("hidden", hidden))
            problems.extend(check_chart("hidden", hidden["netWorthChart"], hidden=True))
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
    problems.extend(check_chart(name, snapshot["netWorthChart"], hidden=False))
    problems.extend(check_days(name, snapshot))

if fresh is not None and fresh.get("recent") != []:
    problems.append(f"fresh: recent should be empty, is {fresh.get('recent')}")

if seeded is not None and list(seeded) == KEYS:
    problems.extend(check_pizza("seeded", seeded["recent"]))
    main = seeded["accounts"][0] if seeded["accounts"] else {}
    if main.get("amount") != MAIN or main.get("amountCents") != -850:
        problems.append(f"seeded: Main is {main}, expected {MAIN!r} and -850 cents")

print("\n".join(problems) or "all widget.json checks passed")
sys.exit(1 if problems else 0)
