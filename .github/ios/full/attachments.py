"""Copies what `xcresulttool export attachments` wrote into one folder per test, under the names the tests gave.
Usage: python3 attachments.py <exported folder> <out folder>"""
import json
import pathlib
import re
import shutil
import sys

exported, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])


def attachments(node, test="unknown"):
    """Yields each attachment with the test it belongs to, wherever the manifest puts it."""
    if isinstance(node, dict):
        test = node.get("testIdentifier", test)
        if "exportedFileName" in node:
            yield test, node
        for value in node.values():
            yield from attachments(value, test)
    elif isinstance(node, list):
        for value in node:
            yield from attachments(value, test)


def safe(name):
    """[name] with letters, digits, dots, dashes, underscores and spaces only: an artifact refuses quotes, colons and
    the like, which XCTest puts in the names of the attachments it adds by itself, such as `"Allow" Button`."""
    return re.sub(r"[^A-Za-z0-9._ -]", "-", name)


manifest = exported / "manifest.json"
if not manifest.exists():
    sys.exit(0)
for test, item in attachments(json.loads(manifest.read_text(encoding="utf-8"))):
    # "AppSpike/test1Paste()" becomes the folder AppSpike-test1Paste.
    folder = out / safe(test.replace("()", "").replace("/", "-"))
    folder.mkdir(parents=True, exist_ok=True)
    source = exported / item["exportedFileName"]
    # The suggested name is "<name>_<index>_<uuid>.<extension>"; the name the test gave comes first.
    stem = pathlib.Path(item.get("suggestedHumanReadableName", source.name)).stem
    parts = stem.rsplit("_", 2)
    name = safe(parts[0] if len(parts) == 3 else stem)
    target, copy = folder / f"{name}{source.suffix}", 2
    while target.exists():
        target, copy = folder / f"{name}-{copy}{source.suffix}", copy + 1
    shutil.copy(source, target)
