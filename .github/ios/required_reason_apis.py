"""Lists the APIs Apple asks a privacy manifest to give a reason for, as each Mach-O file in an app bundle imports them,
and compares their categories with PrivacyInfo.xcprivacy. Usage: python3 required_reason_apis.py <Tasca.app>
The API names come from Apple's "Describing use of required reason API"."""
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
        "symbols": ["_statfs", "_statvfs", "_fstatfs", "_fstatvfs", "_NSFileSystemFreeSize", "_NSFileSystemSize",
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


bundle = pathlib.Path(sys.argv[1])
used = set()
for binary in machos(bundle):
    found = found_in(binary)
    print(binary.relative_to(bundle))
    for category, hits in found.items():
        print(f"  {category}: {', '.join(hits)}")
        if ".appex" not in str(binary):
            used.add(category)
    if not found:
        print("  none")

manifest = bundle / "PrivacyInfo.xcprivacy"
declared = set()
if manifest.exists():
    declared = {entry["NSPrivacyAccessedAPIType"] for entry in plistlib.loads(manifest.read_bytes())["NSPrivacyAccessedAPITypes"]}
    print(f"\nPrivacyInfo.xcprivacy is in the bundle and declares: {', '.join(sorted(declared)) or 'nothing'}")
else:
    print("\nPrivacyInfo.xcprivacy is not in the bundle")
print(f"Used by the app but not declared: {', '.join(sorted(used - declared)) or 'none'}")
print(f"Declared but not found in the app: {', '.join(sorted(declared - used)) or 'none'}")
