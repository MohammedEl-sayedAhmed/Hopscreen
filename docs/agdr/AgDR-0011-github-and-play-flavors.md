# Two build flavors: github and play

**Ticket**: #17
**Date**: 2026-12-06
**Status**: accepted (PR for #17). A later ticket, #21, adds Play signing and the Android App Bundle for the `play` flavor. This PR does neither.

## Context

- Hopscreen is published on GitHub Releases. The app checks that page, downloads the new APK and starts the system installer (`update/`, #6, #87).
- The owner plans to publish the app on Google Play too (#21). Google Play updates the app itself. Google Play policy does not allow an app from Play to update itself by any other way, and it limits the use of `REQUEST_INSTALL_PACKAGES`.
- So the Play build must have no update code at all: no permission, no install activity, no download receiver, no update check, and no update screen.
- The app already has one build with a single APK. Both builds must keep the same application ID, `versionName` and `versionCode` (AgDR-0006, AgDR-0009).
- "Send logs" uses the `FileProvider` (`DiagnosticLogger`). The `FileProvider` must stay in both builds.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **Two product flavors with source sets** (`src/github`, `src/play`) | The Play build holds no update class, no permission and no update string. The compiler and the manifest merger do the work. One module. A test can check the merged manifest. | A flavor changes every Gradle task name and every APK path, so CI and release scripts change. Shared code needs a seam. |
| One build and a `BuildConfig` flag (`if (BuildConfig.UPDATES)`) | No change to task names or paths. | The update classes, the permission and the strings still ship in the Play build. A flag cannot remove a manifest entry. A reviewer at Google sees the permission. |
| One build, and remove the manifest entries with `tools:node="remove"` in a build type | Small change. | The update code stays in the Play APK as dead code. Code that nothing calls, but that a scanner still finds. |
| A separate Gradle module for the update feature | Clear boundary. | Two modules, a dependency in one direction, and a module for 464 lines. The UI and the settings still need a seam. More build time. |

## Decision

Use two product flavors with source sets.

- **Flavors.** One flavor dimension, `distribution`, with `github` and `play`. Both use the application ID `io.github.mohammedelsayedahmed.hopscreen`. `versionName` and `versionCode` do not change, and the `previewVersion` property works as before.
- **`src/github`.** It holds the update package (`UpdateChecker`, `UpdateChannel`, `ReleaseVersion`, `InstallDecision`, `InstallUpdateActivity`, `UpdateInstallReceiver`), the Updates screen, the update settings, the update strings (English and Arabic), and a manifest with `REQUEST_INSTALL_PACKAGES`, the install activity and the download receiver. It also has its own `file_paths.xml` with the `updates` folder of the downloaded APK.
- **`src/play`.** It holds one file, `update/AppUpdates.kt`: an object whose members do nothing.
- **The seam.** `src/github` and `src/play` each define an object `AppUpdates` with the same name, package and members: `checkIfDue`, `SettingsRow`, `AdvancedRow` and `UpdatesScreen`. The shared code calls only these. No interface is needed, because each build compiles exactly one of the two objects. `src/main` has no update class.
- **Navigation in `src/main`.** `Screen.UPDATES`, the `onUpdates` callback of `AdvancedScreen` and the back target in `AppState.kt` stay in `src/main`. They are plain values, not update code. An enum value cannot differ by flavor, and a screen that the seam opens on its own would not take part in the system Back path of `MainActivity`. In the Play flavor nothing opens `Screen.UPDATES`, and `AppUpdates.UpdatesScreen` goes straight back if it opens anyway.
- **`src/main`.** `file_paths.xml` has only the `reports` folder (the log zip). The `FileProvider` stays in the main manifest. The text of the Advanced row says "Picture and sound". The GitHub flavor replaces it with "Picture, sound and updates".
- **Tests.** The update tests move to `src/testGithub`. The other tests stay in `src/test` and run for both flavors. The source-reading tests (`NoPublicCopyTest`, `TapLoggingCoverageTest`) also read `src/github` and `src/play`.
- **Manifest check.** `.github/scripts/check_manifests.py` reads the merged manifest of each flavor, for the debug and the release variant. It fails when the play manifest declares `REQUEST_INSTALL_PACKAGES` (in `uses-permission`, `uses-permission-sdk-23` or `uses-permission-sdk-m`), `InstallUpdateActivity`, `UpdateInstallReceiver` or any other class of the update package, or has an activity alias that targets one of them. It also fails when the github manifest lacks one of the three, and when either manifest lacks the `FileProvider`. It parses the XML, so a comment that names a class does not count. `test_check_manifests.py` tests it with made-up manifests.

## Consequences

- **Android CI** builds and tests both flavors (`assembleGithubDebug assemblePlayDebug testGithubDebugUnitTest testPlayDebugUnitTest`), processes the release manifests of both flavors (`processGithubReleaseManifest processPlayReleaseManifest`, no release build), runs the manifest check for the debug and the release variant, and uploads the GitHub debug APK as `app-github-debug`.
- **CodeQL** builds both flavors, so it scans the update code and the seam.
- **Release and preview** build the `github` flavor only: `testGithubDebugUnitTest assembleGithubRelease`. The APK is in `app/build/outputs/apk/github/release/`. `release.py` reads `output-metadata.json` from the same folder. The release is the same file as before, apart from the folder.
- **`preview_plan.py`** needs no change. Its `BUILD_FILES` already cover `.github/` and `app/build.gradle.kts`, where the task names and the flavors live. A commit from before this change differs from `main` in those files, so a preview does not build it.
- **Local commands change.** `installDebug` and `testDebugUnitTest` no longer exist. `assembleDebug` still exists and now builds both flavors. Use `installGithubDebug`, `testGithubDebugUnitTest` and `assembleGithubDebug` to work on one flavor.
- **Both debug APKs share one application ID and one debug key.** One replaces the other on a phone. They also share the app's stored settings.
- **Cost.** Each flavor compiles the shared code once, so a full CI build is longer than before. The new code is one small seam. A new update feature must go in `src/github`. A new class, string or manifest entry for updates in `src/main` would reach the Play build, and the manifest check catches the manifest part.
- **Not in this PR.** The Play signing, the Android App Bundle, the Play listing and the Play release (#21), and the daily background update check (#36). The `play` flavor builds an APK only, for CI and for tests.

## Artifacts

- Issue #17
- `app/build.gradle.kts`
- `app/src/github/`, `app/src/play/`, `app/src/testGithub/`
- `.github/scripts/check_manifests.py` and `.github/scripts/tests/test_check_manifests.py`
- `.github/workflows/android-ci.yml`, `codeql.yml`, `build-apk.yml`
- `.github/scripts/release.py`
