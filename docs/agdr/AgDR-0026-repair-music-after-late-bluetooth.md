# Send AppStatus again when the car's Bluetooth connects late

**Ticket**: #233
**Date**: 2026-12-28
**Status**: replaced by [AgDR-0038](AgDR-0038-wait-for-bluetooth.md) (#282). In four tries, the repair has no proven success. The notice and its rules stay.

## Context

- The music goes from the phone to the car over the phone's own Bluetooth. The car link goes over the cable.
- When the car's Bluetooth music link (A2DP) comes up after the cable, the car stops the music a few seconds after each start (#131). It does so until the driver pulls the cable and plugs it in again.
- The car seems to set up the phone's music when it gets AppStatus, the first message of the phone. This is a guess from the logs. The car's program is not known.

## Evidence

The drive logs from 10 December 2026 on hold 73 QDLink links, all with one car. Older logs do not have the line with the car's Bluetooth values, so they are not counted. 11 links have a `NeedAutoConnect` 0. Of the 62 others, 55 have only 1, and 7 have no `BT_ADDR`. The state of the music is in the log of 57 of the 62.

| What | What the logs show |
|---|---|
| The sign | A2DP and the hands-free output (SCO) both came up inside an open link 11 times. In all 11, the car sent `NeedAutoConnect` 0, at most 1.2 s before or after A2DP. In 5 more links, only A2DP came up, 0.9 to 1.3 s after the link opened. The car sent 1, and the music was normal. The other 57 links have no 0. |
| The fault | In 10 of these 11 links, the car stopped the music by itself. The longest run after a 0 was 4.7 s. In the other link, a call was on and no music played. |
| Two AppStatus blocks | Two times, the app opened the accessory twice within 24 ms. The car answered both AppStatus blocks with all its start messages. |
| A stuck link | One time, the app opened the accessory again on a link that got no answers. The car sent nothing. Only a new plug-in helped. |

So a late A2DP alone is not enough, and the code checks both signs: A2DP and the 0.

No log shows an AppStatus in the middle of a healthy session.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Only a notice | Safe. The new plug-in worked each time in the logs. | The driver must do it by hand, in each drive with a late Bluetooth connection. |
| **AppStatus again in the open session, and the notice** | One message of 512 bytes. The link and Android Auto stay open. The notice covers the case that it does not help. | Not proven. The car can answer in a way that no log shows. |
| Close and open the USB link | Nearer to a new plug-in | The picture stops. On a stuck link it got no answer. It is also not proven. |
| Hold the first AppStatus back until Bluetooth is up | Removes the cause, if the guess is right | A driver with no car Bluetooth waits for nothing. A late first message can make the car stop the whole link (#158). |

## Decision

**The repair.** Send AppStatus one more time in the open session, 1 s after both of these events: A2DP came up, and the car sent `NeedAutoConnect` 0. Either one can be first. Each new A2DP connection needs its own 0. An output that was there when the link opened does not count. During a call or while the assistant talks, wait for the end.

**The switch.** "Repair music after a late Bluetooth connection" in Developer tools. It is on in preview builds and off in releases, until a drive shows that the repair works.

**The notice.** When the music still stops by itself, ask the driver to plug the cable in again, at most one time for each plug-in. It does not depend on the switch. It uses the channel, the group and the ID of the notice of #158, so the two can never show together.

**What counts as a stop by itself.** The first version of the ticket had three conditions: the music stops at most 12 s after its start, with no new touch on the car's screen between, and with no call. The logs show that a healthy car does this too, in 46 of the 62 links without a 0. After a repair that works, the link should look like these. So the notice would often be wrong. Four more conditions follow from the logs:

| Condition | Why |
|---|---|
| The music stays stopped for 2 s | Between two songs, Android Auto reports STOPPED and then PLAYING. After a run of 12 s or less, that took at most 1.6 s, with one exception at the start of a link. After longer runs, it took more than 2 s in 11 of 327 cases. Such a run is too long to count as a stop by the car. |
| The assistant does not talk | It pauses the music, as a call does. The app sees the assistant only on Android 16 QPR2 and later. |
| The car shows the picture | A healthy car also pauses the music before its QDLink page is open. |
| The music started 5 s or more after the repair time | At a normal start, the car can pause the first run too. In 7 of the 62 links, it did so for 2 s or longer with the QDLink page open. These pauses came 4.3 to 4.7 s after the link opened. In one more link, the pause came at 5.3 s and lasted 0.9 s. The second AppStatus can cause the same. |

A new song after STOPPED goes on with the same run when it starts in less than 2 s. So a driver who pauses just after a song change does not look like the car. After PAUSED, a new run starts.

The repair time is the moment when AppStatus went out again. With the switch off, it is the moment when it would have.

A replay of the logs through the real rule class shows this:

- **The 62 links without a 0**, as if the repair ran at their start: 2 would give a notice.
- **The 11 links with a 0:** AppStatus goes out one time in 10 of them. In the other one, a call was on until the end. 7 links give the notice, and all 7 have the fault.
- **The 4 links with a 0 and no notice:** in one, the only stop came before the QDLink page was open. In one, the driver pulled the cable less than 2 s after the stop. In two, no music started after the repair time. One of these is the link with the call.

The rules are in `LateBluetooth`, which has no clock and no Android types.

**The log.** Each step gives one line that starts with `late bluetooth:`. It shows why AppStatus went out, whether the car repeated its start messages, and whether the music then played for 15 s or stopped by itself. A stop that does not count is logged with its reason, when the music ran for less than 15 s.

**Repeated start messages.** The app takes them in an open session:

- The encoder stays when the video values are the same. With other values, the app releases the old one first.
- Android Auto goes on in the same session.
- The codec config and a key frame go first after `VIDEO_CTRL`.
- The usage counts see one session and one car.

One fault was fixed on the way: an encoder that failed to start was not released, and the session kept its released predecessor.

## Consequences

- **Nobody knows yet if the repair works.** Unit tests and the replay cover the rules and the app's side. Only a drive can show what the car does. Search the log for `late bluetooth:`.
- **The worst case:** the car takes the second AppStatus badly and the picture stops. The watchdogs of the link then start it again, as after any other loss. The switch turns the repair off.
- A driver who pauses the music on the phone or on the steering wheel in its first 12 s can get a wrong notice, at most one for each plug-in. The app cannot see who paused.
- Before Android 16 QPR2, the app cannot see the assistant. When the assistant pauses the music in its first 12 s, the driver can get a wrong notice. The repair also does not wait for the end of the talk.
- The driver learns of the fault only after the music stopped with the QDLink page open.
- All numbers come from one car. Another car can send other values in `BT_ADDR`. Then nothing changes for it.
- When a drive shows that the repair works, the switch can be on in releases too. When it does not, the repair goes away and the notice stays.

## Artifacts

- Issues #233, #131, #158 and #218
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/link/LateBluetooth.kt` and `LateBluetoothWatch.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/link/LateBluetoothTest.kt` and `LateBluetoothSessionTest.kt`
- `tools/fake_car`, scenario `late-bluetooth`
