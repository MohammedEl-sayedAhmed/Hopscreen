"""Checks the merged manifests of the two build flavors (AgDR-0011).

The GitHub flavor updates itself, so its manifest must declare the update pieces: the permission to install an
APK, the screenless install activity and the download receiver. The Play flavor has no update code, so its
manifest must declare none of them, and no component of the update package. Both flavors keep the FileProvider,
because "Send logs" uses it.

  python3 .github/scripts/check_manifests.py [--root DIR] [--variant debug|release]

It reads the merged manifest that the Android Gradle plugin writes for each flavor:
app/build/intermediates/merged_manifests/<flavor><Variant>/process<Flavor><Variant>Manifest/AndroidManifest.xml.
Run it after `./gradlew processGithubDebugManifest processPlayDebugManifest`. It parses the XML, so a comment that
names a class does not count. Errors print as "::error::" lines, so GitHub shows them on the run.
Exit status: 0 when both manifests are right, 1 when not.
"""
import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANDROID = "{http://schemas.android.com/apk/res/android}name"
INSTALL_PERMISSION = "android.permission.REQUEST_INSTALL_PACKAGES"
UPDATE_CLASSES = ("InstallUpdateActivity", "UpdateInstallReceiver")  # simple names of the update components
UPDATE_PACKAGE = ".update."  # every class of the update feature lives in a package that ends with "update"
FILE_PROVIDER = "androidx.core.content.FileProvider"
FLAVORS = ("github", "play")


class ManifestError(Exception):
    """A manifest that is missing or not XML."""


def manifest_path(root, flavor, variant):
    """Where the Android Gradle plugin writes the merged manifest of one flavor and variant."""
    folder = f"{flavor}{variant.capitalize()}"
    return Path(root) / "app/build/intermediates/merged_manifests" / folder / f"process{flavor.capitalize()}{variant.capitalize()}Manifest" / "AndroidManifest.xml"


def read(path):
    """The permissions and the component class names that a manifest declares, as two sets."""
    try:
        tree = ET.parse(path)
    except (OSError, ET.ParseError) as e:
        raise ManifestError(f"{path} is missing or is not a manifest ({e}). Run the processManifest task first.")
    permissions = {e.get(ANDROID) for e in tree.iter("uses-permission") if e.get(ANDROID)}
    classes = {e.get(ANDROID) for tag in ("activity", "activity-alias", "service", "receiver", "provider")
               for e in tree.iter(tag) if e.get(ANDROID)}
    return permissions, classes


def simple(name):
    return name.rsplit(".", 1)[-1]


def problems(flavor, permissions, classes):
    """What is wrong in the manifest of one flavor: a list of sentences, empty when it is right."""
    found = []
    simple_names = {simple(c) for c in classes}
    if FILE_PROVIDER not in classes:
        found.append(f"The {flavor} manifest has no {FILE_PROVIDER}. \"Send logs\" needs it.")
    if flavor == "github":
        if INSTALL_PERMISSION not in permissions:
            found.append(f"The github manifest does not declare {INSTALL_PERMISSION}. The in-app update needs it.")
        found += [f"The github manifest does not declare {name}. The in-app update needs it."
                  for name in UPDATE_CLASSES if name not in simple_names]
    elif flavor == "play":
        if INSTALL_PERMISSION in permissions:
            found.append(f"The play manifest declares {INSTALL_PERMISSION}. The Play flavor has no update code.")
        found += [f"The play manifest declares {name}. The Play flavor has no update code."
                  for name in UPDATE_CLASSES if name in simple_names]
        found += [f"The play manifest declares {c}, a class of the update package. The Play flavor has no update code."
                  for c in sorted(classes) if UPDATE_PACKAGE in c and simple(c) not in UPDATE_CLASSES]
    else:
        found.append(f"Unknown flavor {flavor}.")
    return found


def check(root, variant="debug"):
    """Every problem in the manifests of both flavors. Raises ManifestError when one of them can't be read."""
    found = []
    for flavor in FLAVORS:
        permissions, classes = read(manifest_path(root, flavor, variant))
        found += problems(flavor, permissions, classes)
    return found


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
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
        print(f"The {args.variant} manifests are right: github has the update pieces, play has none, both keep the FileProvider.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
