"""Offline tests for .github/scripts/check_manifests.py. The manifests here are made up, in the shape of a merged manifest."""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import check_manifests  # noqa: E402

PKG = "io.github.example.app"
INSTALL = '<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />'
ACTIVITY = f'<activity android:name="{PKG}.update.InstallUpdateActivity" android:exported="false" />'
RECEIVER = f'<receiver android:name="{PKG}.update.UpdateInstallReceiver" android:exported="true" />'
PROVIDER = '<provider android:name="androidx.core.content.FileProvider" android:authorities="x" android:exported="false" />'
BOOT = '<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />'
JOB = f'<service android:name="{PKG}.update.UpdateJobService" android:exported="false" android:permission="android.permission.BIND_JOB_SERVICE" />'
JOB_OPEN = f'<service android:name="{PKG}.update.UpdateJobService" android:exported="true" />'
INSTALL_SDK23 = '<uses-permission-sdk-23 android:name="android.permission.REQUEST_INSTALL_PACKAGES" />'
INSTALL_SDK_M = '<uses-permission-sdk-m android:name="android.permission.REQUEST_INSTALL_PACKAGES" />'
MAIN = f'<activity android:name="{PKG}.MainActivity" android:exported="true" />'
USAGE_JOB = f'<service android:name="{PKG}.usage.UsageJobService" android:exported="false" android:permission="android.permission.BIND_JOB_SERVICE" />'
USAGE_JOB_OPEN = f'<service android:name="{PKG}.usage.UsageJobService" android:exported="false" />'


def manifest(*parts, comment="", usage=USAGE_JOB):
    """A merged manifest with [parts] and, unless [usage] is empty, the usage counts job that both flavors have."""
    return ('<?xml version="1.0" encoding="utf-8"?>\n<manifest xmlns:android="http://schemas.android.com/apk/res/android"'
            f' package="{PKG}">\n<uses-permission android:name="android.permission.INTERNET" />\n{comment}\n'
            f'<application>\n{"".join(parts)}{usage}\n</application>\n</manifest>\n')


def project(github, play, variant="debug"):
    """A made-up project root with one merged manifest for each flavor."""
    root = Path(tempfile.mkdtemp())
    for flavor, text in (("github", github), ("play", play)):
        path = check_manifests.manifest_path(root, flavor, variant)
        path.parent.mkdir(parents=True)
        path.write_text(text, encoding="utf-8")
    return root


GITHUB = manifest(INSTALL, BOOT, MAIN, ACTIVITY, RECEIVER, JOB, PROVIDER)
PLAY = manifest(MAIN, PROVIDER)


class RightManifests(unittest.TestCase):
    def test_passes_when_github_has_the_update_pieces_and_play_has_none(self):
        self.assertEqual(check_manifests.check(project(GITHUB, PLAY)), [])

    def test_the_path_is_the_one_gradle_writes(self):
        path = check_manifests.manifest_path("/r", "play", "debug")
        self.assertEqual(path.as_posix(),
                         "/r/app/build/intermediates/merged_manifests/playDebug/processPlayDebugManifest/AndroidManifest.xml")
        path = check_manifests.manifest_path("/r", "github", "release")
        self.assertEqual(path.as_posix(),
                         "/r/app/build/intermediates/merged_manifests/githubRelease/processGithubReleaseManifest/AndroidManifest.xml")

    def test_checks_the_release_variant_too(self):
        self.assertEqual(check_manifests.check(project(GITHUB, PLAY, "release"), "release"), [])

    def test_a_comment_that_names_a_class_does_not_count(self):
        comment = "<!-- InstallUpdateActivity, UpdateInstallReceiver and REQUEST_INSTALL_PACKAGES are in the github flavor -->"
        self.assertEqual(check_manifests.check(project(GITHUB, manifest(MAIN, PROVIDER, comment=comment))), [])


class PlayManifestFails(unittest.TestCase):
    def failing(self, play):
        return check_manifests.check(project(GITHUB, play))

    def test_fails_with_the_install_permission(self):
        found = self.failing(manifest(INSTALL, MAIN, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("play manifest declares android.permission.REQUEST_INSTALL_PACKAGES", found[0])

    def test_fails_with_the_install_permission_in_the_sdk_23_form(self):
        found = self.failing(manifest(INSTALL_SDK23, MAIN, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("play manifest declares android.permission.REQUEST_INSTALL_PACKAGES", found[0])

    def test_fails_with_the_install_permission_in_the_sdk_m_form(self):
        found = self.failing(manifest(INSTALL_SDK_M, MAIN, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("REQUEST_INSTALL_PACKAGES", found[0])

    def test_fails_with_an_alias_that_targets_the_install_activity(self):
        alias = f'<activity-alias android:name="{PKG}.Harmless" android:targetActivity="{PKG}.update.InstallUpdateActivity" />'
        found = self.failing(manifest(MAIN, alias, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("alias that targets", found[0])

    def test_fails_with_the_install_activity(self):
        found = self.failing(manifest(MAIN, ACTIVITY, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("InstallUpdateActivity", found[0])

    def test_fails_with_the_install_receiver(self):
        found = self.failing(manifest(MAIN, RECEIVER, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("UpdateInstallReceiver", found[0])

    def test_fails_with_any_other_class_of_the_update_package(self):
        other = f'<service android:name="{PKG}.update.DownloadService" />'
        found = self.failing(manifest(MAIN, other, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("DownloadService", found[0])

    def test_names_every_problem(self):
        self.assertEqual(len(self.failing(manifest(INSTALL, BOOT, MAIN, ACTIVITY, RECEIVER, JOB, PROVIDER))), 5)

    def test_fails_with_the_daily_job_service(self):
        found = self.failing(manifest(MAIN, JOB, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("UpdateJobService", found[0])

    def test_fails_with_the_boot_permission(self):
        found = self.failing(manifest(BOOT, MAIN, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("play manifest declares android.permission.RECEIVE_BOOT_COMPLETED", found[0])

    def test_fails_with_a_new_component_of_the_update_package(self):
        # A job, a receiver or a service added later to the update package is caught without a change to the script.
        for tag in ("service", "receiver", "activity", "provider"):
            other = f'<{tag} android:name="{PKG}.update.NextThing" />'
            found = self.failing(manifest(MAIN, other, PROVIDER))
            self.assertEqual(len(found), 1, tag)
            self.assertIn("NextThing", found[0])

    def test_fails_without_the_file_provider(self):
        found = self.failing(manifest(MAIN))
        self.assertEqual(len(found), 1)
        self.assertIn("FileProvider", found[0])


class GithubManifestFails(unittest.TestCase):
    def failing(self, github):
        return check_manifests.check(project(github, PLAY))

    def test_passes_when_github_declares_the_permission_in_the_sdk_23_form(self):
        self.assertEqual(self.failing(manifest(INSTALL_SDK23, BOOT, MAIN, ACTIVITY, RECEIVER, JOB, PROVIDER)), [])

    def test_fails_without_the_install_permission(self):
        found = self.failing(manifest(BOOT, MAIN, ACTIVITY, RECEIVER, JOB, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("REQUEST_INSTALL_PACKAGES", found[0])

    def test_fails_without_the_boot_permission(self):
        found = self.failing(manifest(INSTALL, MAIN, ACTIVITY, RECEIVER, JOB, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("RECEIVE_BOOT_COMPLETED", found[0])

    def test_fails_without_the_daily_job_service(self):
        found = self.failing(manifest(INSTALL, BOOT, MAIN, ACTIVITY, RECEIVER, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("UpdateJobService", found[0])

    def test_fails_when_the_daily_job_service_has_no_bind_permission(self):
        found = self.failing(manifest(INSTALL, BOOT, MAIN, ACTIVITY, RECEIVER, JOB_OPEN, PROVIDER))
        self.assertEqual(len(found), 1)
        self.assertIn("BIND_JOB_SERVICE", found[0])

    def test_fails_without_the_install_activity(self):
        self.assertIn("InstallUpdateActivity", self.failing(manifest(INSTALL, BOOT, MAIN, RECEIVER, JOB, PROVIDER))[0])

    def test_fails_without_the_install_receiver(self):
        self.assertIn("UpdateInstallReceiver", self.failing(manifest(INSTALL, BOOT, MAIN, ACTIVITY, JOB, PROVIDER))[0])

    def test_fails_without_the_file_provider(self):
        self.assertIn("FileProvider", self.failing(manifest(INSTALL, BOOT, MAIN, ACTIVITY, RECEIVER, JOB))[0])

    def test_fails_when_the_update_pieces_are_only_in_a_comment(self):
        comment = "<!-- REQUEST_INSTALL_PACKAGES RECEIVE_BOOT_COMPLETED InstallUpdateActivity UpdateInstallReceiver UpdateJobService -->"
        self.assertEqual(len(self.failing(manifest(MAIN, PROVIDER, comment=comment))), 5)


class UsageJobInBothFlavors(unittest.TestCase):
    def test_fails_when_the_github_manifest_has_no_usage_job(self):
        found = check_manifests.check(project(manifest(INSTALL, BOOT, MAIN, ACTIVITY, RECEIVER, JOB, PROVIDER, usage=""), PLAY))
        self.assertEqual(len(found), 1)
        self.assertIn("github", found[0])
        self.assertIn("UsageJobService", found[0])

    def test_fails_when_the_play_manifest_has_no_usage_job(self):
        found = check_manifests.check(project(GITHUB, manifest(MAIN, PROVIDER, usage="")))
        self.assertEqual(len(found), 1)
        self.assertIn("play", found[0])
        self.assertIn("UsageJobService", found[0])

    def test_fails_when_the_usage_job_has_no_bind_permission(self):
        found = check_manifests.check(project(GITHUB, manifest(MAIN, PROVIDER, usage=USAGE_JOB_OPEN)))
        self.assertEqual(len(found), 1)
        self.assertIn("BIND_JOB_SERVICE", found[0])

    def test_the_usage_job_needs_no_boot_permission_in_play(self):
        self.assertEqual(check_manifests.check(project(GITHUB, PLAY)), [])
        found = check_manifests.check(project(GITHUB, manifest(BOOT, MAIN, PROVIDER)))
        self.assertEqual(len(found), 1)
        self.assertIn("RECEIVE_BOOT_COMPLETED", found[0])

    def test_a_comment_that_names_the_usage_job_does_not_count(self):
        found = check_manifests.check(project(GITHUB, manifest(MAIN, PROVIDER, usage="", comment="<!-- UsageJobService -->")))
        self.assertEqual(len(found), 1)


class CommandLine(unittest.TestCase):
    def run_main(self, root, *args):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = check_manifests.main(["--root", str(root), *args])
        return code, out.getvalue()

    def test_exit_0_when_right(self):
        code, out = self.run_main(project(GITHUB, PLAY))
        self.assertEqual(code, 0)
        self.assertNotIn("::error::", out)

    def test_exit_1_and_an_error_line_when_play_has_the_permission(self):
        code, out = self.run_main(project(GITHUB, manifest(INSTALL, MAIN, PROVIDER)))
        self.assertEqual(code, 1)
        self.assertIn("::error::The play manifest declares android.permission.REQUEST_INSTALL_PACKAGES", out)

    def test_exit_1_when_a_manifest_is_missing(self):
        code, out = self.run_main(Path(tempfile.mkdtemp()))
        self.assertEqual(code, 1)
        self.assertIn("is missing or is not a manifest", out)

    def test_exit_1_when_a_manifest_is_not_xml(self):
        code, out = self.run_main(project("not xml", PLAY))
        self.assertEqual(code, 1)
        self.assertIn("::error::", out)


if __name__ == "__main__":
    unittest.main()
