# Version codes that leave room for nightly previews

**Ticket**: #86
**Date**: 2026-12-06
**Status**: accepted (PR for #86). Updates [AgDR-0006](AgDR-0006-version-scheme.md).

## Context

- The owner wants to install the newest build of `main` without waiting for a stable release. #86 adds a nightly preview, a GitHub pre-release signed with the release key (see `docs/releasing.md`).
- Android installs an update only when its `versionCode` is higher than the installed one. A preview must install over the release before it, and the next release must install over a preview. So the codes must rise in this order: release 1.0.0, its previews, release 1.0.1, its previews, and so on.
- AgDR-0006 made the code `MAJOR * 10000 + MINOR * 100 + PATCH`. That leaves no room between two releases.
- Release 1.0.0 is published with code 10000. Every new code must be above it.
- Google Play accepts a code up to 2,100,000,000.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| A counter in the code (the commit count, or a run number) | Simple | The code no longer follows the name; a release could get a code lower than a preview |
| Date-based code | No thinking | Hard to read; no relation to the release order |
| **Two more digits for N: `MAJOR * 1,000,000 + MINOR * 10,000 + PATCH * 100 + N`** | One source of truth (the name); sorts like the version; N is the number of commits since the release | The code grows by a factor of 100; a MAJOR above 2099 does not fit |
| Keep AgDR-0006 and give previews the code of the next release minus one | No change to the formula | One preview only; two previews would share a code |

## Decision

- `versionCode = MAJOR * 1,000,000 + MINOR * 10,000 + PATCH * 100 + N`.
- A stable release `X.Y.Z` has N = 99. A preview `X.Y.Z-preview.N` has N from 1 to 98. MINOR and PATCH stay at 99 or lower, as in AgDR-0006.
- A preview is named for the next patch after the newest stable release: `X.Y.(Z+1)-preview.N`. N is the number of commits on `main` since that release's tag. When N would be above 98, the preview run stops with the message to make a release first.
- Examples: 1.0.0 gives 1,000,099. `1.0.1-preview.1` gives 1,000,101. `1.0.1-preview.98` gives 1,000,198. 1.0.1 gives 1,000,199. `1.0.2-preview.1` gives 1,000,201. 2.0.0 gives 2,000,099.
- The order is 1.0.0 (as published, 10000) < every `1.0.1-preview.N` < 1.0.1 < every `1.0.2-preview.N` < 1.0.2.
- The formula and its checks stay in `buildSrc/.../VersionScheme.kt`, free of Gradle and Android types. `VersionScheme.codeOf` takes a stable or a preview name and rejects any other name, N outside 1 to 98, MINOR or PATCH above 99, and a code above 2,100,000,000. The largest accepted code is that of `2099.99.99`, 2,099,999,999. MAJOR 2100 gives a code above the limit, so no version of it is accepted.
- `app/build.gradle.kts` still holds the stable version in `appVersionName`. The preview workflow passes the whole preview name as `-PpreviewVersion=X.Y.Z-preview.N`, and the build computes name and code from it, so N cannot drift from the name. Without the property the build names itself `appVersionName`, as before.
- The published 1.0.0 keeps its code 10000. A build named 1.0.0 would now get 1,000,099, which is still above 10000. The `v1.0.0` tag is never built again, so the two codes for one name never meet on a phone.
- `.github/workflows/build-apk.yml` holds the signed build steps for both `release.yml` and `preview.yml`. It is a reusable workflow that takes the four signing secrets one by one (never `secrets: inherit`). Its single job is the only one that sees them, as in AgDR-0007. The build ends with a check that the APK says the version it was asked for, so a commit that ignores the property cannot publish a preview with a stable name.
- The reusable workflow file comes from the commit that started the run (the head of `main`), but the checkout, `release.py` and the setup action come from the planned commit, which can be older. So `plan` refuses a commit when files that the build uses (`.github/`, `buildSrc/`, the Gradle files) differ between that commit and the head of `main`. The next commit that passes CI is built instead. The check fails closed.
- The signed job does not write the Gradle cache (`cache-read-only: true`), because a preview runs on `main`, where the cache is writable.
- `release.yml` ignores tags that end in `-preview.N`. Its check still compares a stable tag with `appVersionName`.
- A preview is published as a pre-release with `--latest=false`, so `releases/latest`, the README Download link, the app's update check and the website (which reads `releases/latest` and refuses a pre-release) show only stable releases.
- Previews older than 7 days are deleted with their tags. The newest preview and every stable release stay. A tag is deleted before its release, so a failure leaves a release that the next run finds and retries, never an orphan tag that no run lists.

## Consequences

- A phone with release 1.0.0 (10000) updates in place to any preview. Because previews use the release key, no uninstall is needed after 1.0.0 (AgDR-0007).
- A phone that has a preview of 1.0.2 cannot install release 1.0.1 or an older preview without an uninstall. This is how Android compares codes.
- A debug build of `main` made before the next release has the code 1,000,099 (name 1.0.0). It is above 10000 and below every preview of 1.0.1, but it is signed with the debug key and does not install over a release.
- MAJOR 2100 and above is not possible. This is far beyond any plan for the app.
- The app's update check (#88) reads preview names and offers a release only when it is strictly newer than the installed version. So a phone with a preview is not offered an older stable release. The app's Preview channel is a separate ticket.
- The version rules now live in three places: `VersionScheme.kt` (the source), a regex in `.github/scripts/release.py` for stable names, and `.github/scripts/preview_plan.py` for preview names. The build and the check of the built APK still enforce the source.
- A scheduled workflow stops after 60 days with no activity in the repository. A run by hand wakes it.

## Artifacts

- Issue #86
- `buildSrc/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/versioning/VersionScheme.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/VersionSchemeTest.kt`
- `.github/workflows/preview.yml`, `.github/workflows/build-apk.yml`, `.github/workflows/release.yml`
- `.github/scripts/preview_plan.py`, `.github/scripts/tests/test_preview_plan.py`
- `docs/releasing.md`
