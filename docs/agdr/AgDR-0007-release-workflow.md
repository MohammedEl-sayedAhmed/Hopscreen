# Release by tag: sign on the runner, publish from a separate job

**Ticket**: #20
**Date**: 2026-12-06
**Status**: accepted (PR for #20). The build has two flavors since [AgDR-0011](AgDR-0011-github-and-play-flavors.md) (#17): a release builds `assembleGithubRelease`, and its APK is in `app/build/outputs/apk/github/release/`.

## Context

- Hopscreen needs its own signed releases. The first one is `v1.0.0` (AgDR-0006).
- The owner makes the key and keeps the backup. The key may only live in four repository secrets.
- The website (`site/build.py`) offers the first `.apk` of the latest release. A release needs exactly one.
- A release published with the workflow's own token starts no other workflow. The Pages workflow must still run.
- `app/build.gradle.kts` signs the `release` build from the gitignored `keystore.properties`. The build has no product flavors, so `assembleRelease` makes the one APK.

## Options Considered

| Decision | Option | For | Against |
|----------|--------|-----|---------|
| Trigger | A tag push | One action starts it; the tag is the version | A wrong tag must be deleted and pushed again |
| Trigger | A run by hand with a version input | Easy to repeat | The tag is made by the workflow; a second way to say the version |
| Notes | A file `docs/releases/vX.Y.Z.md` | Reviewed in the pull request; the same shape every time | One more file per release |
| Notes | The tag message | No file | Not reviewed; one line in practice |
| Notes | Generated from commits | No writing | Commit subjects are not release notes |
| Publish | One job that builds, signs and publishes | Short | The job that runs Gradle and its plugins would hold both the key and a write token |
| Publish | A build job with the secrets and a publish job with the write token | Each job has the least it needs | Needs an artifact between them |
| Pages | Wait for the `release` event | Nothing to add | Never fires: the token's release starts no workflow |
| Pages | The workflow starts `pages.yml` on main with `workflow_dispatch` | Works with the token | One more job with `actions: write` |

## Decision

- A push of a tag `v*` starts `.github/workflows/release.yml`. A run by hand is a dry run: it builds an unsigned APK and the notes and publishes nothing, so the flow can be tested without secrets.
- `check` stops the run when the tag is not `v` plus `appVersionName`, when the tagged commit is not on `main`, when the notes file is missing or malformed, or when a keystore is tracked.
- `build` is the only job with the secrets. It writes the keystore and `keystore.properties` on the runner with owner-only permissions, and deletes both in an `if: always()` step. It checks that the key opens, and that the APK is signed with that key and not with the debug key. It has a read-only token.
- `publish` has the write token and no secrets. It makes a draft release with the APK, `SHA256SUMS.txt` and the notes, checks that the assets are exactly those two files, and then publishes. It never replaces a published release.
- `site` has `actions: write` and starts `pages.yml` on `main`.
- Release notes come from `docs/releases/vX.Y.Z.md`: a summary, `## What's new` and `## Fixes`. The release adds the Download section. `.github/scripts/release.py` checks the shape and builds the notes.
- The release script has offline unit tests. `release-checks.yml` runs them on every pull request, together with a check that no keystore other than `app/debug.keystore` is tracked.
- `.gitignore` also blocks `*.p12` and `*.pfx`, because the release key is PKCS12.
- Both workflows set `defaults.run.shell: bash`, so every step runs with `-eo pipefail`. Without it a failing `verify-apk | tee` would pass the step.
- Secret values are written to `keystore.properties` as ASCII with `\uXXXX` escapes, because Gradle reads that file as ISO-8859-1.
- No secret is printed. Secrets reach the script through environment variables of single steps, never through a command line or a `${{ }}` inside a script.

## Consequences

- A missing secret stops the run in seconds, with its name in the message.
- A wrong tag is deleted and pushed again. The run says so.
- The tag run can only be proven after the secrets exist and the workflow is on `main`. The dry run proves the build and the notes before that.
- A leaked token in the build job can read the repository but cannot publish.
- The release script holds the version rules a second time (the regex in `release.py`). `VersionScheme.kt` stays the source; the build still enforces it when it builds.

## Artifacts

- Issue #20
- Updated by [AgDR-0009](AgDR-0009-preview-version-codes.md) (#86): the build steps moved to `.github/workflows/build-apk.yml`, which `release.yml` and `preview.yml` call. The `release` workflow ignores preview tags.
- `.github/workflows/release.yml`, `.github/workflows/release-checks.yml`
- `.github/scripts/release.py`, `.github/scripts/tests/test_release.py`
- `docs/releasing.md`, `docs/releases/v1.0.0.md`
