# Dependabot policy: groups, Kotlin limit and compileSdk limit

**Ticket**: #10
**Date**: 2026-12-08
**Status**: accepted (PR for #10). It carries out the Dependabot plan of AgDR-0001.
**Later change**: #109 raised compileSdk to 37 and ended the compileSdk limit. See "Change from #109". #144 raised compileSdk to API 37.1. See "Change from #144".

## Context

- AgDR-0001 plans a Dependabot config under #10. The config must keep Kotlin below 2.4.30 until CodeQL supports newer versions.
- The build has no version catalog. Versions sit in `app/build.gradle.kts` (libraries) and `build.gradle.kts` (plugins). The build declares Kotlin only through the plugin id `org.jetbrains.kotlin.plugin.compose`. `kotlin-stdlib` comes in through other packages. AGP 9 compiles Kotlin itself, so there is no separate Kotlin Gradle plugin line.
- The owner reviews every pull request by hand and a Dependabot pull request needs a GitHub "Approve" review before it can merge. One pull request per package would be too many to review.
- The Compose BOM, core-ktx and activity-compose were at 2024.06.00, 1.13.1 and 1.9.0. Updating them under #10 showed a second limit. Compose 1.12 (BOM 2026.08.00 and later) and core 1.19 need `compileSdk` 37. The app compiles against 36. Checked in the `aar-metadata.properties` of each release. The newest versions that work with compileSdk 36 are BOM 2026.06.01 (Compose 1.11.4, Material 3 1.4.0), core-ktx 1.18.0 and activity-compose 1.13.0.

## Options Considered

| Question | Options | Chosen |
|----------|---------|--------|
| Grouping | (a) one pull request per package; (b) one group for everything; (c) one group for `androidx.*`, one group for other minor and patch updates, and each major update alone | (c): Jetpack and Compose move together, so their pull request tests them together. A major update (a new AGP, for example) is the risky one, so it stays alone |
| Kotlin limit | (a) ignore `>=2.4.30` for `org.jetbrains.kotlin:*` and `org.jetbrains.kotlin.*`; (b) ignore only the two ids that the build uses today; (c) pin Kotlin and ignore all Kotlin updates | (a): it covers a Kotlin artifact that a later change adds, and it still lets patch versions below 2.4.30 through. `org.jetbrains.kotlinx` is a different package family and is not matched |
| compileSdk limit | (a) ignore the versions that need compileSdk 37; (b) let Dependabot open them and let CI fail; (c) raise compileSdk to 37 now | (a): a pull request that cannot build only costs review time. (c) is a separate change that moves the compile target and needs its own check |
| Open-PR limit | default 5; 3 for Gradle and 2 for the actions | 3 and 2: with groups this is at most about 3 Gradle pull requests (androidx, minor and patch, one major) and 1 for the actions |
| Schedule | weekly on Monday | weekly: the ticket asks for it |

## Decision

- `.github/dependabot.yml` has two entries, `gradle` and `github-actions`, both weekly on Monday, with the commit prefix `chore(deps)`.
- Gradle groups: `androidx` (pattern `androidx.*`, all update types) and `gradle-minor-patch` (pattern `*`, minor and patch only). A major update that is not in `androidx` gets its own pull request. The actions have one group.
- Ignore `org.jetbrains.kotlin:*` and `org.jetbrains.kotlin.*` at `>=2.4.30`.
- The `github-actions` entry scans `/` and `/.github/actions/*`, so the composite action that pins `actions/setup-java` is covered too. A plain `directory: /` scans the workflows only.
- Ignore `androidx.compose:compose-bom` at `>=2026.08.00`, and `androidx.core:core` and `androidx.core:core-ktx` at `>=1.19.0`, until compileSdk is 37.
- Use BOM 2026.06.01, core-ktx 1.18.0 and activity-compose 1.13.0 in this PR.
- `androidx.compose.material:material-icons-core` becomes an explicit dependency. Material 3 1.4.0 no longer brings it along, and the screens use its icons (all of them are in the core set).

## Consequences

- The owner can expect about two or three Dependabot pull requests a week at most. Each runs the normal CI and the dependency review.
- When CodeQL supports Kotlin 2.4.30 or later, remove the two Kotlin ignore rules in the same pull request that moves Kotlin (#108 tracks that).
- When compileSdk goes to 37, remove the three compileSdk ignore rules in the same pull request (#109). Other `androidx` releases can also need compileSdk 37. Dependabot then opens a pull request that fails CI, and the fix is the same.
- A Gradle wrapper update can bring a newer Kotlin into `buildSrc`, because `kotlin-dsl` takes its Kotlin from Gradle. The required CodeQL check on that pull request shows it. Such a pull request waits for #108.
- The Dependabot version rules have a cost: a rule that nobody removes holds an update back for good. Each rule names the condition that ends it, in the config comments and here.

## Change from #115 (2026-12-08)

Dependabot pull request #111 raised the build-classpath constraints in `build.gradle.kts` above their first patched versions. The owner kept the newer versions and chose two rules:

- Dependabot may raise the build-classpath constraints (the `buildscript` list and the `androidLintTool` list) through the `gradle-minor-patch` group. The floor of each constraint is the first patched version of its advisory, which the comment on each line names. Remove a line when AGP brings the first patched version or later by itself, not when it brings the pinned version. This replaces the removal rule in AgDR-0003.
- Dependabot pull request bodies are exempt from the Glossary and ticket-link rules. Dependabot writes the body and can rewrite it at each update, so an edit can be lost. The squash-merge message names the policy ticket (#10, or a later ticket that changes this policy) instead.

## Change from #109 (2026-12-09)

The app now compiles against API 37 (`compileSdk = 37`), so the compileSdk limit of this record has ended.

- targetSdk stays 36. A targetSdk raise changes how the app behaves on newer phones and is a separate decision.
- AGP 9.5.3 supports compileSdk 37: 37 is the highest level that this AGP version was tested with. AGP, Gradle and Kotlin do not change. AGP still uses build-tools 36.0.0 (AgDR-0003).
- CI installs `platforms;android-37.0`. From API 37 the platform package has a minor version in its name, and `sdkmanager` has no `platforms;android-37`.
- The three compileSdk ignore rules are gone from `.github/dependabot.yml`. Dependabot can now open the Compose BOM 2026.08.00 and later, and core and core-ktx 1.19.0 and later, in the `androidx` group. The #109 pull request does not change a library version.
- API 37 marks the result of `MediaCodecInfo.CodecCapabilities.getEncoderCapabilities()` as nullable. With API 36 that was a compiler warning in `CarVideoEncoder`, and with API 37 it is an error. The code now uses a safe call. The result is the same as before: without the capabilities, the encoder does not ask for a constant bit rate.
- API 37 deprecates `AudioManager.setBluetoothScoOn`. `AaMicCapture` keeps the call and suppresses that one warning. A different call can change which mic the car session gets, and that needs a test in a car.
- For the next time: when an `androidx` release needs a compileSdk above 37, its Dependabot pull request fails CI. Raise compileSdk first, in its own pull request, as #109 did. Add an ignore rule only when the raise must wait, and name the condition that ends the rule.

## Change from #144 (2026-12-12)

The app now compiles against API 37.1: `compileSdk { version = release(37) { minorApiLevel = 1 } }` in `app/build.gradle.kts`.

- Dependabot pull request #137 (Compose BOM 2026.12.00) caused this change. Six Compose 1.13.1 libraries need compileSdk 37.1 or later, and `checkGithubDebugAarMetadata` failed with 37.0.
- CI installs `platforms;android-37.1` in place of `platforms;android-37.0`. "Change from #109" names `platforms;android-37.0`. That was correct from #109 until #144.
- targetSdk stays 36, and minSdk stays 29. AGP, Gradle and Kotlin do not change.
- This change follows the rule for the next time in "Change from #109": the compileSdk raise comes first, in its own pull request, and #137 rebases on it. No ignore rule is added.

## Artifacts

- Issue #10 and its pull request
- Issue #115, done on the #111 branch
- Issue #109 and its pull request
- Issue #144 and its pull request (#154)
- `.github/dependabot.yml`, `.github/actions/setup-android/action.yml`, `app/build.gradle.kts`, `build.gradle.kts`
