"""Checks the merged manifests of the two build flavors (AgDR-0011).

The GitHub flavor updates itself, so its manifest must declare the update pieces: the permission to install an
APK, the permission that keeps the daily job after a restart, the screenless install activity, the download
receiver and the daily job service (with the system-only bind permission). The Play flavor has no update code,
so its manifest must declare none of them, and no component of the update package. Both flavors keep the FileProvider,
because "Send logs" uses it, and the usage counts job service (AgDR-0019), with the system-only bind permission.

  python3 .github/scripts/check_manifests.py [--root DIR] [--variant debug|release]

It reads the merged manifest that the Android Gradle plugin writes for each flavor:
app/build/intermediates/merged_manifests/<flavor><Variant>/process<Flavor><Variant>Manifest/AndroidManifest.xml.
Run it after the matching `process<Flavor><Variant>Manifest` tasks. It parses the XML, so a comment that names a
class does not count. It reads every tag that grants a permission (`uses-permission`, `uses-permission-sdk-23`,
`uses-permission-sdk-m`) and the target of every `<activity-alias>`. Errors print as "::error::" lines, so GitHub shows them on the run.
Exit status: 0 when both manifests are right, 1 when not.
"""
import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANDROID = "{http://schemas.android.com/apk/res/android}name"
TARGET = "{http://schemas.android.com/apk/res/android}targetActivity"
# Every tag that grants a permission. uses-permission-sdk-23 and uses-permission-sdk-m apply from API 23, and
# the app's minSdk is 29, so each of them grants the permission just like uses-permission.
PERMISSION_TAGS = ("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")
PERMISSION = "{http://schemas.android.com/apk/res/android}permission"
INSTALL_PERMISSION = "android.permission.REQUEST_INSTALL_PACKAGES"
BOOT_PERMISSION = "android.permission.RECEIVE_BOOT_COMPLETED"  # keeps the persisted daily job after a restart
UPDATE_PERMISSIONS = (INSTALL_PERMISSION, BOOT_PERMISSION)
JOB_SERVICE = "UpdateJobService"
BIND_JOB_SERVICE = "android.permission.BIND_JOB_SERVICE"
UPDATE_CLASSES = ("InstallUpdateActivity", "UpdateInstallReceiver", JOB_SERVICE)  # simple names of the update components
UPDATE_PACKAGE = ".update."  # every class of the update feature lives in a package that ends with "update"
FILE_PROVIDER = "androidx.core.content.FileProvider"
USAGE_JOB_SERVICE = "UsageJobService"  # sends the usage counts; not persisted, so it needs no boot permission
FLAVORS = ("github", "play")


class ManifestError(Exception):
    """A manifest that is missing or not XML."""


def manifest_path(root, flavor, variant):
    """Where the Android Gradle plugin writes the merged manifest of one flavor and variant."""
    folder = f"{flavor}{variant.capitalize()}"
    return Path(root) / "app/build/intermediates/merged_manifests" / folder / f"process{flavor.capitalize()}{variant.capitalize()}Manifest" / "AndroidManifest.xml"


def read(path):
    """What a manifest declares, as three sets: the permissions, the component class names, and the activities
    that an <activity-alias> points at (an alias with another name would hide the class it targets)."""
    try:
        tree = ET.parse(path)
    except (OSError, ET.ParseError) as e:
        raise ManifestError(f"{path} is missing or is not a manifest ({e}). Run the processManifest task first.")
    permissions = {e.get(ANDROID) for tag in PERMISSION_TAGS for e in tree.iter(tag) if e.get(ANDROID)}
    classes = {e.get(ANDROID) for tag in ("activity", "activity-alias", "service", "receiver", "provider")
               for e in tree.iter(tag) if e.get(ANDROID)}
    targets = {e.get(TARGET) for e in tree.iter("activity-alias") if e.get(TARGET)}
    return permissions, classes, targets


def read_service_permissions(path):
    """The permission that each <service> requires, by the class's simple name (None when it requires none)."""
    try:
        tree = ET.parse(path)
    except (OSError, ET.ParseError) as e:
        raise ManifestError(f"{path} is missing or is not a manifest ({e}). Run the processManifest task first.")
    return {simple(e.get(ANDROID)): e.get(PERMISSION) for e in tree.iter("service") if e.get(ANDROID)}


def simple(name):
    return name.rsplit(".", 1)[-1]


def problems(flavor, permissions, classes, targets=frozenset(), service_permissions=None):
    """What is wrong in the manifest of one flavor: a list of sentences, empty when it is right."""
    found = []
    simple_names = {simple(c) for c in classes}
    if FILE_PROVIDER not in classes:
        found.append(f"The {flavor} manifest has no {FILE_PROVIDER}. \"Send logs\" needs it.")
    if USAGE_JOB_SERVICE not in simple_names:
        found.append(f"The {flavor} manifest does not declare {USAGE_JOB_SERVICE}. The usage counts need it.")
    elif service_permissions is not None and service_permissions.get(USAGE_JOB_SERVICE) != BIND_JOB_SERVICE:
        found.append(f"The {flavor} manifest declares {USAGE_JOB_SERVICE} without {BIND_JOB_SERVICE}. Only the system may start the job.")
    if flavor == "github":
        found += [f"The github manifest does not declare {p}. The in-app update needs it."
                  for p in UPDATE_PERMISSIONS if p not in permissions]
        found += [f"The github manifest does not declare {name}. The in-app update needs it."
                  for name in UPDATE_CLASSES if name not in simple_names]
        if service_permissions is not None and JOB_SERVICE in service_permissions and service_permissions[JOB_SERVICE] != BIND_JOB_SERVICE:
            found.append(f"The github manifest declares {JOB_SERVICE} without {BIND_JOB_SERVICE}. Only the system may start the job.")
    elif flavor == "play":
        found += [f"The play manifest declares {p}. The Play flavor has no update code."
                  for p in UPDATE_PERMISSIONS if p in permissions]
        found += [f"The play manifest declares {name}. The Play flavor has no update code."
                  for name in UPDATE_CLASSES if name in simple_names]
        found += [f"The play manifest has an activity alias that targets {t}. The Play flavor has no update code."
                  for t in sorted(targets) if simple(t) in UPDATE_CLASSES or UPDATE_PACKAGE in t]
        found += [f"The play manifest declares {c}, a class of the update package. The Play flavor has no update code."
                  for c in sorted(classes) if UPDATE_PACKAGE in c and simple(c) not in UPDATE_CLASSES]
    else:
        found.append(f"Unknown flavor {flavor}.")
    return found


def check(root, variant="debug"):
    """Every problem in the manifests of both flavors. Raises ManifestError when one of them can't be read."""
    found = []
    for flavor in FLAVORS:
        path = manifest_path(root, flavor, variant)
        permissions, classes, targets = read(path)
        found += problems(flavor, permissions, classes, targets, read_service_permissions(path))
    return found


def main(argv=None):
    parser = argparse.ArgumentParser(description=(__doc__ or "").split("\n")[0])
    parser.add_argument("--root", default=str(ROOT), help="the project root (default: this repository)")
    parser.add_argument("--variant", default="debug", choices=("debug", "release"))
    args = parser.parse_args(argv)
    try:
        found = check(args.root, args.variant)
    except ManifestError as e:
        print(f"::error::{e}")
        return 1
    for line in found:
        print(f"::error::{line}")
    if not found:
        print(f"The {args.variant} manifests are right: github has the update pieces (install, daily job), play has none, both keep the FileProvider and the usage job.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
