# How to make a release

A release is a tag. Pushing a tag `vX.Y.Z` starts [`release.yml`](../.github/workflows/release.yml). It builds the signed APK and publishes a GitHub release. The website then offers the new version.

## One-time setup (the owner)

The release key never enters the repository. Make it on your own machine and keep a backup that is not on that machine.

1. Make the key. Pick a long password.

   ```bash
   keytool -genkeypair -storetype PKCS12 -keystore hopscreen-release.p12 -alias hopscreen \
     -keyalg RSA -keysize 4096 -validity 10950
   ```

2. Add four repository secrets (Settings, Secrets and variables, Actions). `gh secret set NAME` asks for the value, or reads it from standard input, so no secret goes into your shell history.

   | Secret | Holds | Command |
   |---|---|---|
   | `HOPSCREEN_KEYSTORE_BASE64` | The keystore, base64 on one line | `base64 -w0 hopscreen-release.p12 \| gh secret set HOPSCREEN_KEYSTORE_BASE64` |
   | `HOPSCREEN_KEYSTORE_PASSWORD` | The keystore password | `gh secret set HOPSCREEN_KEYSTORE_PASSWORD` |
   | `HOPSCREEN_KEY_ALIAS` | The key alias, `hopscreen` | `gh secret set HOPSCREEN_KEY_ALIAS` |
   | `HOPSCREEN_KEY_PASSWORD` | The key password. For PKCS12 it is the same as the keystore password. | `gh secret set HOPSCREEN_KEY_PASSWORD` |

3. Keep the keystore file and both passwords in your backup. Without the key, no later release can update the installed app. Never commit the file. `.gitignore` blocks `*.p12`, `*.pfx`, `*.jks`, `*.keystore` and `keystore.properties`. The Release checks workflow fails a pull request that tracks one.

The release stops in seconds, with the missing names in the message, when a secret is not set. It also stops when the key does not open with the password and alias, and when the APK is not signed with that key.

## Make a release

1. Set `appVersionName` in `app/build.gradle.kts`. The scheme is in [AgDR-0006](agdr/AgDR-0006-version-scheme.md).
2. Write `docs/releases/vX.Y.Z.md`. It has a short summary, then `## What's new`, then `## Fixes`. Write `None in this release.` when a section has nothing. The release adds the **Download** section itself: one APK, the install steps, and for `v1.0.0` the one uninstall that earlier test builds need.
3. Merge both to `main` in a pull request. Wait for its checks.
4. Tag the merge commit and push the tag.

   ```bash
   git tag v1.0.0 <commit on main>
   git push origin v1.0.0
   ```

5. Watch the run in Actions. When it ends, check the Releases page: one `.apk` and `SHA256SUMS.txt`. The Pages workflow starts by itself, and the website offers the new version a few minutes later.

The run stops with the reason when the tag is not `v` plus `appVersionName`, when the tagged commit is not on `main`, or when the notes file is missing or malformed. A release that is already published is never replaced. After a failed run, delete the tag (`git push origin :refs/tags/vX.Y.Z`), fix the cause and tag again.

## Dry run

Run the workflow by hand on any branch. It builds an unsigned APK, `SHA256SUMS.txt` and the notes, and publishes nothing. It needs no secrets. The files are in the run's `release` artifact for 7 days, and the notes show in the run's summary.

```bash
gh workflow run release.yml --ref <branch>
```

## How it works

| Job | What it does | Secrets | Token |
|---|---|---|---|
| `check` | Checks the tag, the version, the notes and the tracked files. Tests the release script. | none | read |
| `build` | Writes the keystore and `keystore.properties` on the runner, runs the unit tests, builds and signs the APK, checks the signature, writes `SHA256SUMS.txt`, and deletes both signing files. | all four | read |
| `publish` | Creates a draft release, checks that it has exactly one `.apk` and `SHA256SUMS.txt`, then publishes it. | none | write contents |
| `site` | Starts the Pages workflow on `main`. A release published with the workflow's own token starts no other workflow, so the `release` trigger of `pages.yml` does not fire. A started workflow is the one trigger that the token may use. | none | write actions |
