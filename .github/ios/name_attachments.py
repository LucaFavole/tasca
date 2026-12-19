"""Copies the screenshots `xcresulttool export attachments` wrote, under the names the UI tests gave them.
Usage: python3 name_attachments.py <exported folder> <out folder>"""
import json
import pathlib
import re
import shutil
import sys

exported, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)


def attachments(node):
    if isinstance(node, dict):
        if "exportedFileName" in node:
            yield node
        for value in node.values():
            yield from attachments(value)
    elif isinstance(node, list):
        for value in node:
            yield from attachments(value)


for item in attachments(json.loads((exported / "manifest.json").read_text(encoding="utf-8"))):
    source = exported / item["exportedFileName"]
    # The suggested name is "<name>_<index>_<uuid>.png"; the name the test gave comes first. A failed check adds
    # attachments such as 'Debug description for "Allow" Button', and upload-artifact refuses the whole upload over
    # a name with a quote, a colon or another character Windows forbids.
    name = re.sub(r'["\\/:<>|*?\r\n]', "", item.get("suggestedHumanReadableName", source.name).split("_")[0])
    shutil.copy(source, out / f"{name}{source.suffix}")
    print(f"{name}{source.suffix}")
