# A daily update job with JobScheduler

**Ticket**: #36
**Date**: 2026-12-06
**Status**: accepted (PR for #36). It builds on AgDR-0011 (the `github` flavor holds all update code).

## Context

- The app checks for an update only when it opens. A user who does not open the app for weeks never hears about a new release.
- #36 asks for a check about once a day, a background download, and a "Tap to install" notification.
- The check must use the update channel of #87 (Stable or Preview).
- The job, the download and the install permission exist only in the `github` flavor. The `play` build must hold none of them (AgDR-0011).
- The notes from the reviews of #88 and #90 ask for a status check on the download, a check of the APK before it is offered, and no APK left unchecked in external storage.
- Hopscreen shows the car screen over a USB or Wi-Fi Direct link. An update dialog, notification or installer must not appear during a car session.

## Options Considered

### How to run the daily check

| Option | For | Against |
|--------|-----|---------|
| **`JobScheduler` (platform API)** | Part of Android (the app has minSdk 29). No new library. One periodic job with a network constraint, kept after a restart. The system picks the time, so it respects Doze. | A periodic job runs at a time the system chooses, not at a fixed hour. A job needs a `JobService` in the manifest. |
| WorkManager | Wraps `JobScheduler`. Simple retry and chaining API. | A new library (with its own database) for one daily job. The Play flavor would carry it unless the dependency is limited to the `github` flavor. It adds nothing that one periodic job needs here. |
| `AlarmManager` | Exact time. | Needs a boot receiver to survive a restart, and an exact-alarm permission for an exact time. It ignores the network state. |
| Check only at app start (today) | No new code. | The reason for the ticket: no check on days the app is not opened. |

### How to download the APK, and where to keep it

| Option | For | Against |
|--------|-----|---------|
| **`DownloadManager`, then copy to private storage** | Already in the app. It survives the process ending. It waits for an unmetered network by itself (`setAllowedOverMetered(false)`). | It can write only to external storage, so the file lands there first. |
| Download in the job with `HttpURLConnection` | The file is private from the start. | The job would have to wait for Wi-Fi, resume a broken download and survive a long download. The job has a time limit. |
| A second one-shot job that requires an unmetered network | Platform scheduling. | A second job, its own state, and the same download code. |

## Decision

**Job.** One periodic `JobScheduler` job, `UpdateJobService`, id 3601, once a day (`setPeriodic` 24 h), network required (`NETWORK_TYPE_ANY`), persisted. The job exists only in the `github` flavor. The manifest has the service with `BIND_JOB_SERVICE`, `exported="false"`.

- `setPersisted(true)` needs `RECEIVE_BOOT_COMPLETED`. The `github` manifest declares the permission. It declares no boot receiver: the system brings a persisted job back.
- `UpdateJobs.sync` makes the job match the setting "Check for updates automatically". It runs at app start and when the user flips the switch. On means schedule (and keep an existing job that matches), off means cancel. Calling it again changes nothing.
- A force stop removes the job. The next app start schedules it again.

**Check.** The job and the app start run the same flow, `runBackgroundCheck`: one GitHub call, the channel of #87 (`chooseOffer`), a download, the APK checks, then the notification. "Check now" keeps its dialog. The check may use any network. It sends the stored `ETag` as `If-None-Match`, so an unchanged list answers 304 and does not count against the rate limit. The list and its ETag are stored together. Without a stored list the request is sent without `If-None-Match`.

**Network rule.** The background download calls `setAllowedOverMetered(false)` and `setAllowedOverRoaming(false)`. DownloadManager keeps it queued until an unmetered network exists. A download that the user started from "Check now" may use any network.

**Download and storage.**

- `DownloadManager` writes the file to the app's external files folder, with `VISIBILITY_VISIBLE` (progress only, no second "complete" notification).
- On completion the receiver reads the status from `DownloadManager`. Only `STATUS_SUCCESSFUL` goes on. The receiver uses `goAsync()` and a thread, because the next step reads the whole APK.
- The file is copied to `filesDir/updates/update.apk` and the external file is deleted. The checks run on the private copy, so nothing can change the file between the check and the install. The `FileProvider` path for `updates/` is now `files-path`.
- The APK checks: same package name, a higher version code than the installed app, and the same signing certificates (SHA-256 of each signer, from `getPackageArchiveInfo` with `GET_SIGNING_CERTIFICATES`). A missing `signingInfo` is a failure, on either side. A failed check deletes the file, offers nothing and writes the reason to the diagnostic log. The log shows the first 8 hex digits of each certificate digest, never a full path.
- The rejected version is remembered, so the daily job does not download it again each day. "Check now" tries it again.
- The stored APK is deleted when it is installed (the installed version is not lower), when a newer download replaces it, or when the checks fail.

**Car-session gate.** `isCarSessionActive(ConnectionSnapshot)` is true when `link != NONE` (a cable session started, or a wireless search started) or the phase is attached, streaming or reconnecting. It reads `ConnectionStateHolder`, the state that Home shows. While it is true the app shows no dialog, posts no notification and starts no installer. The verified APK stays stored as "not offered". A listener on `ConnectionStateHolder` offers it when the session ends. If the process ends first, the next app start or daily job offers it, because the stored state still says "not offered". `AndroidAutoServer.isRunning()` is not used: it tells whether Android Auto's own server port is open, which is not a session of this app.

**Offer.** The notification says "Hopscreen vX.Y.Z is ready. Tap to install." A preview says so and warns about bugs. The tap opens `InstallUpdateActivity` (explicit intent, not exported, `taskAffinity=""`), which starts the system installer. The system asks for "Install unknown apps" first when needed. A failure to start the installer posts "Update download failed".

## Consequences

- No new library and no new permission except `RECEIVE_BOOT_COMPLETED` in the `github` flavor. The `play` build has none of the job, the service or the permission. `check_manifests.py` fails if the `play` manifest declares the job service, the permission or any class of the update package, and fails if the `github` manifest lacks them.
- The system chooses the run time inside the day. Doze can delay a run. The app start check covers a user who opens the app.
- One update APK takes private storage (about the size of the app) until it is installed or replaced.
- A Preview user whose debug or differently signed build gets a preview APK sees nothing: the signature check rejects it and the log says why.
- The check at app start now downloads on Wi-Fi without a dialog. A user who wants the dialog uses "Check now".
- `ReleaseVersion.judgeRelease` and `UpdateVerdict` are removed. `chooseOffer` holds the one not-newer rule.

## Artifacts

- Issue #36, review notes from #88 and #90
- `app/src/github/kotlin/.../update/` (`UpdateJobs.kt`, `UpdateChecker.kt`, `UpdateRules.kt`, `ApkCheck.kt`, `InstallDecision.kt`)
- `app/src/github/AndroidManifest.xml`, `app/src/github/res/xml/file_paths.xml`
- `.github/scripts/check_manifests.py` and its tests
