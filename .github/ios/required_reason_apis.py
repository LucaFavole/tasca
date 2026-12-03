"""Lists the APIs Apple asks a privacy manifest to give a reason for, as each Mach-O file in an app bundle imports them,
and compares their categories with the PrivacyInfo.xcprivacy of the app or extension that holds the file. Exits 1 when
a category is used but not declared, or declared but not used. Usage: python3 required_reason_apis.py <Tasca.app>
The API names come from Apple's "Describing use of required reason API"; getattrlist is in two of its categories."""
import pathlib
import plistlib
import subprocess
import sys

CATEGORIES = {
    "NSPrivacyAccessedAPICategoryFileTimestamp": {
        "symbols": ["_stat", "_fstat", "_lstat", "_fstatat", "_getattrlist", "_fgetattrlist", "_getattrlistbulk",
                    "_getattrlistat", "_NSFileCreationDate", "_NSFileModificationDate",
                    "_NSURLContentModificationDateKey", "_NSURLCreationDateKey"],
        "selectors": ["fileModificationDate", "fileCreationDate"],
    },
    "NSPrivacyAccessedAPICategorySystemBootTime": {
        "symbols": ["_mach_absolute_time"],
        "selectors": ["systemUptime"],
    },
    "NSPrivacyAccessedAPICategoryDiskSpace": {
        "symbols": ["_statfs", "_statvfs", "_fstatfs", "_fstatvfs", "_getattrlist", "_fgetattrlist", "_getattrlistat",
                    "_NSFileSystemFreeSize", "_NSFileSystemSize",
                    "_NSURLVolumeAvailableCapacityKey", "_NSURLVolumeAvailableCapacityForImportantUsageKey",
                    "_NSURLVolumeAvailableCapacityForOpportunisticUsageKey", "_NSURLVolumeTotalCapacityKey"],
        "selectors": [],
    },
    "NSPrivacyAccessedAPICategoryActiveKeyboards": {"symbols": [], "selectors": ["activeInputModes"]},
    "NSPrivacyAccessedAPICategoryUserDefaults": {"symbols": ["_OBJC_CLASS_$_NSUserDefaults"], "selectors": []},
}


def machos(bundle):
    for path in sorted(bundle.rglob("*")):
        if path.is_file() and not path.is_symlink():
            with path.open("rb") as file:
                if file.read(4) in (b"\xcf\xfa\xed\xfe", b"\xca\xfe\xba\xbe"):
                    yield path


def found_in(binary):
    imported = set(subprocess.run(["nm", "-u", str(binary)], capture_output=True, text=True).stdout.split())
    data = binary.read_bytes()
    found = {}
    for category, apis in CATEGORIES.items():
        hits = [s for s in apis["symbols"] if s in imported]
        hits += [s for s in apis["selectors"] if b"\0" + s.encode() + b"\0" in data]
        if hits:
            found[category] = hits
    return found


def owner(binary):
    """The innermost .app or .appex folder holding [binary]: its privacy manifest covers the binary."""
    return next(parent for parent in binary.parents if parent.suffix in (".app", ".appex"))


app = pathlib.Path(sys.argv[1])
used = {}
for binary in machos(app):
    found = found_in(binary)
    print(binary.relative_to(app))
    for category, hits in found.items():
        print(f"  {category}: {', '.join(hits)}")
    if not found:
        print("  none")
    used.setdefault(owner(binary), set()).update(found)

wrong = False
for bundle, categories in used.items():
    manifest = bundle / "PrivacyInfo.xcprivacy"
    declared = set()
    if manifest.exists():
        declared = {entry["NSPrivacyAccessedAPIType"] for entry in plistlib.loads(manifest.read_bytes())["NSPrivacyAccessedAPITypes"]}
    print()
    print(f"{bundle.relative_to(app.parent)}: declares {', '.join(sorted(declared)) or 'nothing'}")
    print(f"  used but not declared: {', '.join(sorted(categories - declared)) or 'none'}")
    print(f"  declared but not used: {', '.join(sorted(declared - categories)) or 'none'}")
    wrong |= categories != declared
sys.exit(1 if wrong else 0)
