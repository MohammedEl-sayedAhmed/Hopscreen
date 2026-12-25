# Send the voice key when the phone's assistant stops early on a locked phone

**Ticket**: #204
**Date**: 2026-12-24
**Status**: accepted (PR for #204). A car test is still open.

## Context

- The phone is locked and linked to the car. The driver says "Hey Google". The phone's own assistant can take the request, stop after about 2 s, and give Android Auto nothing. The car screen shows nothing.
- Hopscreen can start Android Auto's assistant itself with key code 84 (#141). On a phone with Android 12, Android Auto asked for the microphone 0.25 to 0.92 s after the key (21 keys on 2026-12-24, debug builds of #141 and #204).
- While the phone's assistant shows, Android mutes Hopscreen's microphone. So the key must wait until that assistant ended.
- From Android 16 QPR2 on, the audio mode `MODE_ASSISTANT_CONVERSATION` (7) tells every app that an assistant talks. A listener needs no permission.

## Evidence

The drive logs of 2026-12-05 to 2026-12-24 hold 15 starts of this mode, all on one phone with Android 17. 12 come from build 1.0.2-preview.7 (548a5d3). 3 come from build 1.1.0 (84f3188), and one of these is the failure. Both builds are older than the rescue. The times below are from these logs.

| Case | What the logs show |
|---|---|
| The failure, once | Phone locked. The mode lasted 2.1 s. Android Auto sent no microphone request, and the last one was minutes old. |
| Android Auto listens | The mode and the microphone request came within 0.15 s of each other. In three cases the request came first. |
| Android Auto speaks its answer | The mode is on again, with **no** new microphone request. One such time on a locked phone lasted 2.7 s and started 3.5 s after the last request. Another one started 11 s after it. |
| The end of the mode | A new start or a microphone request followed at most 62 ms after an end, when one followed at once. |

A replay of these logs through the rules gives one key, at the failure. Without rule 4 below it gives two: the second one falls into a spoken answer of Android Auto.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **Send the key after the phone's assistant ended early** | Needs no setup. Android does not mute the microphone for an assistant that is gone. | The driver must say the request again. |
| Send the key as soon as the mode starts without a microphone request | Faster | Android mutes Hopscreen's microphone while the phone's assistant shows. Two assistants run at once. |
| Only log it | No risk | The driver still has no voice. |
| Before Android 16 QPR2: use another app's recording with the voice recognition source as the sign | Covers old phones | Not clearly safe, see below. |

## Decision

After each end of the mode, wait 400 ms. Then send key code 84 once, only when all of these are true:

1. The phone is locked, at the start and now.
2. The phone's assistant ran less than 4 s.
3. Android Auto sent no microphone request since the start.
4. Android Auto sent no microphone request in the 30 s before the start. The ticket did not have this rule. The replay showed the need for it.
5. There is no phone call: the audio mode is normal, and Android Auto reports no call. Android Auto also reports a call that rings silently.
6. Android Auto sent video on this connection, and the car showed the picture (`carShowsPicture`, AgDR-0014).
7. The last voice key, from any source, is more than 10 s old.

If the phone's assistant starts again in the 400 ms, the old start is closed without a key, and the new one counts.

**Why 400 ms.** It is more than 6 times the longest gap of 62 ms in the logs. It also gives the assistant's window time to close. Android Auto then needs 0.25 to 0.92 s more to ask for the microphone (see Context). No log shows when the window is really gone, so the car test must check `silenced=` in the microphone log.

**Before Android 16 QPR2: do nothing.** Another app's recording is visible there, but not which app it is. No source shows what Google's app records when it checks a possible "Hey Google" and rejects it. If that check uses the voice recognition source, each false detection would open the assistant with nobody asking. Voice typing in another app looks the same.

**The log.** Each start of the phone's assistant gives one line, on locked and unlocked phones: how long it ran, the lock state, and what Hopscreen did and why.

The rules are in `LockedAssistantRules`, which has no clock and no Android types.

## Phone test

One Xiaomi phone with Android 12 (MIUI 14) and a pattern lock, build 49206b7, a car simulator on the USB port and a real Android Auto session. This Android has no mode for the assistant, so the debug trigger played its start and end. Nobody touched the phone.

| Case | Result |
|---|---|
| Locked, the assistant ran 2.0 s | The voice key went out. Android Auto asked for the microphone 0.47 s later, and Android never silenced it. |
| Locked, the assistant ran 5.0 s | "nothing sent, it did not stop early" |
| Locked, again soon after the first case | "nothing sent, Android Auto used the microphone 19316 ms before the start" |
| Unlocked | "nothing sent, the phone is not locked" |

Not tested yet: a real "Hey Google" that stops by itself, and a real car. So the test does not show that the window of a real assistant is gone after 400 ms.

## Consequences

- **The worst case of a wrong trigger:** Android Auto's assistant opens on the car screen with nobody asking. It pauses the music, listens for a few seconds, and can react to what people in the car say. That can include a call or a message, if the talk sounds like such a request. The 10 s rule stops a quick repeat.
- **The most likely wrong trigger:** the phone's own assistant does a short request on the locked phone in less than 4 s, and stops as it should. The logs hold no such case. Its sign is the same as the sign of the failure.
- The driver must say the request again after the tone. Hopscreen cannot pass on the first words.
- A failed try inside the 30 s of rule 4 is not rescued. The driver can say "Hey Google" again after that time.
- A car without QDLink counts as showing the picture only after the first touch. Before it, no key goes out.
- A link service without a microphone still gets the key. The assistant then opens and hears nothing. Since AgDR-0022, a start on a locked phone normally has the microphone.
- The wheel button (AgDR-0023) and the rescue share one `AssistantKey`, so rule 7 counts a key from the wheel too.
- Hopscreen answers the wheel button only while Android Auto is connected in a car session, and it never passes a press on. When it does not answer, a press can start the phone's own assistant. If that one stops early on a locked phone, the same seven rules decide. With no picture on the car, no key goes out.
- An unlocked phone behaves as before. It only gets the log line.

## Artifacts

- Issues #204, #141 and #158
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/aa/LockedAssistant.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/aa/LockedAssistantRulesTest.kt`
- `app/src/debug/kotlin/io/github/mohammedelsayedahmed/hopscreen/aa/LockedAssistantReceiver.kt`: a debug-only trigger from adb
