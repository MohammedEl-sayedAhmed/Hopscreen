# Gradle cache: one key per job, a fallback key, saved on main only

**Ticket**: #194
**Date**: 2026-12-24
**Status**: accepted (PR for #194). It changes the cache provider that [AgDR-0001](AgDR-0001-pipeline-practices.md) chose, and the read-only cache (`cache-read-only: true`) of the signed job in [AgDR-0009](AgDR-0009-preview-version-codes.md): that job now uses no cache.

## Context

- CI jobs fail often with "Received status code 429 from server: Too Many Requests" from Maven Central, while Gradle downloads dependencies (#194).
- AgDR-0001 chose the basic provider of `setup-gradle` (`cache-provider: basic`). In `gradle/actions` v6.4.1 (`sources/src/cache-service-basic.ts`) that provider has a fixed key, `setup-java-<os>-<arch>-gradle-<hash of the Gradle files>`, and no restore key. It has no input that changes the key.
- Four jobs run Gradle: the app build (`android-ci.yml`), the CodeQL build (`codeql.yml`), the dependency graph (`dependency-review.yml`) and the signed build (`build-apk.yml`). All of them use the same key. The first job that saves the key wins, so the entry can hold only part of what the other jobs need (132 MB against 431 MB on main).
- A change to a Gradle file gives a new key with no entry, so the run downloads every dependency.
- GitHub scopes cache entries by ref. A run on a pull request reads the entries of its own ref and of the default branch, and writes only to its own ref. A run on `main` or on a tag never reads the entries of a pull request.

## Options Considered

| Option | Result |
|--------|--------|
| (a) Keep the basic provider | One shared key and no fallback: the cause of #194 stays |
| (b) The enhanced provider | Per-job entries, but it is proprietary, which AgDR-0001 rejected |
| (c) `cache-provider: external` in `setup-gradle`, and `actions/cache/restore` and `actions/cache/save` steps in each job | A key per job, a fallback key, and a save condition that the workflow controls |

## Decision

- Option (c). `setup-gradle` and `dependency-submission` keep the wrapper check and cache nothing.
- The key is `gradle-<job>-<os>-<arch>-<hash of **/*.gradle* and **/gradle-wrapper.properties>`, and the fallback key is `gradle-<job>-<os>-<arch>-`. The jobs are `android-ci`, `codeql` and `dependency-graph`.
- The save step runs only on `refs/heads/main`, only when the restore found no exact match, and only when the steps before it passed. It saves under the key that the restore step computed before the build.
- A signed build (a release or a preview) restores no cache and saves none: it resolves every dependency fresh, so nothing from an earlier run reaches a signed APK. It runs the Gradle step again, at most three times with a wait, when the log shows a 429 from Maven Central. The unsigned dry run may restore the `android-ci` entry.

## Consequences

- A second run on `main` with the same Gradle files restores the full entry of its job.
- A pull request that changes a Gradle file restores the newest `main` entry of the job, and Gradle downloads only the difference. Pull requests save nothing.
- The signed path keeps the rule of AgDR-0001 that the release workflow restores no cache, and now applies it to previews too. A workflow test fails when the signed path restores or saves a cache.
- A failed build saves nothing, so a run that stopped on a 429 cannot store a partial entry under the exact key.
- An entry restored through the fallback key carries old artifacts into the next entry. Gradle removes unused files from its cache after 30 days.
- Each change to a Gradle file on `main` adds up to three entries of about 450 MB. GitHub documents that it removes entries that no run used for 7 days, but on 2026-12-24 entries last used 10 or more days before were still there. So only the limit of 10 GB bounds the total: above it, GitHub removes the entries that were last used longest ago.
- A signed build downloads all its dependencies on each run, so it takes longer and can still meet a 429. The retry covers a short 429 burst; a longer one fails the run, which is then started again by hand.
- The old `setup-java-…` entries are no longer read. They count toward the 10 GB until GitHub removes them or someone deletes them by hand.

## Artifacts

- Issue #194 and its pull request
- `.github/workflows/android-ci.yml`, `codeql.yml`, `dependency-review.yml`, `build-apk.yml`
- `.github/scripts/tests/test_release.py` (`test_only_a_run_on_main_saves_a_gradle_cache`, `test_the_signing_path_never_restores_or_saves_a_cache`, `test_the_android_setup_action_uses_no_cache`, `test_each_saving_workflow_has_its_own_cache_key`, `test_only_the_dry_run_builds_unsigned`)
