# Offer a stored update again when it was offered and not installed

**Ticket**: #116
**Date**: 2026-12-08
**Status**: accepted (PR for #116). It adds to AgDR-0012 (the daily update job).

## Context

- The app downloads a newer release, checks the APK and posts the "Tap to install" notification (AgDR-0012). The notification goes away when the user taps it.
- The tap opens Android's installer. The user can cancel there. The app does not learn whether the install finished.
- After the first offer the app stored `ready_notified=true`. Every later automatic check then returned without an offer. An automatic check is the check at app start or the daily job.
- A test on 2026-12-08 showed it. The offer came at 17:00:39 and the cancel at 17:01:49. The app start at 17:03:03 offered nothing.
- Only "Check now" or a newer release brought the offer back.
- No update notification may show during a car session (AgDR-0012).

## Options Considered

### How to bring the offer back

| Option | For | Against |
|--------|-----|---------|
| **An automatic check posts the notification again, at most once in 24 hours** | It needs no answer from the installer. It covers a cancelled install and a notification that the user swiped away. It needs one stored time. A plain rule decides, so unit tests cover it. | A user who does not want the update gets one notification a day until a newer release replaces it. |
| Post again at every automatic check | No stored time. | Each app start is an automatic check, so each app start would post a notification. |
| Take the result of the installer and mark the update "not offered" after a cancel | It reacts at the moment of the cancel. | `InstallUpdateActivity` ends when it starts the installer, so it needs a new result path. An offer right after a cancel is unwanted, so a wait time is still needed. It does not cover a swiped notification. |
| Keep the notification after the tap | No new state. | The user can still swipe it away, and then the offer is lost as before. |

### When a repeat is allowed

| Option | For | Against |
|--------|-----|---------|
| **Only when the check read the release list and the channel still offers the stored version** | A release that was withdrawn is not offered again each day. A user who left the Preview channel gets no daily preview offer. | No repeat while the phone is offline at the check. The next check that reads the list makes it. |
| Whenever the stored update is newer than the installed app | It works offline. | The stored update stays until a newer release replaces it. A withdrawn release, or a preview after a change to Stable, would come back every day. |

## Decision

1. The app stores the time of each offer as `ready_notified_at` (wall-clock milliseconds), next to `ready_notified`. An offer is the "Tap to install" notification, or the installer that "Check now" opens.
2. A plain rule, `readyOffer` in `UpdateRules.kt`, decides what a check does with the stored update:
   - The update was not offered yet, or the check is manual ("Check now"): offer it. This is as before.
   - The update was offered 24 hours ago or more, and the release list still offers its version: an automatic check offers it again.
   - The update was offered less than 24 hours ago: do nothing.
   - The update was offered before, and the check did not see its version as the newest release of the channel: do nothing. The list could not be read, the release was withdrawn, or the user changed the channel.
3. A state with `ready_notified=true` and no time comes from an older build. The rule counts it as old enough. The next automatic check that reads the list repeats the offer.
4. A stored time that is later than the current time means that the clock was set back. The rule counts it as old enough too. The new offer stores the current time.
5. The other rules stay:
   - Each check first removes a stored update that is not newer than the installed app (`isStale`). So a repeat is always for a newer version.
   - A car session holds a repeat back like a first offer (`offerAction`). The check runs again when the session ends.
   - A newer release replaces the stored update. The new one starts as "not offered", with no time.
   - The stored file passed the APK checks before the app stored it. It stays in private storage, so a repeat offers the same checked file.
   - "Check now" does not change. With "Check for updates automatically" off, no automatic check runs, so no repeat comes.
6. A repeat does not alert again while an update notification is still in the shade (`setOnlyAlertOnce`). When the notification is gone, the repeat alerts like the first offer.
7. The log names the reason when a check makes no new offer (`TOO_SOON` or `NOT_LISTED`). It marks a repeat with "(offered again)".

**The download notification during a car session stays as it is.**

- A download that started before a car session keeps Android's own progress notification during the session. AgDR-0012 records this limit.
- `VISIBILITY_HIDDEN` would hide it. That needs the permission `DOWNLOAD_WITHOUT_NOTIFICATION`, and this change adds no permission.
- The other way is to remove the download when a session starts, and to start it again after the session. This change does not do that, for three reasons:
  - A wireless search counts as a session. The app starts a search when it opens with a remembered car. Each search would throw away a running download.
  - A download that the user started on mobile data would load the same data again.
  - It needs a listener on the session state while a download runs, and a test in a car. A unit test cannot cover it.
- The comment on `download()` in `UpdateChecker.kt` now states the limit.

## Consequences

- A user who cancels the installer, or swipes the notification away, gets the offer again. It comes at the first automatic check that runs 24 hours or more after the last offer.
- Android chooses the time of the daily job inside each day. The job alone can take more than one day to repeat an offer. An app start after the 24 hours repeats it at once.
- A user who never installs the update gets one notification a day. Two settings stop it: "Check for updates automatically" in the app, and the "App updates" notification channel in Android.
- The 24 hours count from the last offer, not from the tap. A user who cancels a day after the offer can get the next offer at the next automatic check.
- Unit tests cover the rule and the stored state. A phone check with a release-signed build is still open. It covers the notification after 24 hours, and the quiet repeat while the old notification shows.

## Artifacts

- Issue #116
- `app/src/github/kotlin/.../update/UpdateRules.kt` (`readyOffer`, `ReadyOffer`, `REPEAT_OFFER_MS`)
- `app/src/github/kotlin/.../update/UpdateChecker.kt` (`offerWhenFree`, `storedReady`, `markNotified`)
- `app/src/testGithub/kotlin/.../update/RepeatOfferTest.kt`
