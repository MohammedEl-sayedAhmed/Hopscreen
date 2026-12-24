# Hopscreen answers the car's voice button itself, when the owner turns it on

**Ticket**: #141
**Date**: 2026-12-24
**Status**: proposed. The owner picks the look of the setting before the merge. The test with a real Bluetooth press and the car test are open.

## Context

- The owner wants to press the voice button on the wheel and say "Call X", with the phone locked and untouched.
- The car sends no QDLink message for the button. It sends a Bluetooth hands-free request (`AT+BVRA=1`). Android's Bluetooth app then starts an activity with `ACTION_VOICE_COMMAND` and waits 5 seconds for a voice app to answer.
- On a phone with the Google app, that opens the assistant on the phone, not in Android Auto. When two apps answer the request, Android shows a chooser, and nobody can tap it on a locked phone.
- Android Auto opens its own assistant about 0.5 seconds after the head unit sends key code 84. The first half of #141 added that key.
- While Google's window is on top, Android mutes the microphone of Hopscreen. So the key does not help after Google's window opened.
- Android gives a foreground service the microphone only when the app has a visible screen. A link service that started on a locked phone has no microphone, and Android Auto then hears silence.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **Answer `ACTION_VOICE_COMMAND`, off by default** | Google's window never opens, so the microphone is not muted. One session, on the car screen. | One setup step: "Always" in Android's chooser. Does not work on a phone whose chooser has no "Always". |
| Answer it, on by default | No setting to find. | Each user with a Bluetooth headset would get a chooser at the first press after the update. |
| Let Google open, then send the key | No setup. | Tested: Android mutes our microphone while Google's window is on top. |
| Become the phone's assistant app | No chooser. | Hopscreen would replace the assistant for the whole phone. Android's Bluetooth app does not use that role for this request. |

## Decision

1. `VoiceCommandActivity` answers `ACTION_VOICE_COMMAND`. It shows nothing, has its own task and is not in the recent apps. The manifest disables it.
2. The setting "Voice button opens Android Auto" turns that component on and off. It has **no stored value**: the switch shows the state of the component, so the two cannot differ.
3. A press with an Android Auto session sends key 84. Nothing opens on the phone.
4. **A press while the link service has no microphone:** the activity shows over the lock screen and turns the screen on, asks the service for the microphone type, and then sends the key. It does this only in that case. After 1.5 seconds the key goes out in any case.
   - It asks when Android counts the app as the one on top. Behind the lock screen, the activity resumes, pauses and resumes again before its window shows, and Android refuses the microphone until then. So it looks each 50 ms, and one refusal in that gap does not end the press.
   - Android 14 and later refuse the microphone type at such a start, so the missing type is the sign.
   - Android 11 to 13 give the type but no sound. There the service remembers if it asked for the type with an app screen on top. If not, the press takes the same path. This rule comes from Android's documentation; a phone test is open.
5. **A press without a session** goes to the app that would get it without Hopscreen, with the same extras. With one other app, that app starts. With more, the phone's assistant app starts, and if that is not one of them, Android's chooser opens without Hopscreen in it. As in Android, only the apps with the highest priority count.
6. **Who wins** comes from `resolveActivity`. An activity that does not itself answer the request is the chooser, because phone makers use their own chooser. The setting looks again at each return to its screen:
   - Hopscreen wins: ready, no dialog.
   - The chooser wins: one dialog, "Choose Hopscreen, then Always". Its button makes the request with an extra of our own. The activity then only notes that Hopscreen was chosen.
   - The chooser still wins after the user chose Hopscreen: the setting goes off and says why. A chooser at each press is worse than no setting.
   - Another app is the saved choice: the dialog names it and opens its settings.
   - Closing the dialog without the choice turns the setting off.
7. At the start of each car session the log gets the apps that answer, by package name, and who wins. Android drops the saved choice when an app that answers is added. The session start changes nothing: a changed setting during a drive would be a surprise, and the setting screen asks for the choice again.
8. Hopscreen does not call `BluetoothHeadset.startVoiceRecognition`. So the car gets `ERROR` after 5 seconds, although the assistant runs. A car test shows if the car then plays a tone or shows a message. The call would open the car's hands-free sound link and move the sound path, so it needs its own test and its own decision.

## Security

- The activity is exported, because Android's Bluetooth app starts it. While the setting is on, any app on the phone can start it.
- Such an app can do two things: open the assistant in Android Auto, at most once a second, or make Hopscreen start the phone's own voice app. It can start that voice app by itself anyway.
- Only the action and the extras go on to the other app. Data, clip data, flags and URI grants of the sender do not. The target is always an app that answers the voice request.
- No data from the intent goes to the log.
- An app can send the extra of the setting. Then the activity closes. The mark that it leaves is used only by the setting, which clears it before each step.

## Consequences

- The normal headset button works as before when no Android Auto session runs. A default that the user saved earlier is gone, because Android drops it when Hopscreen starts to answer. The assistant app takes its place.
- During an Android Auto session, the voice button of a headset also opens the assistant in Android Auto.
- Xiaomi phones have their own switch, "Show on Lock screen" (app-op 10020), and it is off for a new app. Then the phone ignores the request to show over the lock screen. The key goes out after 1.5 seconds, Android Auto hears silence, and the log has "microphone no answer" with "visible=false". This matters only when the service has no microphone. With a microphone the activity shows nothing.
- **A chooser with no "Always".** Tested on a Xiaomi phone with MIUI 14 (Android 12): its app list for the voice request offers neither "Always" nor "Remember my choice", and only "Cancel" closes it. So the setup check there must end in "still asks": the setting goes off and says why. The emulator shows this end with "Just once"; the setting itself was not run on that phone.
- **Next step for such a phone, not built:** let Google open, put an opaque Hopscreen screen in front of it, and then send the key. In the same test, a real Bluetooth press opened Google and key 84 went out after it. With Google's window in front, Android Auto closed the microphone again after 0.5 seconds. With the Hopscreen screen in front, the microphone stayed open and was not silenced. To come to the front by itself, the app needs a permission from the user, so this needs its own decision.
- Checked on the same Xiaomi phone, unlocked, with a test program in place of the car. A real Bluetooth press, with Hopscreen chosen by hand in the app list, sent the key at once. Android Auto opened the microphone 0.73 seconds later, kept it open for 10 seconds, and it was not silenced. The car side got `ERROR` 5 seconds after the press, as point 8 says.
- Checked on the Android 16 emulator: each result of point 6; a press with no session, with the phone unlocked, locked with a PIN and the screen off, and with Hopscreen not running.
- Point 4 on the same emulator, behind a PIN with the screen off: in 4 of 4 presses the service got the microphone type, and the key went out 0.33 to 0.52 seconds after the start. The emulator has no Android Auto, so this test used a build with a made-up session. The start came from `adb`, because Android refuses `am` for the Bluetooth user id. A real Bluetooth press on a locked phone is open, and Android 13, 14 and 15 were not tested.

## Artifacts

- Issue #141
- `app/src/main/kotlin/.../voice/VoiceDecisions.kt`, `VoiceButton.kt`, `VoiceCommandActivity.kt`
- `app/src/main/kotlin/.../ui/VoiceButtonRow.kt`
- `app/src/main/kotlin/.../service/UsbLinkForegroundService.kt` (`microphone`, `addMicrophone`)
- `app/src/test/kotlin/.../voice/VoiceDecisionsTest.kt`
