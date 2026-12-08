# Show "Android Auto is on your car screen" only after the car proves it

**Ticket**: #40
**Date**: 2026-12-08
**Status**: accepted (PR for #40). The owner chose the texts and the looks on a choice page. The signal rule comes from a read-only study of the test logs.

## Context

- Home said "Android Auto is on your car screen" about 0.2 s after the cable link came up. On a car with a Neusoft QDriveLink head unit, the car screen then still shows its own home page. The picture appears only after the driver opens QDLink on the car.
- Home counted the car as connected from `ATTACHED`, `STREAMING` and `RECONNECTING` (`ConnectionPhase.isCarConnected()`). `STREAMING` is set by `VIDEO_CTRL` with `PlayStatus: 1`, which the QDLink car sends within 0.3 s of link-up. It sends it also when the driver never opens QDLink.
- The phone has no other sign. The QD protocol has no frame acknowledgement. The frame counters and the transport backlog count what the phone wrote: in a session where QDLink was never opened, the phone sent 3516 frames and the backlog stayed at 0 to 1024 bytes.

## Evidence

14 QDLink sessions, all with one car (one head unit family, one build family), logs of 2026-12-04 to 2026-12-06.

| Message | Result |
|---|---|
| `VIDEO_CTRL` `PlayStatus:1`, `CAR_INFO`, `VIDEO_ARGS` | In all 14 sessions, 0.0 to 0.34 s after link-up. Includes the 2 sessions where QDLink was never opened. Useless as a sign. |
| `KEY_FRAME_REQ`, always together with `BT_ADDR` | In 12 sessions: 0.3 to 0.6 s after link-up when QDLink was already open, 15 to 202 s after link-up in the 8 sessions where it was opened late (median about 25 s). Not in the 2 sessions where QDLink was never opened. |
| First touch from the car | 2 s to 1148 s after `KEY_FRAME_REQ`. Always after it. |

Five more `KEY_FRAME_REQ` arrive in the middle of sessions, without `BT_ADDR`. Their meaning is not known. The issue's note "It sent no message when QDLink opened" is wrong: the logs show `KEY_FRAME_REQ` and `BT_ADDR` at that moment.

No log holds the wall-clock moment when the owner tapped QDLink. "QDLink opened" is inferred from the message pair, the touches that follow, and the two sessions with neither.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| **`KEY_FRAME_REQ` (QDLink) or the first touch (any car)** | Present in 12 of 12 sessions where the picture was seen, absent where it was not. A touch cannot happen unless the car shows the picture. | The evidence is one car. `KEY_FRAME_REQ` is an inferred sign, not a documented one. |
| `VIDEO_CTRL` `PlayStatus:1` or `STREAMING` | Already in the code. | Arrives at link-up in every session. This is the bug. |
| Frame counters, backlog, write success | Easy to read. | They show that the phone works, not that the car displays. |
| First touch only | Certain proof. | Late (up to 1148 s) and optional. The text would say "waiting" for a long time on a car that shows the picture. |
| `PlayStatus` or the first `0x72` pull for Carbit | Might be an earlier sign. | No Carbit log exists. Not provable from code. |

## Decision

1. A new flag `ConnectionSnapshot.carShowsPicture`, off at link-up.
2. **QDLink session:** `KEY_FRAME_REQ` (`CMD_KEY_FRAME` on `!BIN` cars) or the first touch from the car, whichever comes first, sets it.
3. **Any other link (Carbit cable, wireless):** only the first touch from the car (the mirror channel's screen events). `KEY_FRAME_REQ` does not exist on these links. The data-stream open, the data start (`0x70`) and the first pull request (`0x72`) do not count: nothing shows that they wait for the car's app.
4. The flag is cleared when the session ends (`CarSession.release`) and when a new session starts.
5. `VIDEO_CTRL` `PlayStatus:1` and `STREAMING` never set it. `STREAMING` stays as it is for the notification, the setup step and the retry logic.
6. Home, while the car is linked and the flag is off: "Connected to {car}", "Phone linked. If the car screen shows nothing, open QDLink on the car." (QDLink when the accessory manufacturer is `Neusoft` over a cable, else "the car's phone-link app"), and a moving line in the car picture with the label "Waiting for the car". Once the flag is on: today's text and picture.
7. **No exit signal.** The phone cannot see the car leave the picture (see below), so after the flag is on, Home keeps "Android Auto is on your car screen" and adds a quiet line: "Car screen shows its home page? Open QDLink."
8. Help gets a card above the old one: "Phone linked, car shows its own page".
9. Setup step 4 and the notification do not change.

The decision logic is a pure function, `linkedHome(phase, carKind, carShowsPicture)`, so a unit test covers each case.

## Consequences

- A QDLink driver who plugs in sees "Phone linked" and what to do, not a false claim.
- A car that shows the picture without a `KEY_FRAME_REQ` and without a touch (for example a Carbit or wireless car that no one touches) shows "waiting" until the first touch. This is the weaker text the owner accepted for other cars: they never get the claim before the first touch.
- No signal says that the car left the picture, and none was found in 14 sessions: no `PlayStatus:0`, no close message, only the USB error at the end. A driver who leaves QDLink keeps the claim plus the quiet hint until the session ends.
- The `KEY_FRAME_REQ` rule is tied to one car. A different QDLink version may send it at another moment.

## Open items that need a car

1. Does the car send anything when QDLink is closed or goes to the background with the cable still in? Test: open QDLink, press the car's home key, leave "Verbose protocol logging" on. If a message appears, use it as the exit signal.
2. Does the pair `KEY_FRAME_REQ` + `BT_ADDR` hold on a second car or another QDLink version?
3. The five mid-session `KEY_FRAME_REQ` without `BT_ADDR`: QDLink coming back to the front, or a decoder retry?
4. Carbit and wireless: when do `0x70`, the data stream and the first `0x72` arrive, compared with the car's app opening? A log from one Carbit car could allow an earlier sign than the first touch.
5. The owner taps QDLink and notes the time, so the next log shows the gap between the tap and `KEY_FRAME_REQ`.

## Artifacts

- Issue #40
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/link/CarPictureSignal.kt`, `link/QdTransport.kt`, `link/MirrorChannels.kt`, `link/CarSession.kt`
- `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/ui/AppState.kt` (`linkedHome`), `ui/HomeScreen.kt`, `ui/HelpScreen.kt`
- `app/src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/link/CarPictureSignalTest.kt`, `ui/AppStateTest.kt`
