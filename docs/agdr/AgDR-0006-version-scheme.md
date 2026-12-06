# Use semantic versions for Hopscreen and compute versionCode from versionName

**Ticket**: #51
**Date**: 2026-12-06
**Status**: accepted (PR for #51). The version code formula is updated by [AgDR-0009](AgDR-0009-preview-version-codes.md) (#86). The published 1.0.0 keeps its code 10000.

## Context

- `versionName` was 1.3.0 and `versionCode` was 7. Both came from the upstream project. Hopscreen has made no release of its own yet.
- Google Play and Android compare `versionCode` to decide an update. A new build must have a higher `versionCode` than every build the owner already installed.
- Two numbers kept by hand can drift apart.
- On 2026-12-06 the owner chose the scheme below, and chose targetSdk 36 in the same ticket.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Keep a counter for `versionCode` (7, 8, 9, ...) | Simple | A second number to keep in step with `versionName`; it says nothing about the release |
| Date-based code (for example 2612061) | No thinking | Hard to read; two builds on one day need a suffix |
| **versionCode = MAJOR * 10000 + MINOR * 100 + PATCH, computed from versionName** | One source of truth; the code is readable; sorts like the version | MINOR and PATCH must stay below 100 |

## Decision

Updated by AgDR-0009: `versionCode = MAJOR * 1,000,000 + MINOR * 10,000 + PATCH * 100 + N`, and the name may also be `MAJOR.MINOR.PATCH-preview.N`. The rules below about the name, the limits and the bump stay. Read the formula and the examples below as the first scheme, which made the code 10000 of the published 1.0.0.

- Versions are `MAJOR.MINOR.PATCH`, without a prefix or a suffix. The first release is 1.0.0.
- `versionCode = MAJOR * 10000 + MINOR * 100 + PATCH`. So 1.0.0 gives 10000, 1.2.3 gives 10203 and 2.0.0 gives 20000.
- The only place that holds the version is `appVersionName` in `app/build.gradle.kts`. The build computes `versionCode` from it.
- The build stops with a clear message when the name is not `MAJOR.MINOR.PATCH`, when MINOR or PATCH is above 99, or when the code would pass Google Play's limit of 2100000000.
- The formula and its checks live in `buildSrc/.../VersionScheme.kt`. The build script and the unit tests both use that file.
- We use `buildSrc` because it is the one place that both the build script and the app's unit tests can read without a published library. The cost is one small extra build step and the `kotlin-dsl` plugin download, from hosts the build already uses.
- `VersionSchemeTest` checks the built `versionCode` against it, the formula on fixed values, and every rejected case (bad format, MINOR or PATCH above 99, the Play limit).
- Bump rules: PATCH for fixes, MINOR for new features that keep current settings working, MAJOR for a change that breaks a setting or a user flow.
- A release tag is `v` plus the version, for example `v1.0.0`.

## Consequences

- 10000 is above the old 7, so a phone with an earlier test build updates in place. The signing key must stay the same for that.
- The version moves from the upstream 1.3.0 to 1.0.0. The code still rises, so Android accepts it.
- MINOR or PATCH at 100 needs a MAJOR bump instead. This is a rule, and the build enforces it.
- A pre-release label such as `-beta` is not allowed. Use a build label (`-PbuildLabel`) for a test build.

## Artifacts

- Issue #51
- `app/build.gradle.kts`
- `buildSrc/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/versioning/VersionScheme.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/VersionSchemeTest.kt`
