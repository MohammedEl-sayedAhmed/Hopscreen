# Keep one car window alive, with a layer for our own screens

**Ticket**: #241, step 1 of #240
**Date**: 2026-12-28
**Status**: accepted (PR for #241). **Not tested in a car.** The switch "New car screen" is off by default.

## Context

- Hopscreen draws the car's picture in a `Presentation`, a window on a virtual display. Each change between Android Auto and a page of our own builds a new one.
- Android Auto's video then loses its surface. The decoder starts again and needs a key frame before it can show a picture.
- The new car screen (#240) puts our own bar, Home page and call strip on the car's screen. The driver opens and closes them many times in a drive, so the change must be instant and must not touch the video.

## Options Considered

### How our screens and the video share the display

| Option | For | Against |
|--------|-----|---------|
| **One window: the video at the bottom, our layer above it** | A page change only shows or hides a view. The video keeps its surface. | We must share the fingers between the two ourselves. |
| A new window for each page, as before | No change. | The video loses its surface at each change. |
| A second window above the video's window | The video's window stays as it is. | Two windows must follow each new size and each touch. Android then draws two windows, also when ours is empty. |
| Our screens and the video in one picture that we draw ourselves | Full control. | Every video picture goes through our drawing code. That cost frames before (#41). |

### Which layout the layer is for

The owner picked the layout on 2026-12-28.

| Option | For | Against |
|--------|-----|---------|
| **One bar over Android Auto's own bar** | Home, Maps, Music, Phone and Voice are always one tap away. The map keeps its full size, because our bar covers only the old bar. | It depends on Android Auto's bar: its width can change with an update. It needs the keys of #239. |
| Only a Home page around Android Auto | Simple. It does not depend on Android Auto's bar. | On the map, the driver sees two styles and has no direct way to our pages. |
| A fixed split with the map and cards | The song and the clock are always visible. | The map is never full size. A change of the split in a drive is not proven. |

### Where a call shows while the map is open

| Option | For | Against |
|--------|-----|---------|
| **A thin see-through strip over the map** | It appears at once and Android Auto does not change. | It covers a small part of the map during a call. |
| A narrower map with the call next to it | Nothing covers the map. | Android Auto must lay out its picture again at the start and at the end of each call. That is not proven, and it can break the picture. |

## Decision

1. **One window for the car link.** `LivingCarScreen` keeps one `CarWindow`. The first picture opens it, and the end of the link closes it.
2. **The video stays visible for Android, also when Home covers it.** Android destroys the surface of a hidden `SurfaceView`. So a page covers the video and never hides it.
   Android cuts our window out where only the video shows, and it updates this hole only in a layout. So a hidden part is `GONE` and never `INVISIBLE`. In a test with `INVISIBLE`, Home did not come back after the first time. For the same reason, a part must not slide or grow by an animation of its view.
3. **One surface for each Android Auto session.** Today's status pages still end the session, as before. The next session gets a new surface in the same window.
4. **A new window only for a new size or a new density.** Views keep their sizes in the old density. Everything else keeps the window:

   | What changes | What Hopscreen does |
   |---|---|
   | The page | Shows or hides a view |
   | The encoder's surface | Gives the virtual display the new surface |
   | The language | Makes our views again, at the next page change |
   | The size or the density | Makes a new window, with the same parts |

   Android reports a new size a moment after the request. The window waits for this report, so it is not made with the old size.

   Android 10 and 11 cancel a `Presentation` whose resources do not match the display. After a new size, Android hands out the old resources again, so each new window cancelled itself and the next one did the same. So `CarWindow` ignores `cancel()` before Android 12, and the views get a context with the size and the density of the display. We did not limit the new screen to Android 12, because it must become the only path and the app supports Android 10.
5. **A finger belongs to the side where it goes down, until it goes up.** `CarTouchRouter` gives the layer and the video a complete touch each. So a finger can rest on the bar while another one moves the map. A part of the layer takes touches in its whole rectangle, also where it is see-through.
6. **A part is a view, and it can hold Compose.** Compose needs a lifecycle and a saved state. An activity has both and a `Presentation` has none, so `CarWindow` brings its own.
7. **A switch in Developer tools, "New car screen", off by default.** A car link reads it once, at its start. The old code stays as it was. To remove it later, delete `AaCarPresentation`, `CarStatusPresentation` and their branch in `CarDisplay`.

## Consequences

- A page of ours can cover the map and go away, and the video goes on below it.
- While a page covers the video, the phone still decodes it. This costs power, but the newest picture shows at once.
- The first drawing of a Compose part is slow: about 1.5 s on the slow emulator, against about 0.3 s later. The next steps should make their parts before the driver needs them.
- `redraw()` gives a fresh picture for our own pages. It gives none for a still Android Auto video, with the switch on or off, because the window has a hole there. The encoder has a setting to repeat the last picture by itself.
- With the switch on, the car pages follow the app's own language. With it off, they follow the phone's language on Android 16. Android's source code says the same for Android 12 and later.
- A cancelled touch becomes one finger-up for each open finger, because Android Auto has no message for a cancel. Before, a finger could stay down for Android Auto after the car lost its end.
- Each part costs the phone one more thing to draw, but only when the part changes. So there must be no blur and no endless motion over the map.

## Evidence

All numbers in this table come from the emulator (Android 16, no graphics card). A small test app drew numbered pictures into the video surface, and an `ImageReader` took the place of the car's encoder.

| What | Switch off | Switch on |
|---|---|---|
| New pictures per second on the car, average of 4 runs of 12 s each, in a mixed order | 18.2 | 18.2 with an empty layer, 17.5 with a Compose bar |
| Android draws the window while the video plays | 0 times | 0 times with an empty layer |
| Page and back | 10 times: 10 surfaces lost | 100 times: none lost, one window |
| A page covers the video for 8 s | Not possible | The video goes on: 129 pictures drawn, against 138 without the cover |
| The four car pages and the start of Android Auto, on three screen sizes | | 13 of 15 pairs have the same pixels as with the switch off. In one pair, the clock went to the next minute between the pictures. In the other one, nearly the same number of pixels differs (13,888 against 13,470). The cause is probably the same, but we did not keep its picture. An earlier run had no difference in all 15 pairs. |
| A script of 19 touches with a pinch | | The same messages to Android Auto |

The emulator asked for 30 pictures per second and reached about 18, so it worked at its limit. An earlier run gave 17.2 with the switch off and 16.2 with it on. There, "off" always ran first and the emulator got slower during the run. This explains only a part of the difference: the first "on" run was also slower than the "off" run after it. So a difference of a few percent is not visible here.

**Android 10**, on its own emulator: the test asked for a new size within one car link.

| | Before the change in decision 4 | After |
|---|---|---|
| New windows after one new size | 2991 in about 20 s, then the app crashed | 1 |
| Picture and density of the views | | Right for 1280 x 720, for 800 x 480 with a new density, and back at 1760 x 720 |
| The "not responding" page after a new size | | The same pixels as a page that was made for this size |

The checks for covering the video, for the phone's language and for touches pass on Android 10 too.

**Not tested:**

- A car, a real phone, Android Auto itself and the real video decoder.
- Android 11 to 15. Android's source code shows the same `cancel()` in Android 11 as in Android 10.
- The phone's heat and battery, and a phone with its screen off.

**A drive must show** that the pictures per second and the delay are not worse than with the switch off. The log must have one line `new car screen: window 1`, and one `video surface created` for each Android Auto session.

## Artifacts

- Issues #241 and #240
- `video/LivingCarScreen.kt`, `CarWindow.kt`, `CarLayer.kt`, `AaVideoView.kt`, `CarTouchRouter.kt`, `AaOpenFingers.kt` and `CarDisplay.kt`
- `CarTouchRouterTest.kt`, `AaOpenFingersTest.kt` and `CarWindowShapeTest.kt`
