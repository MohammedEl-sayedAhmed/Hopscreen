# Android Auto gets a wider area, and our bar covers its own one

**Ticket**: #253, step 4 of #240
**Date**: 2026-12-28
**Status**: accepted (PR for #253). **Nobody has tried it with the real Android Auto or in a car.** The switch "New car screen" is off by default.

## Context

- Android Auto draws a bar of its own at the left of its area. Nobody can turn it off. It is 80 dp wide, measured with the real Android Auto (#239). On a 1760 x 720 screen, that is 89 px at Small and 107 at Medium.
- The build sheet puts our bar at x 0 to 120, and Android Auto's picture at x 140, y 20, with round corners.
- Our bar must hide the other one, and no part of the map.
- Android Auto offers fixed video sizes only. Margins cut the area out of the video, and Android Auto draws in the middle of it (AgDR-0027).
- One driver tested the keys for Maps, Music, Phone and the list of apps on one car (#239). All of them worked.

## Options Considered

### How the picture gets its place

| Option | For | Against |
|--------|-----|---------|
| Scale the picture of the whole screen into the smaller place | No new settings for the session. | Text gets smaller and softer. The other bar takes a part of the place. |
| Lay our bar over the left edge | The least work. | Our bar is 140 units wide with its gap, and the other one 89 to 121. So our bar hides a part of the map. |
| **Ask for an area that is wider than what shows, by the width of the other bar** | One video pixel stays one screen pixel. The map starts exactly where our bar's gap ends. | The area has a new shape. Android Auto must keep its layout in it. |

### Which density the area gets

| Option | For | Against |
|--------|-----|---------|
| The short side of the area, 680 | The rule of AgDR-0027 as it is. | The letters get 6% smaller at every size when our bar shows. |
| The short side of the screen, 720 | The letters are as large as without our bar. | At Large, the area is only 425 dp high. AgDR-0027 allows no less than 450. |
| **The short side of the screen, but never less than 450 dp of height for the area** | Small and Medium keep their letters. Large keeps the limit of AgDR-0027. | The letters get 6% smaller at Large. |

### How the ground around the picture is drawn

| Option | For | Against |
|--------|-----|---------|
| One view over the whole screen with a hole | Simple. | Android gives the whole rectangle of a view that draws to our window. It would lie over the video on each frame. It would also take every touch. |
| Round corners on the video itself | No views of ours. | A `SurfaceView` has no round corners on Android 10. |
| **Four edges and four small corners** | Only the edges of the video lie under a view of ours. | Eight views. |

## Decision

1. **The area** is as wide as what shows plus the other bar, and as high as what shows. `AaArea` calculates it from the picture that Hopscreen draws, not from the size that the car reports.
2. **The other bar is rounded up** to a full pixel, and the margins are rounded down to even numbers. So at most half a pixel of the map lies under our frame at the left, and one pixel at the right and at the bottom. This is true for a video that is not scaled. With "720p" on 1760 x 720, up to 1.5 px at the left and 2.1 px at the bottom lie under our frame, and at Medium 0.3 px of black shows at the right.
3. **The density** comes from the short side of the screen. It goes down where the area would get less than 450 dp of height. The rule is the same for every size and screen, and it changes only Large:

   | Screen | Large without our bar | Large beside our bar | Android Auto's own bar |
   |---|---|---|---|
   | 1760 x 720 and 1280 x 720 | 256 | 241 | 121 px |
   | 1024 x 600 | 213 | 201 | 101 px |
   | 800 x 480 | 170 | 161 | 81 px |

   A typed number stays as it is, because the driver chose it. So a high number can still give less than 450 dp.
4. **Only a video that is too small is scaled up**, for example "720p" on a 1760 x 720 screen. The density goes down by the same factor, so the letters keep their size.
5. **Fill and "no crop" have no effect** beside our bar. Both would show the other bar.
6. **The frame takes the touches outside the picture and none inside**, also not in the four corners.
7. **A link reads the switch "New car screen" once**, and its session gets that value. A running session of the other car screen is not taken over, because a session cannot change its area.
8. **The keys** of the pages are declared while the new car screen is on. A button looks selected only when its key went out.
9. **Maps, Phone and Voice are off until the first picture shows.** Music stays on. Before the first picture, it leads to Home, because the buttons for the music stand there.
10. **"Show Android Auto's own bar"** in Developer tools takes our bar and the smaller area away. All numbers are then as before. A change reconnects Android Auto.

## Consequences

- **The limit of 450 dp is an assumption until somebody measures it.** Android Auto is reported to change the density by itself below about 748 x 450 dp (AgDR-0027). Its own bar would then have another width, and a part of it could show beside ours. That is worse than smaller letters. If a measurement shows no change of density, Large can go back to 256.
- At Large, the area is 1143 x 451 dp on a 1760 x 720 screen, and the letters are 6% smaller than without our bar.
- A picture that is lower than 225 px gets less than 450 dp, because the density never goes below 80.
- Small is 1528 x 615 dp and Medium 1283 x 511 dp, with the other bar. So both stay just inside the extra-wide layout, which starts at 1280 dp.
- If a new version of Android Auto makes its bar wider, a black line shows at the left of the map. The switch of point 10 helps until an update.
- The bar shows the last button that the driver chose. When the driver opens another page inside Android Auto, the bar does not know it.
- Voice sends the same key as the wheel's button (AgDR-0023). That button can also open an activity that gives the microphone to a link that started on a locked phone. Our bar cannot do this, so Android Auto then hears silence.
- Voice does not leave Home, as the wheel's button does not.
- Before Android Auto runs, a change of the switch of point 10 shows with the next change of the page.
- The encoder still gets the whole screen. The bar draws only for a new minute, a new song, a change of day and night, and a tap.

## Evidence

From the emulator (Android 16, no graphics card). A check program took the place of the car and of Android Auto. It used the app's own settings for the session. Its picture has a black bar of 80 dp at the left, pink margins, and a coloured line at each edge of the map.

| What | Result |
|---|---|
| 1760 x 720, 1280 x 720, 1024 x 600 and 800 x 480, each at Small, Medium and Large | No black and no pink pixel shows. All four edges of the map show |
| The four corner pixels of the picture, in the same 12 cases | Each one reaches its own pixel of Android Auto |
| Five more touches in each case, with a mark drawn where Android Auto got them | Each mark shows under the finger |
| Touches on the bar and on the edges | None reaches Android Auto |
| A finger on Home, 20 times | The pressed look shows after 39 to 61 ms, and Home 39 to 107 ms after the finger goes up |
| 120 video pictures in 4 s, six times each | 116 to 117 reach the car with our bar, 113 to 117 without it |
| The song | Nobody reads it on the start guide or behind Android Auto's own bar |

**Not tested:** the real Android Auto, a car, a real phone.

**A drive must show** that Android Auto keeps its layout and its density in the smaller area at all three sizes, that no black line shows at the left of the map, and that each button opens its page within one second. It must also show what a second tap on the selected button does, because the key goes out again, and what the bar shows after Android Auto reconnects by itself.

## Artifacts

- Issues #253, #240 and #239, `docs/car-screen.md`
- `video/AaArea.kt`, `video/CarFrameView.kt`, `carui/CarBar.kt` and `carui/HomeDoor.kt`
- `AaAreaTest.kt`, `AaBesideBarTest.kt` and `HomeDoorTest.kt`
