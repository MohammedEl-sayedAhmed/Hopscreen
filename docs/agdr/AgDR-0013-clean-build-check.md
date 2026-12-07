# Fail CI when a built APK says "dirty"

**Ticket**: #94
**Date**: 2026-12-07
**Status**: accepted (PR for #94). It builds on the build-identity work of #64 (`BuildConfig.GIT_DIRTY`).

## Context

- `app/build.gradle.kts` sets `BuildConfig.GIT_DIRTY` from `git status --porcelain` when Gradle configures the `app` project.
- Every CI APK since `buildSrc` was added (#51) said `GIT_DIRTY = true`: v1.0.0, preview v1.0.1-preview.6, and the Android CI artifact of commit 7cdb166. About and the "Send logs" file name then show `dirty`, so a clean CI build looks like a local test build.
- Cause, proven by a probe on a fresh clone of 7cdb166 (`git status --porcelain --untracked-files=all` printed from a Gradle init script before and after `:app` is evaluated): `?? buildSrc/.kotlin/sessions/kotlin-compiler-<n>.salive`. The Kotlin compile of `buildSrc` makes this session file, and it lives until the build ends. CI has no build cache, so `buildSrc` compiles in every run. A local build with the build cache on takes `:buildSrc:compileKotlin` from the cache, makes no file, and so shows `false`.
- `.gitignore` has no `.kotlin/` entry.
- The project rule: every hand-run probe also becomes a committed CI test.

## Options Considered

### How to remove the cause

| Option | For | Against |
|--------|-----|---------|
| **Ignore `.kotlin/` in `.gitignore`** | One line. The folder holds only compiler session and error files, in the root and in `buildSrc`. Local and CI builds then agree. | Another tool file can make the same problem later (the check below catches it). |
| Compute `GIT_DIRTY` with `--untracked-files=no` | No file the build makes can matter. | A new source file that the owner forgot to add would no longer show as dirty. It changes the meaning that #64 set. |
| Pass `-PgitDirty=false` in CI | Fast. | It hides the value instead of fixing it, and a real change would show `false` too. |

### How to keep it fixed

| Option | For | Against |
|--------|-----|---------|
| **Read `GIT_DIRTY` from the built APK with `dexdump`, in `release.py check-clean`** | Tests the shipped file, not the build script. Uses the tool of build-tools 36.0.0 that `setup-android` installs. No new dependency. Works for the release path (`build-apk.yml`, used by release and preview) and for Android CI. | `dexdump -h` prints a long text for a large APK. The script reads it as a stream and stops at the field (about 1 second). |
| `git status` after the build in the workflow | Simple. | After a build only empty folders remain, so it reports clean. It misses the case, because the value is set at configuration time. |
| Print `git status` from an init script in CI | Shows the paths at the right moment. | Needs a script and Gradle changes for a check that does not fail. |

## Decision

1. `.gitignore` gets `.kotlin/`. `gitDirty()` keeps its meaning (tracked changes, or new files that are not ignored).
2. When `gitDirty()` is true, the Gradle log lists the first 10 paths. In CI (the `CI` variable is set) the list is a warning, so the cause of a future case shows in the CI log. On a developer machine it is info (visible with `--info`), because uncommitted changes are normal there.
3. `.github/scripts/release.py check-clean APK` reads `BuildConfig.GIT_DIRTY` of the app's `BuildConfig` class with `dexdump -h`. It fails when the value is `true` and when the field is missing. `build-apk.yml` runs it on the release APK after the version check. `android-ci.yml` runs it on the `github` and `play` debug APKs, before the upload.
4. Unit tests in `.github/scripts/tests/test_release.py` use a made-up `dexdump` excerpt in the real shape (`true`, `false`, field missing, another class with the same field name) and a fake `dexdump` script.

## Consequences

- A CI APK that says `dirty` fails the build, and the log names the paths.
- The release and preview builds (`build-apk.yml`) and Android CI (`android-ci.yml`) depend on `dexdump` from build-tools 36.0.0. It is installed already. `release.py` takes the tool from `ANDROID_HOME` and stops when that is not an absolute path, so a file of the same name in the checkout cannot run. A change of the build-tools version in `setup-android` must keep `release.py` in step (`apk_signers` has the same dependency).
- `preview_plan.py` builds only a commit whose `.github/` equals main's, so no older commit meets the new step without the script.

## Artifacts

- Issue #94
- `.gitignore`, `app/build.gradle.kts`
- `.github/scripts/release.py`, `.github/scripts/tests/test_release.py`
- `.github/workflows/build-apk.yml`, `.github/workflows/android-ci.yml`
