"""Offline tests for .github/scripts/release.py. Every key, password and file here is made up."""
import base64
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import release  # noqa: E402

NOTES = "Short summary.\n\n## What's new\n\n- One thing.\n\n## Fixes\n\n- One fix.\n"
SECRETS = {"HOPSCREEN_KEYSTORE_BASE64": base64.b64encode(b"made-up keystore bytes").decode(),
           "HOPSCREEN_KEYSTORE_PASSWORD": "made-up-pw", "HOPSCREEN_KEY_ALIAS": "hopscreen",
           "HOPSCREEN_KEY_PASSWORD": "made\\up pw"}


def java_unescape(raw):
    """What Java's Properties.load gives for the value part of a line: backslash escapes, \\uXXXX included."""
    out, i = [], 0
    while i < len(raw):
        if raw[i] != "\\":
            out.append(raw[i])
            i += 1
        elif raw[i + 1] == "u":
            out.append(chr(int(raw[i + 2:i + 6], 16)))
            i += 6
        else:
            out.append(raw[i + 1])
            i += 2
    return "".join(out).encode("utf-16", "surrogatepass").decode("utf-16")


def make_repo(version="1.0.0", notes=NOTES, files=()):
    """A git repository in a new temporary folder with a build file, the notes and the given extra files."""
    root = Path(tempfile.mkdtemp())
    (root / "app").mkdir()
    (root / "app/build.gradle.kts").write_text(f'val appVersionName = "{version}"\n', encoding="utf-8")
    (root / "app/debug.keystore").write_bytes(b"debug")
    if notes is not None:
        (root / "docs/releases").mkdir(parents=True)
        (root / f"docs/releases/v{version}.md").write_text(notes, encoding="utf-8")
    for name in files:
        (root / name).parent.mkdir(parents=True, exist_ok=True)
        (root / name).write_bytes(b"x")
    subprocess.run(["git", "init", "-q"], cwd=root, check=True)
    subprocess.run(["git", "add", "."], cwd=root, check=True)
    return root


class VersionTests(unittest.TestCase):
    def test_reads_the_version(self):
        self.assertEqual(release.read_version(make_repo("1.2.3")), "1.2.3")

    def test_rejects_a_name_the_scheme_rejects(self):
        for bad in ("1.0", "1.0.0-beta", "v1.0.0", "1.100.0", "1.0.100", "01.0.0"):
            with self.subTest(bad=bad), self.assertRaises(release.ReleaseError):
                release.read_version(make_repo(bad))

    def test_the_tag_must_be_v_plus_the_version(self):
        root = make_repo("1.0.0")
        self.assertEqual(release.check("v1.0.0", root=root), "1.0.0")
        for tag in ("1.0.0", "v1.0.1", "v1.0.0-rc1", "v2.0.0"):
            with self.subTest(tag=tag), self.assertRaises(release.ReleaseError) as e:
                release.check(tag, root=root)
            self.assertIn("does not match", str(e.exception))

    def test_a_dry_run_needs_no_tag(self):
        self.assertEqual(release.check(None, root=make_repo()), "1.0.0")

    def test_the_commit_must_be_on_main(self):
        root = make_repo()
        with self.assertRaises(release.ReleaseError) as e:
            release.check("v1.0.0", require_main=True, root=root)
        self.assertIn("not on main", str(e.exception))


class NotesTests(unittest.TestCase):
    def test_missing_notes_stop_the_release(self):
        with self.assertRaises(release.ReleaseError) as e:
            release.check("v1.0.0", root=make_repo(notes=None))
        self.assertIn("docs/releases/v1.0.0.md is missing", str(e.exception))

    def test_bad_shapes(self):
        cases = {
            "no summary": "## What's new\n\n- a\n\n## Fixes\n\n- b\n",
            "no fixes": "S.\n\n## What's new\n\n- a\n",
            "wrong order": "S.\n\n## Fixes\n\n- b\n\n## What's new\n\n- a\n",
            "empty section": "S.\n\n## What's new\n\n## Fixes\n\n- b\n",
            "own download section": "S.\n\n## Download\n\nx\n\n## What's new\n\n- a\n\n## Fixes\n\n- b\n",
        }
        for name, text in cases.items():
            with self.subTest(name), self.assertRaises(release.ReleaseError):
                release.parse_notes(text)

    def test_the_published_notes_follow_the_shape(self):
        body = release.build_notes("1.0.0", make_repo("1.0.0"))
        order = [body.index(h) for h in ("Short summary.", "## Download", "## What's new", "## Fixes")]
        self.assertEqual(order, sorted(order))
        self.assertIn("**Hopscreen-1.0.0.apk**", body)
        self.assertIn("Install unknown apps", body)
        self.assertIn("Uninstall it first", body)
        self.assertIn("SHA256SUMS.txt", body)

    def test_only_the_first_signed_release_asks_for_the_uninstall(self):
        body = release.build_notes("1.1.0", make_repo("1.1.0"))
        self.assertNotIn("Uninstall", body)
        self.assertIn("**Hopscreen-1.1.0.apk**", body)


class KeystoreGuardTests(unittest.TestCase):
    def test_finds_every_kind_of_key_file(self):
        for name in ("release.p12", "app/release.keystore", "key.jks", "a/b/key.pfx", "keystore.properties",
                     "app/keystore.properties", "x.BKS", "RELEASE.P12"):
            with self.subTest(name), self.assertRaises(release.ReleaseError):
                release.guard(make_repo(files=[name]))

    def test_allows_the_debug_keystore_and_other_files(self):
        release.guard(make_repo(files=["app/src/keystore.md", "notes.txt"]))  # app/debug.keystore is tracked too

    def test_check_stops_on_a_tracked_keystore(self):
        with self.assertRaises(release.ReleaseError):
            release.check("v1.0.0", root=make_repo(files=["release.p12"]))

    def test_guard_checks_every_notes_file(self):
        root = make_repo()
        (root / "docs/releases/v0.9.0.md").write_text("only a summary\n", encoding="utf-8")
        with self.assertRaises(release.ReleaseError):
            release.guard(root)
        (root / "docs/releases/v0.9.0.md").unlink()
        (root / "docs/releases/notes.md").write_text(NOTES, encoding="utf-8")
        with self.assertRaises(release.ReleaseError):
            release.guard(root)

    def test_the_repository_itself_is_clean(self):
        release.guard()


class SigningTests(unittest.TestCase):
    def test_a_missing_secret_names_itself_and_not_the_others(self):
        for name in release.SECRETS:
            env = {k: v for k, v in SECRETS.items() if k != name}
            with self.subTest(name), self.assertRaises(release.ReleaseError) as e:
                release.write_signing("k.p12", "k.properties", env)
            self.assertIn(name, str(e.exception))
            for other in release.SECRETS:
                if other != name:
                    self.assertNotIn(other, str(e.exception))

    def test_a_blank_secret_counts_as_missing(self):
        with self.assertRaises(release.ReleaseError):
            release.write_signing("k.p12", "k.properties", {**SECRETS, "HOPSCREEN_KEY_ALIAS": "  "})

    def test_writes_the_files_for_the_owner_only(self):
        folder = Path(tempfile.mkdtemp())
        release.write_signing(folder / "k.p12", folder / "keystore.properties", SECRETS)
        self.assertEqual((folder / "k.p12").read_bytes(), b"made-up keystore bytes")
        self.assertEqual((folder / "k.p12").stat().st_mode & 0o777, 0o600)
        self.assertEqual((folder / "keystore.properties").stat().st_mode & 0o777, 0o600)
        rows = dict(r.split("=", 1) for r in (folder / "keystore.properties").read_text().splitlines())
        self.assertEqual(set(rows), {"storeFile", "storePassword", "keyAlias", "keyPassword"})
        self.assertEqual(rows["storeFile"], str((folder / "k.p12").resolve()))
        self.assertEqual(rows["keyPassword"], "made\\\\up pw")  # the backslash is doubled for a .properties file

    def test_a_key_that_is_not_base64_stops_without_echoing_it(self):
        with self.assertRaises(release.ReleaseError) as e:
            release.write_signing("k.p12", "k.properties", {**SECRETS, "HOPSCREEN_KEYSTORE_BASE64": "not base64!!"})
        self.assertNotIn("not base64!!", str(e.exception))

    def test_a_password_with_a_line_break_is_refused(self):
        folder = Path(tempfile.mkdtemp())
        with self.assertRaises(release.ReleaseError):
            release.write_signing(folder / "k", folder / "p", {**SECRETS, "HOPSCREEN_KEY_PASSWORD": "a\nb"})

    def test_non_ascii_secrets_survive_the_latin_1_properties_file(self):
        """Gradle reads keystore.properties as ISO-8859-1, so the file must be plain ASCII with \\uXXXX escapes."""
        for value in ("p\u00e4ssw\u00f6rd", "\u0645\u0631\u062d\u0628\u0627", "a\U0001F512b", "x\\u00e4y", " lead", "tab\there"):
            with self.subTest(value=value):
                escaped = release.properties_value(value)
                self.assertTrue(escaped.isascii())
                self.assertEqual(java_unescape(escaped), value)
        folder = Path(tempfile.mkdtemp())
        release.write_signing(folder / "k", folder / "p", {**SECRETS, "HOPSCREEN_KEY_PASSWORD": "p\u00e4ssw\u00f6rd"})
        raw = (folder / "p").read_bytes()
        self.assertTrue(raw.isascii())
        self.assertIn(b"keyPassword=p\\u00e4ssw\\u00f6rd\n", raw)

    def test_a_leading_space_is_kept(self):
        self.assertEqual(release.properties_value(" a"), "\\ a")

    def test_check_key_needs_only_the_password_and_the_alias(self):
        env = {"HOPSCREEN_KEYSTORE_PASSWORD": "pw", "HOPSCREEN_KEY_ALIAS": "hopscreen"}
        with mock.patch.object(release, "run", return_value=(0, "SHA256: " + ":".join(["AB"] * 32))):
            self.assertEqual(release.check_key("k.p12", env), "ab" * 32)
        with mock.patch.object(release, "run", return_value=(1, "keytool error")):
            with self.assertRaises(release.ReleaseError):
                release.check_key("k.p12", env)


class VerifyApkTests(unittest.TestCase):
    ENV = {"HOPSCREEN_KEYSTORE_PASSWORD": "pw", "HOPSCREEN_KEY_ALIAS": "hopscreen"}
    RELEASE, DEBUG = "11" * 32, "22" * 32

    def verify(self, signer):
        def fake(cmd, env=None):
            if cmd[0].endswith("apksigner"):
                return 0, f"Signer #1 certificate SHA-256 digest: {signer}\n"
            digest = self.DEBUG if "androiddebugkey" in cmd else self.RELEASE
            return 0, f"Certificate fingerprints:\n\t SHA256: {digest}\n"
        with mock.patch.object(release, "run", side_effect=fake):
            return release.verify_apk("a.apk", "k.p12", self.ENV)

    def test_the_release_key_passes(self):
        self.assertEqual(self.verify(self.RELEASE), self.RELEASE)

    def test_the_debug_key_fails(self):
        with self.assertRaises(release.ReleaseError) as e:
            self.verify(self.DEBUG)
        self.assertIn("debug key", str(e.exception))

    def test_another_key_fails(self):
        with self.assertRaises(release.ReleaseError):
            self.verify("33" * 32)

    def test_fingerprint_reads_both_tools(self):
        self.assertEqual(release.fingerprint("SHA256: AA:BB"), None)
        self.assertEqual(release.fingerprint("SHA-256 digest: " + "ab" * 32), "ab" * 32)


class WorkflowTests(unittest.TestCase):
    """The release workflow keeps the rules of the other workflows and of issue 20."""
    ROOT = Path(__file__).resolve().parents[3]

    def text(self, name="release.yml"):
        return (self.ROOT / ".github/workflows" / name).read_text(encoding="utf-8")

    def test_pinned_and_least_privileged(self):
        import re
        text = self.text()
        self.assertRegex(text, r"\npermissions: \{\}\n")
        for action, ref, rest in re.findall(r"uses: ([\w./-]+)@(\S+)(.*)", text):
            self.assertRegex(ref, r"[0-9a-f]{40}", action)
            self.assertRegex(rest, r"# v\d+\.\d+\.\d+", action)
        jobs = re.split(r"\n  (?=[\w-]+:\n    name:)", text.split("\njobs:\n", 1)[1])
        self.assertEqual(len(jobs), 4)
        for job in jobs:
            self.assertRegex(job, r"\n    permissions:\n      [\w-]+: (?:read|write)")
            self.assertIn("step-security/harden-runner@", job)
        # only the build job reads the secrets, and only the publish job may write contents
        for name in release.SECRETS:
            self.assertEqual(len([j for j in jobs if f"secrets.{name}" in j]), 1, name)
        self.assertEqual(len([j for j in jobs if "contents: write" in j]), 1)
        self.assertEqual(len([j for j in jobs if "actions: write" in j]), 1)

    def test_a_failing_command_at_the_start_of_a_pipe_fails_the_step(self):
        """GitHub runs `bash -e {0}` with no pipefail unless a shell is named. `verify-apk | tee` once passed an
        APK with a bad signature. Every release workflow names bash, which GitHub runs with -eo pipefail."""
        import re
        for name in ("release.yml", "release-checks.yml"):
            with self.subTest(name):
                self.assertRegex(self.text(name), r"\ndefaults:\n  run:\n    shell: bash\n")
                self.assertNotRegex(self.text(name), r"\n\s+shell: (?!bash\s)")

    def test_the_tag_starts_it_and_a_published_release_starts_pages(self):
        text = self.text()
        self.assertIn('tags: ["v*"]', text)
        self.assertIn("workflow_dispatch:", text)
        self.assertIn('gh workflow run pages.yml --ref main --repo "$GITHUB_REPOSITORY"', text)
        self.assertIn("workflow_dispatch:", self.text("pages.yml"))

    def test_the_secrets_never_reach_a_command_line(self):
        import re
        for line in self.text().splitlines():
            if "${{ secrets." in line:
                self.assertRegex(line, r"^\s+HOPSCREEN_\w+: \$\{\{ secrets\.HOPSCREEN_\w+ \}\}$")
        self.assertNotRegex(self.text(), r"run:.*\$\{\{ (?:github\.ref_name|inputs)")


if __name__ == "__main__":
    unittest.main()
