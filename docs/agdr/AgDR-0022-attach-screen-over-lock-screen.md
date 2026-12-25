# Start the car session over the lock screen, and ask for a re-plug when the start came too late

**Ticket**: #158, #218
**Date**: 2026-12-24
**Status**: proposed (branch for #158). Tested on an emulator with Android 16, and on a phone with Android 12, unlocked and locked, with a car simulator on the USB port. Not tested in a car yet. The owner approved the look and the text on 2026-12-25: the moment over the lock screen as it is, and the notice with a pop-up and a sound (#218).

## Context

- The car's USB attach starts an app activity. The activity starts the link service in the foreground. Android 12 and later refuse that start while the app is not in front (#145).
- Since #145 the app keeps a refused start and makes it when an app screen is in front, or when the phone is unlocked with one in front. In the drive of #158 that came 19.5 s after the plug-in. The car answered the first messages and stopped reading. The app had queued 10 video frames, and the log does not show how many of them the car took. Each new session on the same plug-in read 0 bytes. Only a re-plug brought the picture back.
- The driver must not touch the phone while driving. "Unlock the phone" is not a fix.

## Evidence

Drive logs of 2026-12-05 to 2026-12-24, one phone (Android 17), one QDLink car.

| Question | Result |
|---|---|
| Plug-in events with the phone locked when the app asked for the start (from the screen-off and unlock lines of the log) | 30. In 24 of them the event went to the running `MainActivity` (`singleTask`) through `onNewIntent`. In the other 6 the app was not running, and Android created the activity (5) or rebuilt it (1). |
| Starts that Android refused | 3: the crash of #145, the drive of #158, and one on 2026-12-22. All 3 came from the running `MainActivity`. |
| Phone state in the two refusals that the app logged | `locked=true screenOn=true importance=325` (`IMPORTANCE_TOP_SLEEPING`) |
| What the 21 taken starts from the running `MainActivity` had in common with the refused ones | Locked, and the start made before `onStart`. No Bluetooth broadcast reached the app, and the app was never exempt from battery optimisation. The screen was on in 20 of the 21 (the charger turns it on). In 15 no service was running, as in the refused ones. In the other 6 the service still ran from the plug-in before. |
| The 6 locked plug-ins that created or rebuilt the activity | Android took all 6 starts, with the microphone type. |
| Locked plug-ins whose start Android took, but without the microphone type | 3, all from the running `MainActivity`. Two of them got the type at the unlock, 0.9 s and 6.8 s after the start. The third did not get it. Without it, Android Auto's assistant hears silence. |
| Late starts that the car took | 1: made 5.5 s after the plug-in. The car showed the picture 0.4 s later. |
| Late starts that the car lost | 1: made 19.5 s after the plug-in. |
| Old plug-ins that `MainActivity` handled again after Android killed the app and restored the screen | 4. At 2 real plug-ins the service started twice, and the first session ended after 4 to 13 ms. 2 times the app was opened with no cable: it started a car session with no car and showed an error. |

The rule for a foreground service start from the background, in the platform source (`ActiveServices.shouldAllowFgsWhileInUsePermissionLocked` and `shouldAllowFgsStartForegroundNoBindingCheckLocked`):

- The start is allowed when the app's process state is `TOP` or better, when the app has a visible window, when the app has an activity in a visible task, or in the 5 s after its last activity became invisible.
- The start is also allowed in the 10 s after the system launched a new activity of the app, while app switches are allowed (`BackgroundLaunchProcessController`, the grace period). Only a new activity counts (`ActivityTaskSupervisor.realStartActivityLocked` sets the launch time). `onNewIntent` to a running activity does not.
- Other exemptions: battery optimisation turned off for the app, a companion device association with `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND` or `REQUEST_COMPANION_RUN_IN_BACKGROUND`, a temporary allowlist (a Bluetooth broadcast that needs `BLUETOOTH_CONNECT` gives one), and `SYSTEM_ALERT_WINDOW`, which needs a visible overlay window from Android 15.
- Behind the lock screen, the top activity's process is `TOP_SLEEPING`, which none of the rules allow. The keyguard's sleep token makes the display sleep while the keyguard is showing and not occluded.
- An activity that can show when locked (`setShowWhenLocked`) occludes the keyguard (`KeyguardController`). The display then does not sleep, the activity is visible, and its process is `TOP`. A see-through occluding activity shows the wallpaper behind it. `setTurnScreenOn` turns a screen that is off on when such an activity shows.

The microphone type of the service has a stricter rule than the start. Android gives it for the `TOP` state, a visible window, or the 10 s after a new activity. It does not give it in the 5 s after the last activity became invisible, or for a companion device (`shouldAllowFgsWhileInUsePermissionLocked`).

Xiaomi phones have a switch of their own for each app, "Show on Lock screen" (app-op 10020). On a test phone with MIUI 14 (Android 12) it was off for a new install of this app. Its state on a HyperOS phone with Android 17 is not known.

These rules come from reading the platform source. One test agrees with the rule for a new activity: with the same delay of 7 s, Android took the start from the new activity and refused it from `onNewIntent` ("Tests on the emulator").

So the refusal is a race: during the attach, the app counts as in front for a short time, until the system moves it behind the keyguard. In 3 of the 24 locked plug-ins that went to the running `MainActivity` the start came after that. `onNewIntent` does not open the grace period of a new activity. The 6 starts from a created or rebuilt activity came in the first second of that period, and Android refused none of them.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **An attach screen that shows over the lock screen only after a refusal** | Each plug-in launches a new activity, so the 10 s grace period applies to the first start. If Android still refuses, the screen makes the app really in front, the state that every Android version from 12 to 17 allows. Shows nothing when Android takes the start at once. No new permission. | A short see-through moment over the lock screen on a refused plug-in (the clock and the notifications hide, the wallpaper shows). Xiaomi phones have their own switch for each app, "Show on Lock screen"; when it is off, the start stays refused. |
| MainActivity over the lock screen | No new activity. | Shows the app's screens, with the car's name and settings, over the lock screen, and lets anyone tap them. |
| Start the car link in the app process before the service | The car gets its first answers at once. | The link would run without a foreground service: no microphone or location type, no protection from the process freezer, and a second owner of the session. Not proven to keep the car serving the link. |
| Ask the user to turn off battery optimisation | A documented exemption. | A system dialog in setup, and Play policy limits the request to some app types. Does not fix a phone that never had it. |
| **Next option, not built:** link the car's Bluetooth to the app once, with `CompanionDeviceManager` | Two documented exemptions: background activity starts, and background service starts with `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND`. It does not use the lock screen, so Xiaomi's switch does not matter. | The user must link the car once in a system dialog, which is a new step in Setup. It does not give the microphone type by itself. Not tested. |
| Reset the USB link from the app, so the car starts again | Would fix any late start. | `UsbManager.setCurrentFunctions`, `resetUsbGadget` and `resetUsbPort` are system APIs that need `MANAGE_USB`. Closing and opening the accessory again reads 0 bytes (the drive of #158). |

How the notice "Plug the cable in again" shows (#218):

| Option | For | Against |
|--------|-----|---------|
| The quiet channel of the link service, `usb_link` (low importance) | Built first. No sound. | It only shows in the list of notifications. A driver with no picture in the car can miss it. |
| **The app's channel for notices that need the driver, `aa_needs_tap` (high importance)** | The notice drops down on the screen with a sound, like "Android Auto needs a tap". No new channel in the phone's settings. | A user who made this channel quiet does not hear the notice. |
| A new channel of high importance | The user can set it apart from the other notice. | One more entry in the phone's settings, for a notice that shows seldom. |

## Decision

1. A new activity, `CableAttachActivity`, gets the car's USB attach in place of `MainActivity`. It has no content, its own task, and no recents entry. Its theme is see-through with no window animation. It closes itself, so each plug-in launches a new instance.
2. A screen that Android restores starts nothing for the old plug-in in its saved intent. It waits for `onResume` before it closes, because Android gives a new plug-in to `onNewIntent` just before `onResume`. A screen that finishes in `onCreate` loses that event (`ActivityThread.performResumeActivity`). The rule is in `AttachEvents`.
3. It makes the cable start through `LinkServiceStarter` at once. When Android takes it, the screen opens Home, as the attach did before, and closes.
4. When Android refuses it, the screen calls `setShowWhenLocked(true)` and `setTurnScreenOn(true)` and makes the kept start again: when it resumes, when its window gets focus, and every 500 ms. When the start is made, it stays for 500 ms, so that the service goes to the foreground while the app is on top. Then it closes. It does not open Home while the phone is locked, because the lock screen is still hidden at that moment and Home would show on the locked phone. The decision is a pure function, `AttachStartPlan.next`.
5. After 3 s with no start, the screen stops asking and stays behind the lock screen. The start is made when the screen is in front after the unlock, as in #145. The screen must not close before that: Android put it in front, and Android can block Home when the app opens it in the background. While it waits, the screen checks every 0.5 s whether the start still waits and whether the phone is locked. This is one read in memory and one short call to the system. The phone is on the car's cable, and the wait ends at the unlock or at the unplug. At the unplug the screen closes, so the next plug-in launches a new instance.
6. The service may ask again for a refused microphone type while a screen of the app shows over the lock screen. Before, `MicTypeRetry` wanted an unlocked phone. The new condition is that Android counts the app as on top (`IMPORTANCE_FOREGROUND`). An activity behind the lock screen does not meet it, so it does not use up the one call.
7. `LockScreenAccess` reads Xiaomi's switch by reflection. The states are allowed, off, unknown and "not a Xiaomi phone". Any error gives unknown. The log has the state and the lock state at each plug-in. The app shows nothing about it yet: a hint is a visible change that needs its own approval.
8. The service intent carries the plug-in time (`EXTRA_ATTACHED_AT`). The service logs how long after the plug-in each cable start came. A start 3 s or more after it is late.
9. When the watchdog of the QDLink connection closes a late session before the car showed the picture, the service posts a notice once for the plug-in, on the channel of decision 10: "Plug the cable in again. The car stopped answering. Pull the cable out of the phone, then plug it in again." It goes away when the car shows the picture, when the cable is pulled, at a new start, and when the service stops. A failed read or write does not ask, because an unplug ends the session in the same way. The order of the two unplug events does not help: in the drive logs, the detach came before the end of the session in 41 of 70 unplugs with an open session, and on the test phone in none of 54. After the detach, nothing asks until the next start. The rule and its state are in `ReplugNotice`. A CarbitLink connection has no watchdog, so it never asks.
10. The notice uses the channel `aa_needs_tap`, so it pops up with a sound (#218). `AndroidAutoServer.driverChannel` is the one place that makes this channel. The notice is public, so a locked phone shows its text also when the user hides sensitive content. The text holds nothing private. The notification of the running connection stays on the quiet channel `usb_link`. The notice has no "Made by" line, because that line cut the title of the closed notice, and a driver must read the title at a glance.
11. The notice has a notification group of its own. Android 16 puts an app's notices that have no group into one group, from the second notice on. It marks each notice that joins as silent before it alerts (`NotificationManagerService.addAutogroupKeyLocked`). Without a group of its own, the notice made no sound and did not pop up when "Android Auto needs a tap" still showed.

## Consequences

- A plug-in that Android refuses on a locked phone starts in under a second, on the emulator (Android 16) and on the locked phone (Android 12, with "Show on Lock screen" on). Android 10 and 11 never refuse it, so nothing changes there.
- A plug-in that Android takes at once looks the same as before: Home comes to the front, behind the lock screen when the phone is locked.
- On a refused plug-in, the lock screen hides for a moment and the wallpaper shows. If the screen was off, it turns on.
- If the phone ignores the request to show over the lock screen, the app works as after #145: the start is made at the unlock. Home does not always open then, but the session runs. If the late start fails, the notice tells the driver to re-plug. On a Xiaomi phone this is the case after a refusal until the user turns the switch "Show on Lock screen" on.
- `MainActivity` does not handle a plug-in any more. So a restored Home never starts a car session, with or without a cable. If Android kills the app during a drive, the session starts again at the next plug-in.
- The car's time limit is still not known. The notice depends on the car's failure, not on a guess of the limit.
- The re-plug notice pops up with the phone's notification sound. The closed notice shows the title and the start of the text. A tap on its arrow shows the full text.
- When another notice of the app still shows, the pop-up is shorter: Android 16 groups the two after 3 s, and the pop-up ends.
- Android can hold the pop-up and the sound back. It does so for a short time after a restart of the phone (`AvalancheSuppressor`), and it lowers or drops the sound when an app posts several notices in a short time. The notice is then still in the list and on the lock screen.

## Tests on the emulator

Android 16, with a PIN and a made-up accessory. The 6 s, 8 s and 13 s cases and the saved plug-in screen ran before the wait of decision 5 was added. "Stopped for N s" means that the app process was stopped for N s after the plug-in event, to make Android refuse the start.

| Case | Result |
|---|---|
| Locked, start at once | Taken 20 to 45 ms after the plug-in, with the microphone type. |
| Locked, stopped for 13 s, screen on or off | Refused, then taken 14 to 44 ms after the screen asked to show over the lock screen, with the microphone type. The recording of the run with the screen on shows the lock screen, the wallpaper and the lock screen again, and no app screen. The run with the screen off has no recording. |
| Locked, stopped for 6 s or 8 s | Taken in the new app and in the old app. So these cases do not show that the new activity helps. The likely cause: Android still counted the screen of the stopped process. |
| Locked, the running app waits 7 s before the start, once each | The new app: taken, with the microphone type. The old app: refused. This is the fair comparison. |
| The app does not ask to show over the lock screen (test build, as on a phone that ignores the request), Home pressed before the lock | Refused for 3 s. One start, made at the unlock. Home did not open: 0.5 s after the start the phone still counted as locked, so the launcher stayed in front. |
| The same test build, the cable goes out while the screen waits, then a new plug-in | The screen was closed 3 s after the unplug. The new plug-in made one start at once. |
| App killed under a saved plug-in screen, then opened with no cable | New app: no service and no error. Old app: a session with no car, and an error. |
| The same, then a new plug-in | New app: one start. Old app: two starts. |

The re-plug notice (#218), on the same Android version. A test build played the steps of the service: a late start, then a session that the watchdog closed. The sound and the pop-up come from Android's own logs and from pictures of the screen.

| Case | Result |
|---|---|
| Unlocked, no other notice | Pops up with a sound. A second end of the session makes no new alert. |
| Unlocked, "Android Auto needs a tap" still shows, the notice has no group | No pop-up and no sound. Android's log: `PEEK suppressed: notification isSilent`. |
| The same, the notice has a group of its own | Pops up with a sound. |
| Unlocked, another notice of the app with default importance still shows | With no group: no pop-up and no sound. With a group of its own: pops up. The sound was held back, because the test had posted several notices in a short time. |
| Locked with a PIN, sensitive content hidden or shown | The lock screen shows the title and the start of the text, with a sound. A tap on the arrow shows the full text on the locked phone. |
| Locked, sensitive content hidden, "Android Auto needs a tap" also shows | The re-plug notice shows its title and text. The other notice, which is not public, shows only the app's name. |
| The cable goes out, or the car shows the picture | The notice goes away. |
| All cases | The notification of the running connection stays on `usb_link`, with low importance. |

In a first run, which started less than 2 minutes after the boot, no notice popped up. In the run of the table, the test waited for more than 2 minutes.

## Tests on a locked phone

Android 12 with MIUI 14, locked with a pattern, and a car simulator on the USB port. Nobody touched the phone. The build also had the changes of #141 and #204. "Frozen" means that the app process was stopped until 16 s after the plug-in, to make Android refuse the start.

| Case | "Show on Lock screen" | Result |
|---|---|---|
| Android had stopped the app, screen off | Off | Taken after 117 ms, with the microphone type. First picture on the car after 0.7 s. |
| The same | On | Taken after 143 ms, with the microphone type. First picture on the car after 1.2 s. |
| The app was running, 9 plug-ins | Off (6) and on (3) | Taken after 41 to 67 ms, with the microphone type each time. |
| The app was frozen | On | Refused. The screen showed over the lock screen, and the start was made 127 ms later, with the microphone type. First picture 0.7 s after the app ran again. |
| The app was frozen | Off | Refused 8 times in 3.2 s. The start then waited for the unlock, and was dropped at the unplug. |

## Open items that need a phone or a car

1. The unlock after a refused start on a Xiaomi phone with "Show on Lock screen" off. The emulator shows this case.
2. A start on the owner's locked phone (Android 17), in the car.
3. The state of Xiaomi's switch on a HyperOS phone, from the log line `show on the lock screen:`. Where the app tells the user to turn it on is a separate design.
4. The car's limit for a late start, from more drives with the new log line.
5. The re-plug notice on a real phone: the pop-up, the sound and the lock screen. The tests used the emulator with Android 16, and the drives use a phone with Android 17. The log line `re-plug notice shown` has the importance of the channel.

## Artifacts

- Issue #158, #145, #152, #218
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/CableAttachActivity.kt`
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/service/AttachStartPlan.kt`, `service/AttachEvents.kt`, `service/ReplugNotice.kt`, `service/LockScreenAccess.kt`, `service/MicTypeRetry.kt`, `service/LinkServiceStarter.kt`, `service/UsbLinkForegroundService.kt`, `aa/AndroidAutoServer.kt`
- `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/themes.xml`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/CableAttachManifestTest.kt`, `service/AttachStartPlanTest.kt`, `service/AttachEventsTest.kt`, `service/ReplugNoticeTest.kt`, `service/ReplugNoticeLookTest.kt`, `service/LockScreenAccessTest.kt`, `service/MicTypeRetryTest.kt`
- Platform source: `services/core/java/com/android/server/am/ActiveServices.java`, `services/core/java/com/android/server/wm/KeyguardController.java`, `services/core/java/com/android/server/wm/BackgroundLaunchProcessController.java`, `core/java/android/hardware/usb/UsbManager.java`, `core/java/android/app/ActivityThread.java`, `core/java/android/app/AppOpsManager.java`, `services/core/java/com/android/server/notification/GroupHelper.java`, `services/core/java/com/android/server/notification/NotificationManagerService.java`
