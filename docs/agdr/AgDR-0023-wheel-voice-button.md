# Hopscreen answers the car's voice button during a car session, when the user turns it on

**Ticket**: #141
**Date**: 2026-12-24
**Status**: accepted. The owner approved the look of the setting on 2026-12-25. Still open: a test in a real car, Android 13 to 15, Android 17, and the setting on a phone whose chooser has no "Always".

## Context

- The owner wants to press the voice button on the wheel and say "Call X", with the phone locked and untouched.
- The car logs show no QDLink message for the button.
- **Assumption:** the car sends the button over Bluetooth, as a hands-free request (`AT+BVRA=1`). No real car has shown this yet: all presses in the tests came from a test program in place of the car, or from `adb`. The whole decision depends on it.
- For such a request, Android's Bluetooth app starts an activity with `ACTION_VOICE_COMMAND` and waits 5 seconds for a voice app to answer.
- On a phone with the Google app, that opens the assistant on the phone, not in Android Auto. When two apps answer the request, Android shows a chooser, and nobody can tap it on a locked phone.
- Android Auto opens its own assistant about 0.5 seconds after the head unit sends key code 84. The first half of #141 added that key.
- While Google's window is on top, Android mutes the microphone of Hopscreen. So the key does not help after Google's window opened.
- Another app cannot give the request back to Google. On a Xiaomi phone with MIUI 14 (Android 12), Android accepted the hand-over but nothing opened. The Google app 17.80 refused it: "Caller ... (THIRD_PARTY) is not authorized for action: android.intent.action.VOICE_COMMAND".
- Android gives a foreground service the microphone only when the app has a visible screen. A link service that started on a locked phone has no microphone, and Android Auto then hears silence.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **Answer `ACTION_VOICE_COMMAND` only during a car session, off by default** | Google's window never opens, so the microphone is not muted. One session, on the car screen. Outside a session Hopscreen does not answer. | One setup step: "Always" in Android's chooser. A phone with two or more other voice apps can have only one saved choice (see Consequences). Does not work on a phone whose chooser has no "Always". The component goes on and off with the car link. |
| Answer it always, and give a press without a session to the phone's voice app | The component changes only with the setting. | Google refuses the hand-over (see Context). Each press without a session would be lost, also with a normal headset. |
| Answer it, with the setting on by default | No setting to find. | Each user with a Bluetooth headset would get a chooser at the first press after the update. |
| Let Google open, then send the key | No setup. | Tested: Android mutes our microphone while Google's window is on top. |
| Become the phone's assistant app | No chooser. | Hopscreen would replace the assistant for the whole phone. Android's Bluetooth app does not use that role for this request. |

## Decision

1. `VoiceCommandActivity` answers `ACTION_VOICE_COMMAND`. It shows nothing, has its own task and is not in the recent apps. The manifest disables it.
2. The setting "Voice button opens Android Auto" is a stored value, off by default, and the switch shows it. The component of the activity is a second thing, and it is on only at these times:
   - **During a car session**, when the setting is on: from the moment Android Auto is connected until the car link ends. A reconnect of Android Auto inside one link does not switch it.
   - **During the setup step** on the setting's screen: from the dialog until the user leaves the screen. Android's chooser is a sheet over that screen, so the step goes on under it.

   At the start of the app's process it goes off, because a crash can leave it on. Each change uses `DONT_KILL_APP`. The rule is `VoiceSwitch` in `VoiceDecisions.kt`, with no Android in it.
3. A press with an Android Auto session sends key 84. Nothing opens on the phone.
4. **A press while the link service has no microphone:** the activity shows over the lock screen and turns the screen on, asks the service for the microphone type, and then sends the key. It does this only in that case. After 1.5 seconds the key goes out in any case.
   - **Not when the phone cannot show it.** On a Xiaomi phone whose "Show on Lock screen" is off, a locked phone or a dark screen never shows the activity. Then the key goes out at once, and the log has the reason. If the state of that switch is unknown, the press takes the normal path.
   - It asks when Android counts the app as the one on top. Behind the lock screen, the activity resumes, pauses and resumes again before its window shows, and Android refuses the microphone until then. So it looks each 50 ms, and one refusal in that gap does not end the press.
   - Android 14 and later refuse the microphone type at such a start, so the missing type is the sign.
   - Android 11 to 13 give the type but no sound. There the service remembers if it asked for the type with an app screen on top. If not, the press takes the same path. This rule comes from Android's documentation. On the tested Android 12 phone the microphone also worked without that step (see Consequences), but one phone is not enough to drop it.
5. **A press without a session** can come in a gap of Android Auto or after a crash. The activity turns its component off, logs this and closes. This press is lost, and the next one goes to the phone's other voice apps. When Android Auto connects again in the same link, the component goes on again. The same happens to a press in the moment before Android Auto opens its channel for keys: only that press is lost.
6. **Who wins** comes from `resolveActivity`. An activity that does not itself answer the request is the chooser, because phone makers use their own chooser. It never asks for disabled components: Android compares the apps it finds with those at the time of "Always", and drops the saved choice when they differ. The setting looks again at each return to its screen. For that look the component goes on, and without a session it goes off again:
   - Hopscreen wins: ready, no dialog.
   - The chooser wins: one dialog, "Choose Hopscreen, then Always". Its button makes the request with an extra of our own. The activity then only notes that Hopscreen was chosen.
   - The chooser still wins after the user chose Hopscreen: the setting goes off and says why. A chooser at each press is worse than no setting.
   - Another app is the saved choice: the dialog names it and opens its settings.
   - Closing the dialog without the choice turns the setting off.
7. **When Android Auto connects in a car link,** the component goes on and Hopscreen looks who wins. If Hopscreen does not win, the component goes off again for this link. Then a press goes to the phone's other voice apps. With one such app, or with one of them as the saved choice, that app opens. With two or more and no saved choice, Android shows its app list, as it does without Hopscreen, and nobody can tap it on a locked phone. The log gets who answers and who wins, but only the kind of each: Hopscreen, Google, the app list or another app. The setting stays on, and its screen asks for the choice again.
   - With two or more other voice apps, the user can save one of them with "Always" while Hopscreen is off. If Hopscreen then starts to answer, Android drops that choice. So Hopscreen looks first, and in this case it stays off. The setting's screen names the other app. The same look comes first when the user turns the setting on during a car session.
8. Hopscreen does not call `BluetoothHeadset.startVoiceRecognition`. So the car gets `ERROR` after 5 seconds, although the assistant runs. A car test shows if the car then plays a tone or shows a message. The call would open the car's hands-free sound link and move the sound path, so it needs its own test and its own decision.

## Security

- The activity is exported, because Android's Bluetooth app starts it. Any app on the phone can start it, but only while its component is on: during a car session or the setup step.
- Such an app can open the assistant in Android Auto, at most once a second. When the service has no microphone, its start can also turn the screen on and put an empty screen over the lock screen, for up to 1.5 seconds. Without a session it can only make Hopscreen stop answering until Android Auto connects again. The activity starts no other app.
- The activity does not refuse any sender. It only logs if Android's Bluetooth app started it: yes, no or unknown.
  - The sender comes from `Activity.getReferrer()`. A sender can write another name in two extras, so a request with one of them counts as unknown. By Android's source, Android 11 and later check that the name belongs to the sender. Android 10 does not.
  - Newer Android versions hide a sender that Hopscreen cannot see. Then the log says unknown.
  - A real press in a car must show the answer first. Then we can decide if other senders are refused.
  - `getLaunchedFromUid()` is no help: it exists only from Android 14 on, and gives `INVALID_UID` unless the sender shares its identity.
- No other data about the sender or the intent goes to the log.
- An app can send the extra of the setting. Then the activity closes. The mark that it leaves is used only by the setting, which clears it before each step.

## Consequences

- Outside a car session Hopscreen does not answer. On a phone with one other voice app, the button of a headset opens that app, as without Hopscreen.
- **Limit: a phone with two or more other voice apps, one of them the saved choice.** The setup needs that choice cleared. After it, the button of a normal headset asks which app to open, outside the car. If the user saves the other app again, Hopscreen stays off in the next drive. So this user can have only one of the two. The setting's dialog about the other app says so.
- The first press after a crash, or in a gap of Android Auto, does nothing.
- **Limit: a new voice app.** Hopscreen is the saved choice, and the user installs a second other voice app. Then Android no longer uses the saved choice, and Hopscreen stays off in the next drive. The next press on the wheel opens Android's app list, also on a locked phone. This lasts until the user makes the choice again on the setting's screen. On the Android 16 emulator, removing the new app did not bring the choice back (one test).
- During an Android Auto session, the voice button of a headset also opens the assistant in Android Auto.
- Xiaomi phones have their own switch, "Show on Lock screen" (app-op 10020), and it is off for a new app. Then the phone ignores the request to show over the lock screen. This matters only when the service has no microphone. Point 4 then sends the key at once. On Android 14 and later we expect that Android Auto hears silence in that case; no such phone was tested.
- Checked on a Xiaomi phone with MIUI 14 (Android 12), locked, with Hopscreen as the saved choice, one real Bluetooth press each, with the build before the last change of point 4. The table has the time from the press to the open microphone. In all four, the microphone stayed open for about 10 seconds and was not silenced.

  | "Show on Lock screen" | Screen on | Screen off |
  |---|---|---|
  | On | 0.9 s (microphone type added after 159 ms) | 1.2 s (after 257 ms) |
  | Off | 2.3 s (no answer after 1509 ms, `visible=false`) | 2.0 s (no answer after 1510 ms) |

  With the switch off, the press waited 1.5 seconds for a screen that never showed, and the microphone worked anyway. So point 4 does not wait there now.
- The same presses with that change, one run each. The microphone was not silenced in any of them.
  - Switch off: 1.02 seconds with the screen off (open for 10.4 seconds), and 0.62 seconds with the screen on (open for 10.2 seconds). The key went out at once.
  - Switch on, screen off: 1.13 seconds, open for 10.1 seconds. The microphone type was added after 250 ms.
- Checked on the same phone, locked, with Google as the saved choice among two other apps. The press woke the phone and opened Gemini on the phone. Android Auto asked for no microphone, and Hopscreen stayed off in the session, as point 7 says.
- **A chooser with no "Always".** Tested on a Xiaomi phone with MIUI 14 (Android 12): its app list for the voice request offers neither "Always" nor "Remember my choice", and only "Cancel" closes it. So the setup check there must end in "still asks": the setting goes off and says why. The emulator shows this end with "Just once"; the setting itself was not run on that phone.
- **Next step for such a phone, not built:** let Google open, put an opaque Hopscreen screen in front of it, and then send the key. In the same test, a real Bluetooth press opened Google and key 84 went out after it. With Google's window in front, Android Auto closed the microphone again after 0.5 seconds. With the Hopscreen screen in front, the microphone stayed open and was not silenced. To come to the front by itself, the app needs a permission from the user, so this needs its own decision.
- Checked on the same Xiaomi phone, unlocked, with a test program in place of the car. A real Bluetooth press, with Hopscreen chosen by hand in the app list, sent the key at once. Android Auto opened the microphone 0.73 seconds later, kept it open for 10 seconds, and it was not silenced. The car side got `ERROR` 5 seconds after the press, as point 8 says.
- Checked on the same phone with Hopscreen as the saved choice. That phone's list cannot save it, so a small shell helper did, as "Always" does. A real Bluetooth press, unlocked, sent the key after 55 ms. The microphone opened 0.63 seconds after the press, stayed open for 10.5 seconds, and was not silenced. Nobody touched the phone.
- The switch of the component in a real Android Auto session, on the same phone: on, off and on took 8, 7 and 7 ms, and Android saw each change at once. The app process stayed. Android Auto did not reconnect, and the longest gap in the picture was 0.133 seconds. After the switches, key 84 opened the microphone as before.
- The saved choice stays when the component goes off and on: 3 of 3 on that phone, with two other voice apps, and 3 of 3 on the Android 16 emulator. On that emulator it also stayed after a restart of the phone and after an update of Hopscreen, both with the component off (one run each). An update of the Google app was not tested.
- Checked on the Android 16 emulator, with a stand-in for the Android Auto session: each result of point 6, and the component after each of these steps.
  - It goes on with the session and off with the link. It goes off when the user leaves the setup step.
  - After a press in a gap it is off, and it goes on when the session comes back. After the process was killed in a session, one press is lost, and the next one opens Google.
  - With no saved choice, or with Google saved among two other apps, it stays off in a session, and Google keeps the saved choice.
- Point 4 on the same emulator, behind a PIN with the screen off: in 6 of 6 presses the service got the microphone type, and the key went out after the start in 0.33, 0.52, 0.37, 0.34, 0.29 and 0.28 seconds. The last two used a build with the changes of #158, and there the retry of #158 also asked for the type, just before. All six used builds from before the last changes of points 2 and 4. The emulator has no Android Auto, so these builds had a made-up session. The start came from `adb`, because Android refuses `am` for the Bluetooth user id. Android 13, 14, 15 and 17 were not tested.

## Artifacts

- Issue #141
- `app/src/main/kotlin/.../voice/VoiceDecisions.kt`, `VoiceButton.kt`, `VoiceCommandActivity.kt`
- `app/src/main/kotlin/.../ui/VoiceButtonRow.kt`
- `app/src/main/kotlin/.../service/UsbLinkForegroundService.kt` (`microphone`, `addMicrophone`)
- `app/src/test/kotlin/.../voice/VoiceDecisionsTest.kt`
