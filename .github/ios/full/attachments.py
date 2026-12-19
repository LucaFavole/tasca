"""Copies what `xcresulttool export attachments` wrote into one folder per test, under the names the tests gave, with
each screenshot as a JPEG: a full-size PNG is about 1 MB, the JPEG about 60 KB. macOS only, for sips.
Usage: python3 attachments.py <exported folder> <out folder>"""
import json
import pathlib
import re
import shutil
import struct
import subprocess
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


def jpeg(source, target):
    """Writes the PNG [source] to [target] as a JPEG at quality 70, at most 1600 pixels on its longer side."""
    with open(source, "rb") as png:
        width, height = struct.unpack(">II", png.read(24)[16:24])
    resize = ["-Z", "1600"] if max(width, height) > 1600 else []
    subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "70", *resize, str(source), "--out", str(target)],
                   check=True, capture_output=True)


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
    suffix = ".jpg" if source.suffix == ".png" else source.suffix
    target, copy = folder / f"{name}{suffix}", 2
    while target.exists():
        target, copy = folder / f"{name}-{copy}{suffix}", copy + 1
    if source.suffix == ".png":
        jpeg(source, target)
    else:
        shutil.copy(source, target)
