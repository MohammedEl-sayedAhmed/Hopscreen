# Wait for the phone's Bluetooth before the first message to the car

**Ticket**: #282
**Date**: 2027-01-01
**Status**: accepted as an experiment (PR for #282). Replaces [AgDR-0026](AgDR-0026-repair-music-after-late-bluetooth.md). **Not proven in a car.**

## Context

- The music goes from the phone to the car over the phone's Bluetooth. The car link goes over the cable.
- When the car's Bluetooth connects after AppStatus, the first message of the phone, the car stops the music a few seconds after each start (#131).
- AgDR-0026 sent AppStatus again in the open session. It said that the repair goes away when a drive shows that it does not work.

## Evidence

The drive logs of one car: 99 links until 31 December 2026, and the drives of 1 January 2027.

| What | What the logs show |
|---|---|
| Links with the fault's sign (`NeedAutoConnect` 0) | 14. In 11 of them, Bluetooth came up at the start of the link, 7 to 12 s after the first message. In 3, it dropped and came back in the middle of a drive. |
| AppStatus again | Sent 4 times. Once the music still stopped, two times in a row. Once no music played after it. Two times the logs do not show if it helped. |
| A new plug-in with Bluetooth already up | Helped each time. |
| `NeedAutoConnect` 1 after the 0 | Comes when the driver opens the QDLink page. It came in 6 links with no repair, and the music stayed broken. So it is no sign of a repair. |
| A late first message | Fine 5.7 s after the car opened the link. At 19.8 s, the car stopped the whole link (#158). Nothing is known between the two. |

**When both outputs came up.** A count over the drive logs found 12 links with the fault and a sound log. Both outputs were up after 4.7, 7.0, 8.3, 8.3, 8.5, 8.5, 8.8, 8.8, 8.9, 9.5, 9.9 and 12.0 s. That is 11 of 12 within 10 s, the last at 12.0 s. The logs count from the app's start of the link. That is at most about 0.6 s after the plug-in when Android takes the start at once.

In healthy links, the phone's hands-free output (SCO) was up before AppStatus.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Keep AppStatus again | No new risk | No proven success in 4 tries |
| Only the notice | Safe. The new plug-in helped each time. | The driver must do it by hand |
| **Hold the first message back until Bluetooth is up** | The car then sees the phone as after a new plug-in | Not proven. The car can also set up the sound when the cable goes in. A late first message can make the car stop the link (#158). |
| Open the accessory later | The phone is silent as well | The car may stop a link that nobody reads. The app could not read the car's messages in the wait. |

## Decision

**The wait.** Hold AppStatus back until the phone has both Bluetooth sound outputs, A2DP and SCO. The rules are in `BluetoothWait`, which has no clock and no Android types.

**The limit.** The first message goes out at the latest 12 s after the plug-in. The time counts from the plug-in and not from the moment the app opened the accessory. So a start that Android held back for 7 s waits at most 5 s more. 10 s would have no room for the links at 9.5 and 9.9 s. 12 s leaves 7.8 s before the known bad case of 19.8 s. 12 s is a cap. It is no safe value, because nothing is known between 5.7 s and 19.8 s.

**When it does not wait.**

| Case | Why |
|---|---|
| Both outputs are up | Nothing to wait for |
| Bluetooth is off | It will not come |
| No earlier link with a QDLink car had both outputs | The phone may not use the car's Bluetooth at all |
| The last 3 waits ended with no Bluetooth | The driver would wait for nothing at each start. A later link that has both outputs starts the waits again. Outputs that come later in the same link do not count, because they came too late for that wait. |
| The car stopped a link after a wait | It did not take the late message, as in #158. The app does not wait again on this phone, until the tester turns the switch off and on. |
| A CarbitLink car | The fault was seen only with QDLink |

**What counts as "the car stopped the link".** The watchdog closed the link, the car showed no picture, and the first message went out at most 60 s before. An unplug ends a link with a read or write error, so it does not count. The 60 s are there because a link can run for an hour with the QDLink page closed. When the car then turns off, that says nothing about the wait. The watchdogs need at most about 30 s for a car that stops at the start.

**During the wait**, the app reads the car's messages and writes nothing. Its answers stay in the queue behind AppStatus. The heartbeat and the watchdog start with AppStatus. Without that, the limit of 12 s for `CAR_INFO` would be over after a full wait.

**Android Auto starts after the wait, as before.** The app asks Android Auto for a picture in the shape of the car's screen, one time at the start of a session. The car tells its size only after AppStatus. The size is not stored, so an early start would ask for the wrong shape on the first link. It would also have no surface to draw on. So the map comes later by the length of the wait.

**The notices.** The notice for stopped music stays, with the rules of AgDR-0026. It starts to judge the music at the same moment as before. The notice of #158 now also comes for a link whose first message waited, because that message is late too.

**The switch.** "Wait for Bluetooth before connecting to the car" in Developer tools. It is on in preview builds and off in releases, until a drive shows a result. Turning it off and on again clears the stored refusal and the count of three. So a tester can try again without clearing the app's data. It has a new key, `wait_for_bluetooth`. An old choice for the repair of #233 was a choice for another thing, so it does not carry over, and the app removes it.

**What the phone stores.** Two yes or no values and a count. No address and no name of a device.

**The log.** Each line starts with `late bluetooth:`. One line says that the first message waits. One says how long it waited and why it stopped. When it does not wait, one line says why.

## Consequences

- **Nobody knows yet if the wait keeps the music.** Unit tests and the fake car show only the app's side. It works when a link that waited gets no `NeedAutoConnect` 0 and the music plays for more than 15 s.
- The phone shows the "connecting" state longer, and the picture comes up to 12 s later.
- A link in which Bluetooth needs 12.0 s, as in one of the 12, may still miss the cap.
- The outputs can belong to a headset, because the app does not read names or addresses. Then the app stops waiting too early or learns that the phone has outputs that are not the car's.
- A Bluetooth drop in the middle of a drive is not covered. The notice covers it.
- When a drive shows that the wait works, the switch can be on in releases too. When it does not, the wait goes away and the notices stay.

## Artifacts

- Issues #282, #131, #158 and #233
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/link/BluetoothWait.kt` and `LateBluetoothWatch.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/link/BluetoothWaitTest.kt`, `QdFirstMessageTest.kt` and `LateBluetoothSessionTest.kt`
- `tools/fake_car`, scenario `wait-bluetooth`
