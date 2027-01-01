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
./gradlew assembleGithubDebug assemblePlayDebug testGithubDebugUnitTest testPlayDebugUnitTest compileGithubDebugAndroidTestKotlin
./gradlew processGithubReleaseManifest processPlayReleaseManifest
```

The first command builds both flavors, runs their unit tests, and compiles the check program of the car screen. The second command makes the release manifests of both flavors, and `.github/scripts/check_manifests.py` checks them. CI also checks that both APKs come from a clean checkout, and uploads the `github` debug APK.

[CodeQL](../.github/workflows/codeql.yml) builds `assembleGithubDebug` and `assemblePlayDebug` to scan the code.

[Car screen](../.github/workflows/car-screen.yml) runs on a pull request that changes the car screen. It builds `assembleGithubDebug` and `assembleGithubDebugAndroidTest`. See [Check the car screen](#check-the-car-screen).

A release or a preview ([build-apk.yml](../.github/workflows/build-apk.yml)) runs `testGithubDebugUnitTest` and `assembleGithubRelease`.

## Check the car screen

The check program in `app/src/androidTest/` runs inside the app on an Android emulator. It takes the place of the car and of Android Auto, opens each page, sends touches, and looks at the pictures that the car would get. See [AgDR-0030](agdr/AgDR-0030-car-screen-checks-at-github.md).

**At GitHub.** The check "Car screen" starts by itself on a pull request that changes the car screen. To start it by hand, open Actions, then "Car screen", then "Run workflow". The button is there when the workflow is on `main`. You can name some sections only, such as `pages,touch`.

The checks run in nine groups at the same time. The check "Car screen" is green only when all of them passed. A run with named sections uses one machine, and its group is called `chosen`.

| Group | Sections |
|---|---|
| `pages` | `pages`, `cover`, `encoder`, `language` and `touch`: the car window, Android Auto's video and the touches |
| `home` | `home`: our own start page, its way in and out of Android Auto, its music buttons, its clock, day and night |
| `song` | `song`: the song card, and that a song never reaches a log or a file |
| `bar` | `bar`: our bar beside Android Auto, and what each button does |
| `call` | `call`: a running call on the strip and on Home, its buttons and keys, and that a caller never reaches a log or a file |
| `callpictures` | `callpictures`: pictures of a call on each page, also with long names and numbers |
| `settings` | `settings`: the Settings page, its way in and out over the video, both choices, a double tap on its card, and the size and the look in Android Auto |
| `widget` | `widget`: the phone's widget on Home with made-up widgets of the check program, the page on the phone with Android's own question, and that a widget's drawing never reaches a log or a file |
| `rest` | Every other section. Today that is `rate`, the pictures per second |

The results are at the bottom of the run's page, one download for each group, such as `car-screen-pages`. GitHub keeps them for 14 days:

- `checks.log`: one line for each check, with PASS or FAIL. A line with WARN fails nothing, and it also stands as a warning on the run's page.
- `car-screen/all-1760x720.png` and the others: all pictures of one screen size on one sheet. The folders next to them have the pictures in full size.
- `logcat.txt` and `emulator.log`: for a crash, or an emulator that did not start.

**On your computer.** The emulator needs about 4 GB of free memory, a processor with virtual machines turned on, and the Android 16 image. The script stops when the device is not an emulator, because the checks change the clock and the language, and remove Hopscreen first. For another Android version, use its image in the first two commands, such as `system-images;android-29;default;x86_64`.

```bash
sdkmanager emulator platform-tools "system-images;android-36;default;x86_64"
avdmanager create avd --name car-screen --package "system-images;android-36;default;x86_64" --device pixel_6
emulator -avd car-screen -port 5554 -no-window -no-audio -no-snapshot -gpu swiftshader_indirect -memory 4096 &

./gradlew assembleGithubDebug assembleGithubDebugAndroidTest
.github/scripts/car_screen_checks.sh /tmp/car-screen              # all sections
.github/scripts/car_screen_checks.sh /tmp/car-screen pages,touch  # some of them
.github/scripts/car_screen_checks.sh /tmp/car-screen except:rate  # all but these
adb -s emulator-5554 emu kill
```

**A new section.** The comment at the top of `CarScreenChecks.kt` says how to add one. At GitHub, it runs in the group `rest` by itself.

## Flavors

The app has two flavors with the same app ID:

- `github` updates itself from GitHub Releases. Releases and previews build this flavor.
- `play` has no update code, because Google Play updates the app. `assemblePlayDebug` builds it.

See [AgDR-0011](agdr/AgDR-0011-github-and-play-flavors.md).

## Version

The version is `appVersionName` in `app/build.gradle.kts`. The build computes `versionCode` from it. The scheme is in [AgDR-0006](agdr/AgDR-0006-version-scheme.md), updated by [AgDR-0009](agdr/AgDR-0009-preview-version-codes.md) for previews. A preview build takes its name from `-PpreviewVersion=X.Y.Z-preview.N`.

## Usage counts key

The anonymous usage counts ([AgDR-0019](agdr/AgDR-0019-usage-counts-aptabase.md)) send only from a build that has an Aptabase key of the EU region (`A-EU-` and up to 64 letters or digits):

- A release build of the `github` flavor takes its key from `-PusageKeyGithub`. Releases and previews pass the repository variable `USAGE_KEY_GITHUB`. The `play` flavor would take `-PusageKeyPlay`, and v1.1.0 has no such key.
- A debug build never sends with that key. To test the counts, build with `-PusageTestKey=<key>`. That build sends `isDebug: true`, and Aptabase keeps those events apart.
- A build without a key, or with a key of another form, counts nothing, sends nothing, and shows no notice and no switch. A local build has none by default.

The key is public, as every Aptabase app key in an APK is. It is still never written into the repository.

## Signing

Release builds are signed only when `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) is in the project root. It is gitignored. Without it, a release build comes out unsigned.

## Releases

To make a release, see [How to make a release](releasing.md).
