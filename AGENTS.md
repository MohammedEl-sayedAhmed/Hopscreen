# AGENTS.md

Operating notes for coding agents in this repo. Keep this file to stable facts: commands, layout, conventions, and traps.

## What this is

Hopscreen is a Kotlin Android app. Its app ID is `io.github.mohammedelsayedahmed.hopscreen`. The Kotlin package has the same name. It runs an Android Auto session on the phone and shows it on a car screen that supports only CarbitLink (EasyConnection) or QDLink. Toward the car, the app plays the phone side of CarbitLink or QDLink, over a USB cable or Wi-Fi Direct. Toward Android Auto, it acts as a head unit on `127.0.0.1:5277`.

## Tech stack

- Kotlin 2.4.21, JVM target 17, Android min SDK 29, target SDK 36 (compile SDK 37.1). The Android Gradle Plugin compiles Kotlin itself; the Compose compiler plugin sets the Kotlin version. Keep Kotlin below 2.4.30 until CodeQL supports newer versions, or the Kotlin scan fails.
- Jetpack Compose with Material 3, AndroidX Preference
- Gradle 9.9.3 wrapper, Android Gradle Plugin 9.5.3. The root `build.gradle.kts` raises a few build-tool packages to patched versions (constraints on the build and lint classpaths). Remove a line there when the plugin brings that version itself.
- JUnit 4 and Mockito for unit tests. The car screen has a check program for an emulator, with no test library (AgDR-0030).

## Commands

Needs JDK 17 and the Android SDK (platform 37.1, build-tools 36.0.0). The sdkmanager package is `platforms;android-37.1`.

```bash
# build both flavors, run their unit tests, compile the car screen checks (the same command as CI)
./gradlew assembleGithubDebug assemblePlayDebug testGithubDebugUnitTest testPlayDebugUnitTest compileGithubDebugAndroidTestKotlin

# check the merged manifests of both flavors (run it after the build above)
python3 .github/scripts/check_manifests.py

# unit tests of one flavor
./gradlew testGithubDebugUnitTest

# check the car screen on a running emulator, never on a phone (docs/building.md)
./gradlew assembleGithubDebug assembleGithubDebugAndroidTest
.github/scripts/car_screen_checks.sh /tmp/car-screen

# install on a connected phone
./gradlew installGithubDebug
```

The app has two flavors, `github` and `play`, with the same app ID (AgDR-0011). `github` has the in-app update from GitHub Releases. `play` has no update code at all. A release or a preview builds `github` only.

The debug APK of the `github` flavor lands in `app/build/outputs/apk/github/debug/app-github-debug.apk`. A cold build takes about 7 minutes.

The version lives only in `appVersionName` in `app/build.gradle.kts`. `versionCode` is MAJOR * 1,000,000 + MINOR * 10,000 + PATCH * 100 + N, computed by the build: N is 99 for a release and 1 to 98 for a nightly preview (AgDR-0009, which updates AgDR-0006). Keep MINOR and PATCH below 100.

## Project layout

```text
app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/
  MainActivity.kt          launcher
  CableAttachActivity.kt   USB-attach entry; starts the car session, shows over the lock screen only after a refusal
  aa/                      Android Auto client: TLS, framing, protobuf, video decode, audio, mic
  link/                    car session, transports (ADB over AOA, QDLink, Wi-Fi sockets), PXC and mirror channels
  wireless/                Wi-Fi Direct discovery and the hello on TCP 10930
  video/                   virtual display, car-screen presentations, H.264 encoder
  carui/                   our own car pages in Compose, behind the switch "New car screen" (docs/car-screen.md, AgDR-0029, AgDR-0031, AgDR-0034, AgDR-0036)
  prayer/                  prayer times from the sun's position, calculated on the phone, no Android code (AgDR-0032)
  drive/                   speed and trip from the phone's GPS for the car's Home page; nothing of it reaches a log (AgDR-0033)
  service/                 foreground service that holds the link
  voice/                   the car's voice button: answers ACTION_VOICE_COMMAND in a car session, off by default (AgDR-0023)
  settings/  ui/           preferences and Compose screens
  diagnostics/             log file, developer tools
  usage/                   anonymous usage counts (AgDR-0019): event tables, checked(), usage.json, sender, job 3602 (notice: ui/UsageNotice.kt)
app/src/main/assets/aa/    Android Auto head-unit certificate and key (see PROVENANCE.md)
app/src/github/            only the github flavor: self-update from GitHub Releases (update/, the Updates screen, its manifest entries, strings and settings)
app/src/play/              only the play flavor: AppUpdates, a seam that does nothing
app/src/test/kotlin/       unit tests of both flavors
app/src/testGithub/kotlin/ unit tests of the update code
app/src/androidTest/       check program of the car screen; runs on an emulator at GitHub (car-screen.yml)
docs/protocol.md           protocol reference: CarbitLink over USB and Wi-Fi Direct, QDLink over USB
docs/car-screen.md         build sheet of our own car pages: units, colours, sizes, states, and what is built
tools/fake_car/            laptop tool that plays a QDLink car over USB, to test the car link on a phone with no car (docs/fake-car.md)
```

## Conventions

- Kotlin is statically typed with null safety. Keep new code free of `!!` where a safe call works.
- No lint or format check runs in CI. Follow the style of the file you edit.
- No coverage tool is set up. Add a unit test for each protocol or parsing change.
- Commit messages are short imperative sentences.
- Commits, PR titles and PR descriptions carry no tool-attribution lines, such as a co-author trailer for an assistant or a "Generated with" note. The Footprints check fails a PR that has one.
- Each PR runs Android CI (build and unit tests), CodeQL, dependency review, a gitleaks secret scan and the Footprints check. A PR that changes the car screen also runs Car screen, which is not required. Pin every action in `.github/` to a full commit SHA, with the version in a comment.
- The code uses no DI framework and no ViewModel. Shared state lives in objects such as `ConnectionStateHolder`.

## Traps

- **Update code goes in `src/github`, never in `src/main`.** The shared code calls only the members of `AppUpdates`: `src/github` has the real object and `src/play` has one with the same name that does nothing. A new update class, string or manifest entry in `src/main` would reach the Play build. `.github/scripts/check_manifests.py` fails CI when the play manifest has an update piece.
- **Make every foreground start of the link service (`startForegroundService`) through `LinkServiceStarter`.** Android 12 and later can refuse the start while no app screen is in front, and a direct call then crashes the app (#145). A stop request uses `startService` and stays outside it. The starter makes a refused start again when an app screen is in front or the phone is unlocked. A unit test fails on a direct call.
- **Roles are easy to mix up.** Toward the car, the phone is the USB accessory and the head unit is the USB host. Toward Android Auto, the app is the head unit.
- **The wire formats were reverse-engineered.** Byte layouts, delays, and retry counts in `link/` and `aa/` come from captures of real head units. Do not "clean up" a timing or a byte value without a capture that shows the change is safe.
- **Unit tests cannot replace a car.** A change to `link/`, `aa/`, `video/`, or `wireless/` needs a test on a real head unit before release.
- **`docs/protocol.md` describes the code at one commit.** Trust the code over the doc, and fix the doc in the same PR as a protocol change. Many code comments cite notes files that are not in the repo (#46).
- **The debug keystore is committed on purpose** (`app/debug.keystore`). Never commit a release keystore or `keystore.properties`.
- **The head-unit key in `assets/aa/` is public.** It is the aasdk key. Do not treat it as a project secret, and do not replace it without reading `PROVENANCE.md`. `.gitleaksignore` lists it by fingerprint, so a changed key fails the secret scan.
- **Logs can hold car details.** Never commit logcat dumps, `.pcap` files, or session logs. `.gitignore` already blocks the common names.
