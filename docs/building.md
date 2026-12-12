# Building Hopscreen

This page is for developers. To install the app, see the [README](../README.md#download).

## Build and test

Needs JDK 17 and the Android SDK.

```bash
./gradlew assembleGithubDebug
./gradlew testGithubDebugUnitTest testPlayDebugUnitTest
```

The first command builds a debug APK of the `github` flavor. The second command runs the unit tests of both flavors.

A debug build is signed with `app/debug.keystore`, which is in the repository. So every debug build, on any machine or in CI, has the same key. Releases and previews have a different key. Android does not install a release over a debug build: uninstall the debug build first.

## What CI runs

[Android CI](../.github/workflows/android-ci.yml) runs on every pull request and on every push to `main`:

```bash
./gradlew assembleGithubDebug assemblePlayDebug testGithubDebugUnitTest testPlayDebugUnitTest
./gradlew processGithubReleaseManifest processPlayReleaseManifest
```

The first command builds both flavors and runs their unit tests. The second command makes the release manifests of both flavors, and `.github/scripts/check_manifests.py` checks them. CI also checks that both APKs come from a clean checkout, and uploads the `github` debug APK.

[CodeQL](../.github/workflows/codeql.yml) builds `assembleGithubDebug` and `assemblePlayDebug` to scan the code.

A release or a preview ([build-apk.yml](../.github/workflows/build-apk.yml)) runs `testGithubDebugUnitTest` and `assembleGithubRelease`.

## Flavors

The app has two flavors with the same app ID:

- `github` updates itself from GitHub Releases. Releases and previews build this flavor.
- `play` has no update code, because Google Play updates the app. `assemblePlayDebug` builds it.

See [AgDR-0011](agdr/AgDR-0011-github-and-play-flavors.md).

## Version

The version is `appVersionName` in `app/build.gradle.kts`. The build computes `versionCode` from it. The scheme is in [AgDR-0006](agdr/AgDR-0006-version-scheme.md), updated by [AgDR-0009](agdr/AgDR-0009-preview-version-codes.md) for previews. A preview build takes its name from `-PpreviewVersion=X.Y.Z-preview.N`.

## Signing

Release builds are signed only when `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) is in the project root. It is gitignored. Without it, a release build comes out unsigned.

## Releases

To make a release, see [How to make a release](releasing.md).
