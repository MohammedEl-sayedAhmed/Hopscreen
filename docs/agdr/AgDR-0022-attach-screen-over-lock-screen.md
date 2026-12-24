# Start the car session over the lock screen, and ask for a re-plug when the start came too late

**Ticket**: #158
**Date**: 2026-12-24
**Status**: proposed (branch for #158). Not tested in a car yet. The owner approves the look of the moment over the lock screen and the text of the notice.

## Context

- The car's USB attach starts an app activity. The activity starts the link service in the foreground. Android 12 and later refuse that start while the app is not in front (#145).
- Since #145 the app keeps a refused start and makes it when an app screen is in front, or when the phone is unlocked with one in front. In the drive of #158 that came 19.5 s after the plug-in. The car answered the first messages, took 3 video frames, and stopped reading. Each new session on the same plug-in read 0 bytes. Only a re-plug brought the picture back.
- The driver must not touch the phone while driving. "Unlock the phone" is not a fix.

## Evidence

Drive logs of 2026-12-05 to 2026-12-24, one phone (Android 17), one QDLink car.

| Question | Result |
|---|---|
| Plug-ins with the phone locked (the attach activity resumed and paused again within 60 ms) | 24 |
| Starts that Android refused | 3: the crash of #145, the drive of #158, and one on 2026-12-22 |
| Phone state in the two refusals that the app logged | `locked=true screenOn=true importance=325` (`IMPORTANCE_TOP_SLEEPING`) |
| What the 21 taken starts had in common with the refused ones | The same: locked, screen on (the charger turns it on), no service running, the start made before `onStart`. No Bluetooth broadcast reached the app, and the app was never exempt from battery optimisation. |
| How the attach reached the app in the 23 locked plug-ins with a full log | 22 times `onNewIntent` to the running `MainActivity` (`singleTask`), including both logged refusals. 1 time a new `MainActivity`. |
| Late starts that the car took | 1: made 5.5 s after the plug-in. The car showed the picture 0.4 s later. |
| Late starts that the car lost | 1: made 19.5 s after the plug-in. |

The rule for a foreground service start from the background, in the platform source (`ActiveServices.shouldAllowFgsWhileInUsePermissionLocked` and `shouldAllowFgsStartForegroundNoBindingCheckLocked`):

- The start is allowed when the app's process state is `TOP` or better, when the app has a visible window, when the app has an activity in a visible task, or in the 5 s after its last activity became invisible.
- The start is also allowed in the 10 s after the system launched a new activity of the app, while app switches are allowed (`BackgroundLaunchProcessController`, the grace period). Only a new activity counts (`ActivityTaskSupervisor.realStartActivityLocked` sets the launch time). `onNewIntent` to a running activity does not.
- Other exemptions: battery optimisation turned off for the app, a companion device association with `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND` or `REQUEST_COMPANION_RUN_IN_BACKGROUND`, a temporary allowlist (a Bluetooth broadcast that needs `BLUETOOTH_CONNECT` gives one), and `SYSTEM_ALERT_WINDOW`, which needs a visible overlay window from Android 15.
- Behind the lock screen, the top activity's process is `TOP_SLEEPING`, which none of the rules allow. The keyguard's sleep token makes the display sleep while the keyguard is showing and not occluded.
- An activity that can show when locked (`setShowWhenLocked`) occludes the keyguard (`KeyguardController`). The display then does not sleep, the activity is visible, and its process is `TOP`. A see-through occluding activity shows the wallpaper behind it. `setTurnScreenOn` turns a screen that is off on when such an activity shows.

So the refusal is a race: during the attach, the app counts as in front for a short time, until the system moves it behind the keyguard. In 3 of 24 locked plug-ins the start came after that. The attach went to the running `MainActivity`, so the grace period of a new activity did not help.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **An attach screen that shows over the lock screen only after a refusal** | Each plug-in launches a new activity, so the 10 s grace period applies to the first start. If Android still refuses, the screen makes the app really in front, the state that every Android version from 12 to 17 allows. Shows nothing when Android takes the start at once. No new permission. | A short see-through moment over the lock screen on a refused plug-in (the clock and the notifications hide, the wallpaper shows). Some phone makers have their own "show on lock screen" switch per app; when it is off, the start stays refused. |
| MainActivity over the lock screen | No new activity. | Shows the app's screens, with the car's name and settings, over the lock screen, and lets anyone tap them. |
| Start the car link in the app process before the service | The car gets its first answers at once. | The link would run without a foreground service: no microphone or location type, no protection from the process freezer, and a second owner of the session. Not proven to keep the car serving the link. |
| Ask the user to turn off battery optimisation | A documented exemption. | A system dialog in setup, and Play policy limits the request to some app types. Does not fix a phone that never had it. |
| A companion device association | A documented exemption. | Needs Bluetooth or Wi-Fi pairing with the car in a system dialog; the QDLink car is a USB host. |
| Reset the USB link from the app, so the car starts again | Would fix any late start. | `UsbManager.setCurrentFunctions`, `resetUsbGadget` and `resetUsbPort` are system APIs that need `MANAGE_USB`. Closing and opening the accessory again reads 0 bytes (the drive of #158). |

## Decision

1. A new activity, `CableAttachActivity`, gets the car's USB attach in place of `MainActivity`. It has no content, its own task, and no recents entry. Its theme is see-through with no window animation. It closes itself, so each plug-in launches a new instance.
2. It makes the cable start through `LinkServiceStarter` at once. When Android takes it, the screen opens Home, as the attach did before, and closes.
3. When Android refuses it, the screen calls `setShowWhenLocked(true)` and `setTurnScreenOn(true)` and makes the kept start again: when it resumes, when its window gets focus, and every 500 ms. It closes and opens Home when the start is made. After 3 s it closes anyway; the kept start then waits for the unlock, as in #145. The decision is a pure function, `AttachStartPlan.next`.
4. The service intent carries the plug-in time (`EXTRA_ATTACHED_AT`). The service logs how long after the plug-in each cable start came. A start 3 s or more after it is late.
5. When a late session ends with a transport failure (a read or write failure, or a watchdog) before the car showed the picture, the service posts a notice once for the plug-in: "Plug the cable in again. The car stopped answering. Pull the cable out of the phone, then plug it in again." It goes away when the car shows the picture, when the cable is pulled, at a new start, and when the service stops. The decision is a pure function, `ReplugNotice.shouldAsk`.
6. The notice uses the link service's channel (low importance), like "Open Hopscreen to reconnect". It does not pop up.

## Consequences

- A plug-in that Android refused before is expected to start in under a second on stock Android 12 to 17. This is not tested on a phone yet. Android 10 and 11 never refuse it, so nothing changes there.
- A plug-in that Android takes at once looks the same as before: Home comes to the front, behind the lock screen when the phone is locked.
- On a refused plug-in, the lock screen hides for about half a second and the wallpaper shows. If the screen was off, it turns on.
- If a phone maker blocks the screen over the lock screen, the app works as after #145, and the notice tells the driver to re-plug when the late start fails.
- The car's time limit is still not known. The notice depends on the car's failure, not on a guess of the limit.
- The re-plug notice does not pop up. A heads-up notice needs a channel of high importance: a new setting that the owner must approve.

## Open items that need a phone or a car

1. A phone with Android 12 and MIUI, with the fake car and its late-answer scenario: is the start made at once, or over the lock screen, or does MIUI's "Show on lock screen" switch block it? Check the log lines `attach screen:` and `cable session start ... after the plug-in`.
2. The owner's phone (Android 17): the same, in the car.
3. Does the screen over the lock screen need the phone's own "Show on lock screen" permission on HyperOS? If yes, Setup must ask for it (a new design).
4. The car's limit for a late start, from more drives with the new log line.

## Artifacts

- Issue #158, #145, #152
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/CableAttachActivity.kt`
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/service/AttachStartPlan.kt`, `service/ReplugNotice.kt`, `service/LinkServiceStarter.kt`, `service/UsbLinkForegroundService.kt`
- `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/themes.xml`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/CableAttachManifestTest.kt`, `service/AttachStartPlanTest.kt`, `service/ReplugNoticeTest.kt`
- Platform source: `services/core/java/com/android/server/am/ActiveServices.java`, `services/core/java/com/android/server/wm/KeyguardController.java`, `services/core/java/com/android/server/wm/BackgroundLaunchProcessController.java`, `core/java/android/hardware/usb/UsbManager.java`
