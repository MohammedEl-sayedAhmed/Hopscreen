"""Offline tests for .github/scripts/release.py. Every key, password and file here is made up."""
import base64
import json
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


class BuiltVersionTests(unittest.TestCase):
    def built(self, name, code=1000199):
        root = Path(tempfile.mkdtemp())
        folder = root / "app/build/outputs/apk/github/release"
        folder.mkdir(parents=True)
        (folder / "output-metadata.json").write_text(
            json.dumps({"elements": [{"versionCode": code, "versionName": name}]}), encoding="utf-8")
        return root

    def test_accepts_the_version_that_was_asked_for(self):
        self.assertEqual(release.check_built("1.0.1", self.built("1.0.1")), 1000199)
        self.assertEqual(release.check_built("1.0.1-preview.3", self.built("1.0.1-preview.3", 1000103)), 1000103)

    def test_stops_when_the_apk_has_another_name(self):
        # what a commit without the preview support would build for a preview
        with self.assertRaises(release.ReleaseError) as e:
            release.check_built("1.0.1-preview.3", self.built("1.0.0", 1000099))
        self.assertIn("not 1.0.1-preview.3", str(e.exception))

    def test_stops_when_one_element_has_another_name_or_code(self):
        """Every element must say the version: a name that is merely among them is not enough."""
        for elements in ([{"versionCode": 1000103, "versionName": "1.0.1-preview.3"}, {"versionCode": 1000099, "versionName": "1.0.0"}],
                         [{"versionCode": 1000103, "versionName": "1.0.1-preview.3"}, {"versionCode": 1000104, "versionName": "1.0.1-preview.3"}]):
            root = Path(tempfile.mkdtemp())
            (root / "app/build/outputs/apk/github/release").mkdir(parents=True)
            (root / "app/build/outputs/apk/github/release/output-metadata.json").write_text(
                json.dumps({"elements": elements}), encoding="utf-8")
            with self.assertRaises(release.ReleaseError):
                release.check_built("1.0.1-preview.3", root)

    def test_stops_without_the_metadata(self):
        with self.assertRaises(release.ReleaseError):
            release.check_built("1.0.0", Path(tempfile.mkdtemp()))


def dexdump_excerpt(dirty, field=True):
    """A made-up piece of `dexdump -h` output in the real shape: the app's BuildConfig between other classes."""
    git_dirty = ("    #7              : (in Lio/github/mohammedelsayedahmed/hopscreen/BuildConfig;)\n"
                 "      name          : 'GIT_DIRTY'\n"
                 "      type          : 'Z'\n"
                 "      access        : 0x0019 (PUBLIC STATIC FINAL)\n"
                 f"      value         : {dirty}\n") if field else ""
    return ("Class #1927           -\n"
            "  Class descriptor  : 'Lio/github/mohammedelsayedahmed/hopscreen/BuildConfig;'\n"
            "  Static fields     -\n"
            "    #6              : (in Lio/github/mohammedelsayedahmed/hopscreen/BuildConfig;)\n"
            "      name          : 'GIT_BRANCH'\n"
            "      type          : 'Ljava/lang/String;'\n"
            "      access        : 0x0019 (PUBLIC STATIC FINAL)\n"
            '      value         : "main"\n'
            + git_dirty +
            "    #8              : (in Lio/github/mohammedelsayedahmed/hopscreen/BuildConfig;)\n"
            "      name          : 'GIT_SHA'\n"
            "      type          : 'Ljava/lang/String;'\n"
            "      access        : 0x0019 (PUBLIC STATIC FINAL)\n"
            '      value         : "0123456789"\n')


# a library's BuildConfig has a field of the same name; it must not count for the app
OTHER_LIBRARY = ("    #0              : (in Lcom/example/library/BuildConfig;)\n"
                 "      name          : 'GIT_DIRTY'\n"
                 "      type          : 'Z'\n"
                 "      access        : 0x0019 (PUBLIC STATIC FINAL)\n"
                 "      value         : true\n")


class CleanBuildTests(unittest.TestCase):
    """GH-94: an APK that CI built must not say it came from a dirty checkout."""

    def fake_dexdump(self, text):
        """A script that prints text as dexdump -h would, and a made-up APK file. Returns (apk, tool)."""
        folder = Path(tempfile.mkdtemp())
        (folder / "text.txt").write_text(text, encoding="utf-8")
        tool = folder / "dexdump"
        tool.write_text(f'#!/bin/sh\ncat "{folder}/text.txt"\n', encoding="utf-8")
        tool.chmod(0o755)
        apk = folder / "app.apk"
        apk.write_bytes(b"made-up apk")
        return apk, str(tool)

    def test_reads_true_false_and_a_missing_field(self):
        self.assertIs(release.git_dirty_in(dexdump_excerpt("true").splitlines()), True)
        self.assertIs(release.git_dirty_in(dexdump_excerpt("false").splitlines()), False)
        self.assertIsNone(release.git_dirty_in(dexdump_excerpt("true", field=False).splitlines()))
        self.assertIsNone(release.git_dirty_in([]))

    def test_ignores_the_field_of_another_class(self):
        self.assertIsNone(release.git_dirty_in(OTHER_LIBRARY.splitlines()))
        self.assertIs(release.git_dirty_in((OTHER_LIBRARY + dexdump_excerpt("false")).splitlines()), False)

    def test_accepts_a_clean_build(self):
        apk, tool = self.fake_dexdump(dexdump_excerpt("false"))
        release.check_clean(apk, tool)

    def test_stops_a_dirty_build_and_points_to_the_log(self):
        apk, tool = self.fake_dexdump(dexdump_excerpt("true"))
        with self.assertRaises(release.ReleaseError) as e:
            release.check_clean(apk, tool)
        self.assertIn("GIT_DIRTY is true", str(e.exception))

    def test_stops_when_the_field_is_missing(self):
        apk, tool = self.fake_dexdump(dexdump_excerpt("true", field=False))
        with self.assertRaises(release.ReleaseError) as e:
            release.check_clean(apk, tool)
        self.assertIn("no BuildConfig.GIT_DIRTY", str(e.exception))

    def test_stops_without_the_apk_or_the_tool(self):
        with self.assertRaises(release.ReleaseError):
            release.check_clean(Path(tempfile.mkdtemp()) / "missing.apk")
        apk, _ = self.fake_dexdump("")
        with self.assertRaises(release.ReleaseError):
            release.check_clean(apk, "/nonexistent/dexdump")

    def test_the_tools_need_an_absolute_android_home(self):
        """With ANDROID_HOME empty the tool path would be relative: a dexdump or apksigner file in the checkout
        could run. Both tools stop instead."""
        apk, _ = self.fake_dexdump("")
        for value in (None, "", "sdk"):
            env = {k: v for k, v in os.environ.items() if k != "ANDROID_HOME"}
            if value is not None:
                env["ANDROID_HOME"] = value
            with self.subTest(value=value), mock.patch.dict(os.environ, env, clear=True):
                with self.assertRaises(release.ReleaseError) as e:
                    release.check_clean(apk)
                self.assertIn("ANDROID_HOME", str(e.exception))
                with self.assertRaises(release.ReleaseError) as e:
                    release.apk_signers(apk)
                self.assertIn("ANDROID_HOME", str(e.exception))

    def test_the_tool_path_comes_from_android_home(self):
        with mock.patch.dict(os.environ, {"ANDROID_HOME": "/made/up/sdk"}):
            self.assertEqual(release.build_tool("dexdump"), "/made/up/sdk/build-tools/36.0.0/dexdump")

    def test_the_workflows_run_the_check(self):
        root = Path(__file__).resolve().parents[3] / ".github/workflows"
        android = (root / "android-ci.yml").read_text(encoding="utf-8")
        for apk in ("app/build/outputs/apk/github/debug/app-github-debug.apk",
                    "app/build/outputs/apk/play/debug/app-play-debug.apk"):
            self.assertIn(f"release.py check-clean {apk}", android)
        # in order: after the build, before the upload
        self.assertLess(android.index("assembleGithubDebug"), android.index("release.py check-clean"))
        self.assertLess(android.index("release.py check-clean"), android.index("actions/upload-artifact@"))

    def test_the_release_build_runs_the_check_in_its_own_step_between_build_and_cleanup(self):
        """The glob of the release APK also appears in the naming step, so the step is found by its name."""
        text = (Path(__file__).resolve().parents[3] / ".github/workflows/build-apk.yml").read_text(encoding="utf-8")
        steps = text.split("\n      - name: ")
        names = [s.split("\n", 1)[0] for s in steps[1:]]
        check = [s for s in steps[1:] if "release.py check-clean" in s]
        self.assertEqual(len(check), 1)
        self.assertIn('release.py check-clean "$1"', check[0])
        self.assertIn("app/build/outputs/apk/github/release/*.apk", check[0])
        at = lambda title: names.index(title)
        step = check[0].split("\n", 1)[0]
        self.assertLess(at("Run the unit tests and build the release APK"), at(step))
        self.assertLess(at(step), at("Delete the keystore and its properties"))
        self.assertEqual(text.count("release.py check-clean"), 1)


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
        with mock.patch.object(release, "run", side_effect=fake), \
                mock.patch.dict(os.environ, {"ANDROID_HOME": "/made/up/sdk"}):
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
    """The release, preview and build workflows keep the rules of the other workflows and of issues 20 and 86."""
    ROOT = Path(__file__).resolve().parents[3]
    SIGNING = ("release.yml", "preview.yml", "build-apk.yml")

    def text(self, name="release.yml"):
        return (self.ROOT / ".github/workflows" / name).read_text(encoding="utf-8")

    def jobs(self, name):
        import re
        return re.split(r"\n  (?=[\w-]+:\n    name:)", self.text(name).split("\njobs:\n", 1)[1])

    def test_pinned_and_least_privileged(self):
        import re
        counts = {"release.yml": 4, "preview.yml": 4, "build-apk.yml": 1}
        for name in self.SIGNING:
            with self.subTest(name):
                text = self.text(name)
                self.assertRegex(text, r"\npermissions: \{\}\n")
                for action, ref, rest in re.findall(r"uses: ([\w./-]+)@(\S+)(.*)", text):
                    self.assertRegex(ref, r"[0-9a-f]{40}", action)
                    self.assertRegex(rest, r"# v\d+\.\d+\.\d+", action)
                jobs = self.jobs(name)
                self.assertEqual(len(jobs), counts[name])
                for job in jobs:
                    self.assertRegex(job, r"\n    permissions:\n      [\w-]+: (?:read|write)")
                    if "\n    uses: " not in job:  # a calling job has no steps and no runner of its own
                        self.assertIn("step-security/harden-runner@", job)
                        self.assertRegex(job, r"\n    timeout-minutes: \d+")
                self.assertNotRegex(text, r"(?m)^\s*secrets: inherit")

    def test_the_release_workflow_writes_contents_in_one_job_only(self):
        jobs = self.jobs("release.yml")
        self.assertEqual(len([j for j in jobs if "contents: write" in j]), 1)
        self.assertEqual(len([j for j in jobs if "actions: write" in j]), 1)

    def test_the_preview_workflow_writes_contents_to_publish_and_to_prune_only(self):
        names = [j.split(":", 1)[0].strip() for j in self.jobs("preview.yml") if "contents: write" in j]
        self.assertEqual(names, ["publish", "prune"])

    def test_only_the_build_job_reads_the_signing_secrets(self):
        """One job holds the secrets: the build in build-apk.yml. The two callers only pass each one on."""
        import re
        build = self.jobs("build-apk.yml")[0]
        for name in release.SECRETS:
            self.assertEqual(self.text("build-apk.yml").count(f"secrets.{name}"), build.count(f"secrets.{name}"), name)
            self.assertGreaterEqual(build.count(f"secrets.{name}"), 1, name)
            for caller in ("release.yml", "preview.yml"):
                jobs = [j for j in self.jobs(caller) if f"secrets.{name}" in j]
                self.assertEqual(len(jobs), 1, (caller, name))
                self.assertIn("\n    uses: ./.github/workflows/build-apk.yml", jobs[0], (caller, name))
                self.assertEqual(jobs[0].count(f"secrets.{name}"), 1, (caller, name))
        # the callers name the secrets that they pass, and nothing else
        for caller in ("release.yml", "preview.yml"):
            passed = re.findall(r"\n    secrets:\n((?:      \w+: .*\n?)+)", self.text(caller))
            self.assertEqual(len(passed), 1, caller)
            self.assertEqual(sorted(re.findall(r"\n?\s+(\w+):", passed[0])), sorted(release.SECRETS))

    def test_a_failing_command_at_the_start_of_a_pipe_fails_the_step(self):
        """GitHub runs `bash -e {0}` with no pipefail unless a shell is named. `verify-apk | tee` once passed an
        APK with a bad signature. Every release workflow names bash, which GitHub runs with -eo pipefail."""
        for name in (*self.SIGNING, "release-checks.yml"):
            with self.subTest(name):
                self.assertRegex(self.text(name), r"\ndefaults:\n  run:\n    shell: bash\n")
                self.assertNotRegex(self.text(name), r"\n\s+shell: (?!bash\s)")

    def test_the_tag_starts_it_and_a_published_release_starts_pages(self):
        text = self.text()
        self.assertIn('tags: ["v*", "!v*-preview.*"]', text)
        self.assertIn("workflow_dispatch:", text)
        self.assertIn('gh workflow run pages.yml --ref main --repo "$GITHUB_REPOSITORY"', text)
        self.assertIn("workflow_dispatch:", self.text("pages.yml"))

    def test_the_release_workflow_ignores_preview_tags(self):
        """GitHub's tag filter: `*` does not match `/`, so v*-preview.* matches every preview tag."""
        import re
        pattern = re.compile(r"v[^/]*-preview\.[^/]*")
        for tag in ("v1.0.1-preview.1", "v1.0.1-preview.98", "v12.34.56-preview.7"):
            self.assertRegex(tag, pattern)
        for tag in ("v1.0.0", "v1.0.1", "v2.10.3"):
            self.assertNotRegex(tag, pattern)
        self.assertIn('"!v*-preview.*"', self.text())

    def test_the_preview_runs_daily_and_by_hand_and_is_never_the_latest(self):
        text = self.text("preview.yml")
        self.assertRegex(text, r"\n  schedule:\n    - cron: \"\d+ \d+ \* \* \*\"\n")
        self.assertIn("workflow_dispatch:", text)
        self.assertIn("--prerelease --latest=false", text)
        self.assertIn("--draft=false --prerelease --latest=false", text)
        self.assertNotIn("--latest\n", text)
        self.assertNotRegex(text, r"--latest(?!=false)")
        self.assertRegex(text, r"\nconcurrency:\n  group: preview\n")
        self.assertIn("preview: true", text)

    def test_a_preview_is_made_from_main_only(self):
        """plan and prune carry the guard; build and publish are skipped with plan, and publish needs build."""
        jobs = {j.split(":", 1)[0].strip(): j for j in self.jobs("preview.yml")}
        self.assertIn("if: github.ref == 'refs/heads/main'", jobs["plan"])
        self.assertIn("github.ref == 'refs/heads/main'", jobs["prune"])
        self.assertIn("needs: plan", jobs["build"])
        self.assertIn("needs.plan.outputs.build == 'true'", jobs["build"])
        self.assertIn("needs: [plan, build]", jobs["publish"])
        self.assertNotIn("always()", jobs["publish"])
        self.assertNotIn("!cancelled()", jobs["publish"])

    def test_the_signing_files_are_deleted_on_every_outcome(self):
        """The delete step runs after a failure too, and nothing else may decide whether it runs."""
        import re
        text = self.text("build-apk.yml")
        steps = re.findall(r"\n      - name: Delete the keystore and its properties\n((?:        [^\n]*\n)+)", text)
        self.assertEqual(len(steps), 1)
        conditions = re.findall(r"^        if: (.*)$", steps[0], re.M)
        self.assertEqual(conditions, ["always()"])
        self.assertIn('run: rm -f "$KEYSTORE" keystore.properties', steps[0])

    def test_the_signing_path_never_restores_or_saves_a_cache(self):
        """#194: a signed build resolves its dependencies fresh; only the unsigned dry run may restore a cache."""
        import re
        text = self.text("build-apk.yml")
        self.assertNotRegex(text, r"uses: actions/cache(/save)?@")
        self.assertIn("cache-provider: external", text)
        restores = re.findall(r"\n      - name: [^\n]*\n((?:        [^\n]*\n)*?)        uses: actions/cache/restore@", text)
        self.assertEqual(len(restores), text.count("actions/cache/restore@"))
        for step in restores:
            self.assertIn("if: ${{ !inputs.sign }}\n", step)
        for name in ("release.yml", "preview.yml", "pages.yml"):
            with self.subTest(name):
                other = self.text(name)
                self.assertNotIn("actions/cache", other)
                self.assertNotRegex(other, r"\n\s+cache(-provider)?: ")

    def test_the_android_setup_action_uses_no_cache(self):
        """#194: the signed build runs this action, and `cache: gradle` of setup-java would restore a cache in it."""
        text = (self.ROOT / ".github/actions/setup-android/action.yml").read_text(encoding="utf-8")
        self.assertIn("uses: actions/setup-java@", text)
        self.assertNotRegex(text, r"(?m)^\s*[\"']?cache[\w-]*[\"']?\s*:")
        self.assertNotIn("actions/cache", text)

    def test_each_saving_workflow_has_its_own_cache_key(self):
        """#194: with a shared key, the first job to save wins and the others miss part of their dependencies."""
        import re
        prefixes = {}
        for path in sorted((self.ROOT / ".github/workflows").glob("*.yml")):
            text = path.read_text(encoding="utf-8")
            if "uses: actions/cache/save@" not in text:
                continue
            with self.subTest(path.name):
                keys = re.findall(r"\n +key: (gradle-[\w-]+-)\$\{\{ runner\.os \}\}", text)
                fallbacks = re.findall(r"\n +restore-keys: (gradle-[\w-]+-)\$\{\{ runner\.os \}\}", text)
                self.assertEqual(len(keys), 1)
                self.assertEqual(fallbacks, keys)
                prefixes[path.name] = keys[0]
        self.assertEqual(set(prefixes), {"android-ci.yml", "codeql.yml", "dependency-review.yml"})
        self.assertEqual(len(set(prefixes.values())), len(prefixes), prefixes)

    def test_only_the_dry_run_builds_unsigned(self):
        """#194: an unsigned build may restore a cache, so a tag push and a preview must always sign."""
        import re
        for name, sign in (("release.yml", "${{ github.event_name == 'push' }}"), ("preview.yml", "true")):
            with self.subTest(name):
                calls = [j for j in self.jobs(name) if "uses: ./.github/workflows/build-apk.yml" in j]
                self.assertEqual(len(calls), 1)
                self.assertEqual(re.findall(r"\n      sign: (.*?)(?:  #.*)?\n", calls[0]), [sign])
        # the release workflow has two triggers: a tag push, which signs, and a run by hand, the dry run
        triggers = self.text("release.yml").split("\non:\n", 1)[1].split("\npermissions:", 1)[0]
        self.assertEqual(re.findall(r"(?m)^  (\w+):", triggers), ["push", "workflow_dispatch"])

    def test_only_a_run_on_main_saves_a_gradle_cache(self):
        """#194: setup-gradle caches nothing itself, and each save step runs on main only, under the key it restored."""
        import re
        for path in sorted((self.ROOT / ".github/workflows").glob("*.yml")):
            text = path.read_text(encoding="utf-8")
            with self.subTest(path.name):
                if "gradle/actions/" in text:
                    self.assertNotRegex(text, r"cache-provider: (?!external\n)")
                    self.assertEqual(text.count("gradle/actions/"), text.count("cache-provider: external"))
                self.assertNotRegex(text, r"uses: actions/cache@")
                saves = re.findall(r"\n( +)- name: [^\n]*\n((?:\1  [^\n]*\n)*?\1  uses: actions/cache/save@[^\n]*\n)", text)
                self.assertEqual(len(saves), text.count("uses: actions/cache/save@"))
                for step in saves:
                    self.assertIn("if: github.ref == 'refs/heads/main' && ", step[1])
                    self.assertNotIn("always()", step[1])
                if "actions/cache/save@" in text:
                    self.assertIn("key: ${{ steps.gradle-cache.outputs.cache-primary-key }}", text)

    def test_the_secrets_never_reach_a_command_line(self):
        for name in self.SIGNING:
            text = self.text(name)
            for line in text.splitlines():
                if "${{ secrets." in line:
                    self.assertRegex(line, r"^\s+HOPSCREEN_\w+: \$\{\{ secrets\.HOPSCREEN_\w+ \}\}$", name)
            self.assertNotRegex(text, r"run:.*\$\{\{ (?:github\.ref_name|inputs)")

    def test_no_expression_sits_inside_a_run_script(self):
        """Values reach a script through env:, never through a ${{ }} inside run:."""
        import re
        for name in self.SIGNING:
            with self.subTest(name):
                steps = re.findall(r"\n {8}run: (?:\|\n((?: {10}.*\n|\n)+)|(.*)\n)", self.text(name))
                self.assertTrue(steps)
                for block, single in steps:
                    self.assertNotIn("${{", block + single)


if __name__ == "__main__":
    unittest.main()
