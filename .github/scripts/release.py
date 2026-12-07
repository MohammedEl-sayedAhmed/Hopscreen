"""Helpers for .github/workflows/release.yml and release-checks.yml (docs/releasing.md).

  check [--tag vX.Y.Z] [--require-main]   the version, the tag, the notes file and the tracked keystores
  notes --out FILE                        the release notes, from docs/releases/vX.Y.Z.md
  guard                                   no keystore is tracked, and every notes file has the right shape
  write-signing --keystore F --properties F   write the signing files from the secrets (environment variables)
  check-key --keystore F                  the key opens with the secrets' password and alias
  verify-apk APK --keystore F             the APK is signed with the release key, not the debug key
  check-built --version V                 the APK that Gradle built says it is version V (stable or preview)
  check-clean APK                         the APK was built from a clean checkout: BuildConfig.GIT_DIRTY is false

Secrets arrive only through environment variables, are never printed, and the files written from them stay on the
runner. Errors print as "::error::" lines, so GitHub shows them on the run. Exit status: 0 when fine, 1 when not.
"""
import argparse
import base64
import binascii
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GRADLE = "app/build.gradle.kts"
NOTES_DIR = "docs/releases"
DEBUG_KEYSTORE = "app/debug.keystore"
DEBUG_ALIAS = "androiddebugkey"
FIRST_SIGNED = "1.0.0"  # the first release signed with the release key: it needs the one uninstall (README, Setup)
SECRETS = ("HOPSCREEN_KEYSTORE_BASE64", "HOPSCREEN_KEYSTORE_PASSWORD", "HOPSCREEN_KEY_ALIAS", "HOPSCREEN_KEY_PASSWORD")
# the rules of AgDR-0006 for a stable version: MAJOR.MINOR.PATCH, MINOR and PATCH below 100
# (previews and the version code: AgDR-0009, .github/scripts/preview_plan.py)
VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)")  # ASCII digits, as in Kotlin
# a keystore file or the properties file that points to one; the committed debug keystore is the one exception
KEY_FILE = re.compile(r"(?i)(?:^|/)(?:keystore\.properties|[^/]*\.(?:keystore|jks|p12|pfx|pkcs12|bks))$")
SECTIONS = ("What's new", "Fixes")
BUILD_CONFIG = "Lio/github/mohammedelsayedahmed/hopscreen/BuildConfig;"  # the class descriptor of the app's BuildConfig
BUILT = "app/build/outputs/apk/github/release/output-metadata.json"  # written by the Android Gradle plugin next to the APK of the github flavor (AgDR-0011)


class ReleaseError(Exception):
    """A problem the owner can fix; its text goes to the run as an error."""


def apk_name(version):
    return f"Hopscreen-{version}.apk"


def read_version(root=ROOT):
    """appVersionName from app/build.gradle.kts, checked against the version scheme."""
    text = (Path(root) / GRADLE).read_text(encoding="utf-8")
    found = re.findall(r'(?m)^val appVersionName = "([^"]*)"\s*$', text)
    if len(found) != 1:
        raise ReleaseError(f"{GRADLE} must have exactly one line `val appVersionName = \"X.Y.Z\"`.")
    if not VERSION.fullmatch(found[0]):
        raise ReleaseError(f"appVersionName '{found[0]}' is not MAJOR.MINOR.PATCH with MINOR and PATCH below 100 "
                           "(docs/agdr/AgDR-0006-version-scheme.md).")
    return found[0]


def git(*args, root=ROOT):
    return subprocess.run(["git", *args], cwd=root, capture_output=True, text=True, encoding="utf-8",
                          errors="replace", check=True).stdout


def tracked_keystores(root=ROOT):
    """The tracked files that look like a keystore or its properties, except the debug keystore."""
    try:
        files = git("ls-files", "-z", root=root).split("\0")
    except (subprocess.CalledProcessError, OSError) as e:
        raise ReleaseError(f"The tracked files can't be listed: {e}")
    return [f for f in files if f and f != DEBUG_KEYSTORE and KEY_FILE.search(f)]


def parse_notes(text):
    """(summary, {heading: body}) of a notes file: a summary, then `## What's new`, then `## Fixes`."""
    parts = re.split(r"(?m)^## +(.*?) *$", text)
    summary, heads, bodies = parts[0].strip(), parts[1::2], [p.strip() for p in parts[2::2]]
    if tuple(heads) != SECTIONS:
        raise ReleaseError("The notes need the sections " + " and ".join(f"'## {s}'" for s in SECTIONS)
                           + f" after the summary, in that order. Found: {heads or 'none'}. The release adds the "
                           "Download section itself.")
    if not summary:
        raise ReleaseError("The notes start with a short summary before the first section. It is empty.")
    empty = [h for h, b in zip(heads, bodies) if not b]
    if empty:
        raise ReleaseError(f"The notes section(s) {empty} are empty. Write 'None in this release.' when there is nothing.")
    return summary, dict(zip(heads, bodies))


def notes_path(version, root=ROOT):
    return Path(root) / NOTES_DIR / f"v{version}.md"


def read_notes(version, root=ROOT):
    path = notes_path(version, root)
    if not path.is_file():
        raise ReleaseError(f"{NOTES_DIR}/v{version}.md is missing. Write the release notes first (docs/releasing.md).")
    try:
        return parse_notes(path.read_text(encoding="utf-8"))
    except ReleaseError as e:
        raise ReleaseError(f"{NOTES_DIR}/v{version}.md: {e}")


def build_notes(version, root=ROOT):
    """The published notes: the summary, the Download section, What's new and Fixes."""
    summary, sections = read_notes(version, root)
    steps = [f"Download **{apk_name(version)}** below.",
             'Open it on your phone. If Android asks, allow "Install unknown apps" for the app you opened it from, '
             "then tap Install."]
    if version == FIRST_SIGNED:
        steps.append("Have an earlier test build of Hopscreen? Uninstall it first. This release is signed with a "
                     "different key than test builds, so Android refuses to install it over them. Later updates "
                     "install normally.")
    download = "\n".join(f"{i}. {s}" for i, s in enumerate(steps, 1))
    download += "\n\nTo check the file, compare its SHA-256 with the line in `SHA256SUMS.txt`."
    body = "\n\n".join([summary, f"## Download\n\n{download}"]
                       + [f"## {name}\n\n{sections[name]}" for name in SECTIONS])
    return body + "\n"


def output(name, value):
    """Set a step output when running in GitHub Actions."""
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as f:
            f.write(f"{name}={value}\n")


def check(tag=None, require_main=False, root=ROOT):
    """The version, the tag, the notes and the tracked keystores; returns the version."""
    version = read_version(root)
    if tag is not None and tag != f"v{version}":
        raise ReleaseError(f"The tag {tag} does not match appVersionName {version} in {GRADLE} (the tag must be "
                           f"v{version}). Delete the tag, fix whichever is wrong and tag again.")
    if require_main:
        try:
            git("rev-parse", "--verify", "--quiet", "refs/remotes/origin/main", root=root)
            git("merge-base", "--is-ancestor", "HEAD", "refs/remotes/origin/main", root=root)
        except (subprocess.CalledProcessError, OSError):
            raise ReleaseError("The tagged commit is not on main. Release from a commit that is on main.")
    read_notes(version, root)
    found = tracked_keystores(root)
    if found:
        raise ReleaseError(f"A keystore is tracked by git: {', '.join(found)}. Remove it from the repository.")
    output("version", version)
    output("apk", apk_name(version))
    return version


def guard(root=ROOT):
    """What every pull request must keep true: no tracked keystore, and notes files of the right shape."""
    found = tracked_keystores(root)
    if found:
        raise ReleaseError(f"A keystore or keystore.properties is tracked by git: {', '.join(found)}. Only "
                           f"{DEBUG_KEYSTORE} may be. Remove it, and treat the key as leaked.")
    folder = Path(root) / NOTES_DIR
    for path in sorted(folder.glob("*.md")) if folder.is_dir() else []:
        if not re.fullmatch(r"v\d+\.\d+\.\d+\.md", path.name):
            raise ReleaseError(f"{NOTES_DIR}/{path.name}: notes files are named vX.Y.Z.md.")
        try:
            parse_notes(path.read_text(encoding="utf-8"))
        except ReleaseError as e:
            raise ReleaseError(f"{NOTES_DIR}/{path.name}: {e}")


def properties_value(text):
    """A value for a Java .properties file. Gradle reads the file with Properties.load(InputStream), which decodes
    ISO-8859-1, so every character outside printable ASCII becomes a \\uXXXX escape (a pair for a character above
    U+FFFF). Backslashes are doubled and a leading space is kept."""
    if re.search(r"[\r\n]", text):
        raise ReleaseError("A secret holds a line break, which the signing properties can't carry.")
    out = []
    for char in text:
        code = ord(char)
        if char == "\\":
            out.append("\\\\")
        elif 32 <= code < 127 or char == "\t":
            out.append(char)
        elif code > 0xFFFF:
            code -= 0x10000
            out.append(f"\\u{0xD800 + (code >> 10):04x}\\u{0xDC00 + (code & 0x3FF):04x}")
        else:
            out.append(f"\\u{code:04x}")
    value = "".join(out)
    return "\\" + value if value[:1] in " \t" else value


def private_file(path, data):
    """Write data to path, readable by the owner only."""
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "wb") as f:
        f.write(data)


def secrets_from(env, names=SECRETS):
    missing = [name for name in names if not (env.get(name) or "").strip()]
    if missing:
        raise ReleaseError("The repository secrets " + ", ".join(missing) + " are not set, so the release can't be "
                           "signed. Add them under Settings, Secrets and variables, Actions "
                           "(docs/releasing.md, 'One-time setup').")
    return {name: env[name] for name in names}


def write_signing(keystore, properties, env=None):
    """Write the keystore and keystore.properties from the secrets. Prints no value."""
    secret = secrets_from(os.environ if env is None else env)
    try:
        blob = base64.b64decode("".join(secret["HOPSCREEN_KEYSTORE_BASE64"].split()), validate=True)
    except binascii.Error:
        raise ReleaseError("HOPSCREEN_KEYSTORE_BASE64 is not base64 on one line. Make it with `base64 -w0`.")
    if not blob:
        raise ReleaseError("HOPSCREEN_KEYSTORE_BASE64 decodes to an empty file.")
    private_file(keystore, blob)
    lines = {"storeFile": str(Path(keystore).resolve()),
             "storePassword": secret["HOPSCREEN_KEYSTORE_PASSWORD"],
             "keyAlias": secret["HOPSCREEN_KEY_ALIAS"],
             "keyPassword": secret["HOPSCREEN_KEY_PASSWORD"]}
    private_file(properties, "".join(f"{k}={properties_value(v)}\n" for k, v in lines.items()).encode("ascii"))


def fingerprint(text):
    """The first SHA-256 value (64 hex digits, with or without colons) that follows a SHA-256 label."""
    for match in re.finditer(r"SHA-?256(?: digest)?:\s*((?:[0-9A-Fa-f]{2}:?){32})", text):
        return match.group(1).replace(":", "").lower()
    return None


def run(cmd, env=None):
    try:
        done = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace", env=env)
    except OSError as e:
        raise ReleaseError(f"{cmd[0]} can't be run: {e}")
    return done.returncode, done.stdout + done.stderr


def keytool_digest(keystore, alias, password_env):
    """SHA-256 of the certificate under alias. The password reaches keytool through the environment."""
    code, out = run(["keytool", "-J-Duser.language=en", "-list", "-v", "-keystore", str(keystore), "-alias", alias,
                     "-storepass:env", password_env])
    return fingerprint(out) if code == 0 else None


def check_key(keystore, env=None):
    """The key opens with the password and alias of the secrets; returns its public fingerprint."""
    env = dict(os.environ if env is None else env)
    secrets_from(env, ("HOPSCREEN_KEYSTORE_PASSWORD", "HOPSCREEN_KEY_ALIAS"))
    digest = keytool_digest(keystore, env["HOPSCREEN_KEY_ALIAS"], "HOPSCREEN_KEYSTORE_PASSWORD")
    if not digest:
        raise ReleaseError("The keystore does not open with HOPSCREEN_KEYSTORE_PASSWORD, or it has no key under "
                           "HOPSCREEN_KEY_ALIAS. Check the secrets against the keystore.")
    return digest


def build_tool(name):
    """The path of a tool of the Android build-tools 36.0.0. ANDROID_HOME must be set to an absolute path: with an
    empty one the path would be relative, and a file of that name in the checkout could run instead."""
    home = os.environ.get("ANDROID_HOME", "")
    if not home or not os.path.isabs(home):
        raise ReleaseError(f"ANDROID_HOME is not set to an absolute path, so {name} can't be found.")
    return os.path.join(home, "build-tools", "36.0.0", name)


def apk_signers(apk, apksigner=None):
    """The SHA-256 of the APK's signer, after apksigner checked the signature."""
    tool = apksigner or build_tool("apksigner")
    code, out = run([tool, "verify", "--print-certs", str(apk)])
    if code != 0:
        raise ReleaseError("apksigner rejects the APK's signature.")
    digest = fingerprint(out)
    if not digest:
        raise ReleaseError("apksigner printed no signer certificate for the APK.")
    return digest


def debug_store_pass(root=ROOT):
    """The debug keystore's password, from the signing config in app/build.gradle.kts. It is public: the debug
    key is committed on purpose."""
    text = (Path(root) / GRADLE).read_text(encoding="utf-8")
    found = re.search(r'getByName\("debug"\)\s*\{[^}]*?storePassword = "([^"]+)"', text)
    if not found:
        raise ReleaseError(f"The debug signing config is not found in {GRADLE}.")
    return found.group(1)


def verify_apk(apk, keystore, env=None):
    """The APK is signed with the key in keystore and not with the debug key; returns the fingerprint."""
    env = dict(os.environ if env is None else env)
    signer = apk_signers(apk)
    key = check_key(keystore, env)
    code, out = run(["keytool", "-J-Duser.language=en", "-list", "-v", "-keystore", str(ROOT / DEBUG_KEYSTORE),
                     "-alias", DEBUG_ALIAS, "-storepass", debug_store_pass()])
    debug = fingerprint(out) if code == 0 else None
    if signer == debug:
        raise ReleaseError("The APK is signed with the debug key. The release key was not used.")
    if signer != key:
        raise ReleaseError("The APK is not signed with the key in the keystore.")
    return signer


def check_built(version, root=ROOT):
    """The APK that Gradle built carries the version name it was asked for. A commit that ignores the preview
    property would build the stable name, and this stops the run before such a file is published."""
    path = Path(root) / BUILT
    try:
        elements = json.loads(path.read_text(encoding="utf-8"))["elements"]
        names = {str(e["versionName"]) for e in elements}
        codes = {int(e["versionCode"]) for e in elements}
    except (OSError, ValueError, KeyError, TypeError):
        raise ReleaseError(f"{BUILT} is missing or has no version. Gradle did not build the release APK.")
    if names != {version} or len(codes) != 1:
        raise ReleaseError(f"The built APK says version {', '.join(sorted(names))} (code {', '.join(map(str, sorted(codes)))}), "
                           f"not {version}.")
    return codes.pop()


def git_dirty_in(lines):
    """The value of BuildConfig.GIT_DIRTY in the text that `dexdump -h` prints: True or False, or None when the
    field is not there. The text has one block per field, in this shape:

        #7              : (in Lio/github/mohammedelsayedahmed/hopscreen/BuildConfig;)
          name          : 'GIT_DIRTY'
          type          : 'Z'
          access        : 0x0019 (PUBLIC STATIC FINAL)
          value         : true
    """
    in_field = name = False
    for line in lines:
        text = line.strip()
        if text.startswith("#") and "(in " in text:
            in_field = text.endswith(f"(in {BUILD_CONFIG})")
            name = False
        elif in_field and text.startswith("name") and text.endswith(": 'GIT_DIRTY'"):
            name = True
        elif in_field and name and text.startswith("value") and ":" in text:
            return {"true": True, "false": False}.get(text.split(":", 1)[1].strip())
    return None


def dexdump_lines(apk, dexdump=None):
    """The lines of `dexdump -h APK`, read as the tool prints them. The text of a large APK is millions of lines,
    so the caller can stop early."""
    tool = dexdump or build_tool("dexdump")
    try:
        proc = subprocess.Popen([tool, "-h", str(apk)], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                text=True, encoding="utf-8", errors="replace")
    except OSError as e:
        raise ReleaseError(f"dexdump can't be run: {e}")
    try:
        yield from proc.stdout
    finally:
        proc.stdout.close()
        proc.kill()
        proc.wait()


def check_clean(apk, dexdump=None):
    """The APK was built from a clean checkout. Gradle writes `git status --porcelain` into BuildConfig.GIT_DIRTY
    at configuration time, and a file that a build step makes (a compiler session file, say) turns a clean CI
    build into one that says "dirty" (GH-94). The Gradle log of the build lists the paths."""
    if not Path(apk).is_file():
        raise ReleaseError(f"{apk} is missing. Gradle did not build the APK.")
    dirty = git_dirty_in(dexdump_lines(apk, dexdump))
    if dirty is None:
        raise ReleaseError(f"{apk} has no BuildConfig.GIT_DIRTY, so its build state can't be checked.")
    if dirty:
        raise ReleaseError(f"{apk} says it was built from a dirty checkout (BuildConfig.GIT_DIRTY is true). A CI "
                           "build starts from a clean checkout, so a build step made a file that git does not "
                           "ignore. The Gradle log above lists the paths under 'GIT_DIRTY is true'. Ignore them "
                           "in .gitignore.")


def main(argv=None):
    ap = argparse.ArgumentParser(description=(__doc__ or "").split("\n", 1)[0])
    sub = ap.add_subparsers(dest="command", required=True)
    p = sub.add_parser("check")
    p.add_argument("--tag")
    p.add_argument("--require-main", action="store_true")
    sub.add_parser("notes").add_argument("--out", required=True, type=Path)
    sub.add_parser("guard")
    p = sub.add_parser("write-signing")
    p.add_argument("--keystore", required=True, type=Path)
    p.add_argument("--properties", required=True, type=Path)
    sub.add_parser("check-key").add_argument("--keystore", required=True, type=Path)
    p = sub.add_parser("verify-apk")
    p.add_argument("apk", type=Path)
    p.add_argument("--keystore", required=True, type=Path)
    sub.add_parser("check-built").add_argument("--version", required=True)
    sub.add_parser("check-clean").add_argument("apk", type=Path)
    args = ap.parse_args(argv)
    try:
        if args.command == "check":
            print(f"version {check(args.tag, args.require_main)}")
        elif args.command == "notes":
            args.out.write_text(build_notes(read_version()), encoding="utf-8")
        elif args.command == "guard":
            guard()
            print("No keystore is tracked, and the notes files are well formed.")
        elif args.command == "write-signing":
            write_signing(args.keystore, args.properties)
            print("Signing files written.")
        elif args.command == "check-key":
            print(f"The key opens. Its certificate SHA-256 is {check_key(args.keystore)}.")
        elif args.command == "verify-apk":
            print(f"The APK is signed with the release key. Its certificate SHA-256 is "
                  f"{verify_apk(args.apk, args.keystore)}.")
        elif args.command == "check-built":
            print(f"The built APK is version {args.version}, versionCode {check_built(args.version)}.")
        elif args.command == "check-clean":
            check_clean(args.apk)
            print("The APK was built from a clean checkout (GIT_DIRTY is false).")
    except ReleaseError as e:
        print(f"::error::{e}".replace("\r", " ").replace("\n", " "))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
