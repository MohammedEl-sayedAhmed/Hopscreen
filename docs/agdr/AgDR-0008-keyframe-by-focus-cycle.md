# Ask the phone for a keyframe with a video focus cycle

**Ticket**: #83
**Date**: 2026-12-06
**Status**: accepted (PR for #83)

## Context

- A lost piece of a video message leaves the phone's video decoder with no picture until Android Auto sends its next keyframe. In the car log of 2026-12-06 that wait was 35-55 s.
- #83 needs the picture back within a few seconds when a video frame is lost, and when the decoder shows nothing while video data keeps coming.
- Android Auto has no message that asks for a keyframe. Public head unit sources show only one working lever.

## Sources

- `headunit-revived`, file `decoder/video/KeyframeCycleEscalationPolicy.kt` (repository state of 2026-12-05). The text reports its own measurements on one head unit and one phone:
  - A video focus gain alone (PROJECTED, unsolicited) fired 419 times and did not bring a keyframe sooner.
  - An `UpdateUiConfigRequest` changed nothing about the video (16 of 16).
  - `VIDEO_FOCUS_NATIVE_TRANSIENT` costs the same as `VIDEO_FOCUS_NATIVE`.
  - A release (NATIVE) followed by a regain (PROJECTED, unsolicited) gives a keyframe 0.52-0.78 s after the release.
- `headunit-revived`, files `decoder/video/WarmRelaunchKeyframePolicy.kt` and `aap/AapControl.kt`: the gap between release and regain is 400 ms. The phone answers the release with a video sink stop.
- `headunit-revived`, `KeyframeCycleEscalationPolicy.kt`: releasing focus across a healthy stream is a known cause of a permanent slow picture on some phone and head unit pairs. That project allows 3 cycles for each session and one for each 60 s.
- `mrmees/open-android-auto`, `docs/interactions/04-channel-lifecycle.md`: the focus modes are PROJECTED (1) and NATIVE (2).
- `aasdk` and `openauto` contain no keyframe request.

## Options Considered

| Option | For | Against |
|--------|-----|---------|
| Detect and log only | No risk to the stream | The freeze stays 35-55 s |
| Send a focus gain alone | One message, no stream restart | Measured as no use in the source above |
| **Focus cycle: NATIVE, 400 ms, PROJECTED (unsolicited)** | The only measured lever; keyframe in about 1 s | Restarts the video stream; has a known risk on some pairs |
| Restart the decoder and replay the cached keyframe | No protocol message | The cached keyframe is old, and later frames do not refer to it |

## Decision

- Ask for a keyframe with the focus cycle, only when the picture is already lost.
- Two events ask: the message assembler dropped data on the video channel, and the decoder shows no new frame for 2 s while frames go in.
- Neither event asks before the decoder has shown its first frame. A stream that is still starting does not need a restart.
- The wait after a request is 3 s. It doubles for each request that the picture did not answer, up to 30 s. A recovery resets it.
- The upstream source limits its cycles because a release across a healthy stream once caused a lasting slow picture on some pairs. This app also has a limit: at most 3 cycles in any 10 minutes, and 3 s from a recovery to the next request, so two cycles never overlap. A request that the budget refuses is noted in the log once for each 30 s.
- Every request and every recovery goes to the activity log with its time.
- The session handler ends the session on a `VIDEO_FOCUS_REQUEST` in NATIVE mode (the driver's Exit). Our own NATIVE release could provoke such a request. For the time from the release until 2 s after the PROJECTED message, the handler logs the request and stays PROJECTED. The window ends 2 s after the retake. If the retake never goes out, it ends 3.5 s after the start. Outside the window the old behaviour stays.
- The logic is in `KeyframeRecoveryPolicy`, which has no clock and no Android types. A unit test drives it with a fake clock.

## Consequences

- The cycle restarts the video stream on the phone side. If one phone and car pair reacts badly, the car test shows it as a slow or frozen picture right after a `KEYFRAME request` line.
- The numbers above come from another project and another phone. The car test of #83 is the first measurement on this app.
- The phone's reply to the release (a video sink stop) is only logged. The app does not act on it.
- The sources do not show that the phone sends a `VIDEO_FOCUS_REQUEST` after our release. The window is a guard against that case. The cost: a real Exit request from the driver, inside that short window, does not end the session.
- If the car test shows that the cycle does not help, remove the request and keep the detection and the log lines.
