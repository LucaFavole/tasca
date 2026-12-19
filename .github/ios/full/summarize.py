"""Writes the full check's summary in Markdown: every checklist item with how it went, then the tests no item lists.
Usage: python3 summarize.py <items.tsv> <results folder>
Each results file is what `xcresulttool get test-results tests` printed for one run of tests. An item passes when every
test it lists passed. Exits 1 when an item failed."""
import csv
import json
import pathlib
import sys

PASSED = "passed"
STAND_IN = "simulator: passed, real iPhone still needed"


def cases(node, found):
    """Adds each test case under [node] to [found]: its identifier, without "()", to a list of (result, retried)."""
    if isinstance(node, dict):
        if node.get("nodeType") == "Test Case":
            identifier = (node.get("nodeIdentifier") or node.get("name", "")).replace("()", "")
            runs = [child.get("result") for child in node.get("children", []) if child.get("nodeType") == "Repetition"]
            found.setdefault(identifier, []).append((node.get("result"), "Failed" in runs))
        for value in node.values():
            cases(value, found)
    elif isinstance(node, list):
        for value in node:
            cases(value, found)
    return found


def runs_of(test, results):
    """The runs of [test], such as TascaUITests/testTabs, whatever prefix the results give it."""
    return [run for identifier, runs in results.items() if identifier == test or identifier.endswith("/" + test) for run in runs]


def outcome(item, results):
    tests = item["tests"].split()
    if not tests:
        return "not checked yet"
    runs = [runs_of(test, results) for test in tests]
    if not all(runs):
        return "not run"
    flat = [run for test_runs in runs for run in test_runs]
    if any(result != "Passed" for result, _ in flat):
        return "failed"
    label = STAND_IN if item["check"] == "stand-in" else PASSED
    return label + (" (on retry)" if any(retried for _, retried in flat) else "")


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    items = list(csv.DictReader(open(sys.argv[1], encoding="utf-8"), delimiter="\t", quoting=csv.QUOTE_NONE))
    results = {}
    for path in sorted(pathlib.Path(sys.argv[2]).glob("*.json")):
        try:
            cases(json.loads(path.read_text(encoding="utf-8")), results)
        except json.JSONDecodeError:
            print(f"Unreadable results: {path.name}\n")

    print("# iPhone full check\n")
    print("| Item | | Result |\n| --- | --- | --- |")
    counts = {}
    for item in items:
        result = outcome(item, results)
        counts[result.split(" (")[0]] = counts.get(result.split(" (")[0], 0) + 1
        print(f"| {item['id']} | {item['name']} | {result} |")
    print("\n" + ", ".join(f"{count} {result}" for result, count in counts.items()) + f", of {len(items)} items.\n")

    # The spike, the light check's other tests, and those of an item that is only checked in part so far.
    listed = [test for item in items for test in item["tests"].split()]
    others = sorted(identifier for identifier in results if not any(identifier == t or identifier.endswith("/" + t) for t in listed))
    if others:
        print("## Tests no item lists yet\n\n| Test | Result |\n| --- | --- |")
        for identifier in others:
            runs = results[identifier]
            print(f"| {identifier} | {', '.join(result or '?' for result, _ in runs)} |")
    return 1 if counts.get("failed") else 0


if __name__ == "__main__":
    sys.exit(main())
