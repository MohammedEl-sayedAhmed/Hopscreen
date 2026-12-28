# Set the size of Android Auto from the visible part of the picture

**Ticket**: #234
**Date**: 2026-12-28
**Status**: accepted (PR for #234). A car test is still open.

## Context

- Android Auto lays its screens out in dp. dp = pixels x 160 / density, so a higher density draws everything larger.
- Android Auto offers fixed video sizes only. Hopscreen sends margins, and Android Auto draws in the part of the video that is left.
- On a 1760x720 car screen, Hopscreen asked for 1920x1080 with density 319 and a height margin of 295. The density came from all 1080 lines, but only 785 were visible. So Android Auto got 963 x 394 dp and drew everything too large.
- The visible 1920x785 was then scaled by 0.917 to fit the screen. That makes text softer.
- The [extra-wide layout](https://developers.google.com/cars/design/android-auto/design-system/layout) of Android Auto starts at 1280 dp.
- Android Auto is reported to change the density by itself below about 748 x 450 dp. We did not measure this.
- Hopscreen's own car pages already use density 213 for a short side of 720 px (`CarDisplay`).
- The help text and the guide said that a higher number makes text smaller. That was wrong.

## Options Considered

### Which pixels the density comes from

| Option | For | Against |
|--------|-----|---------|
| **The short side of the visible part** | The size in dp is the same on every screen shape. Medium keeps the old size on 16:9 screens. | Wide screens change their look after the update. |
| The short side of the whole video, as before | No change. | The more a screen is cropped, the larger everything gets. |
| A fixed width of 1280 dp | Every wide screen gets the extra-wide layout. | A tall or 16:9 screen would get very small text. |

### How the margins are set

| Option | For | Against |
|--------|-----|---------|
| **The car screen's own size when it fits inside the video, else its shape** | One video pixel is one screen pixel, so text is sharp. | Uses a width margin. A test phone accepts it, but no drive has used one yet. |
| The shape only, as before | One axis is tested in a car. | The picture is scaled on each screen that is not 1920 or 1280 px wide. |

### How the driver chooses

| Option | For | Against |
|--------|-----|---------|
| **Small, Medium, Large, and Number for a DPI** | Simple words. The number stays for exact control. | One more stored key. |
| Auto and a DPI number, as before | No new key. | A driver must know what DPI means. |

### Which size is the default

One dp is meant to be about 1/160 inch. The car does not report a physical size. So the last column is an **estimate** for the owner's 1760x720 screen, with a diagonal of about 12 inches (about 158 pixels per inch).

| Option | For | Against | One dp, estimated |
|--------|-----|---------|-------------------|
| **Small** | Closest to the meant size. The most room for the map. 1591 x 651 dp is well inside the extra-wide layout. | Drivers with a 16:9 screen see a new look. Text can be too small on a small screen. | 1/143 inch, about 12% over |
| Medium | 16:9 screens keep the old look. 1322 x 541 dp is just inside the extra-wide layout. | Everything is larger than meant. | 1/119 inch, about 34% over |

## Decision

1. The density comes from the short side of the visible part. The sizes are set at a short side of 720 px, and the density is rounded down:

   | Size | Density at 720 px | Short side in dp | 1760x720 in dp |
   |------|-------------------|------------------|----------------|
   | Small (default) | 177 | about 650 | 1591 x 651 |
   | Medium | 213 | about 541 | 1322 x 541 |
   | Large | 256 | 450 | 1100 x 450 |

2. Small is the default for every car: new installs, updates and car profiles from before this setting. The owner chose it on 2026-12-28 after a comparison of the sizes.
3. Large stops at 450 dp, because of the reported change of density below it.
4. The density stays from 80 to 640, the range of a typed number. The old range of 120 to 320 is too low for Large on 1080 lines (384), and too high for a very small screen.
5. When the car screen fits inside the video, the margins leave exactly its size: 1760x720 gets a width margin of 160 and a height margin of 360. When it does not fit, only the shape is matched, as before.
6. The margins are total pixels of both sides, and they are even numbers. A drive proved "total" for the height.
7. The new key `aa_ui_size` applies while `video_dpi_auto` is true. A driver who typed a number keeps it. For a driver who never typed one, **Number** starts from the density in use. A stored 160 counts as never typed while a size is in use, because a car profile stores that default. So a driver who did type 160, and then chose a size, also starts from the density in use.
8. "Whole picture" and "Fill the screen" send no margin, so the density comes from the whole video. "Fill the screen" then cuts the edges off, so it draws larger than the chosen size on a wide screen. With Small, a 1760x720 screen shows 474 dp of height and not 651. Medium keeps the old look for both.
9. The preview on the phone sends no margin, because it shows and touches the whole video.

## Consequences

- After the update, the look changes for every driver who never touched the setting: smaller text and more map.
- To go back, choose Medium. On 1280x720 and 1920x1080 screens, Medium is exactly the old look. On wide screens, Large is the closest to it: 450 dp, against 394 dp before on 1760x720.
- A typed number keeps its value. But with "Best fit", the same number draws everything larger on a car screen that is smaller than the video in both directions. It is about 9% on 1760x720, 20% on 1024x600 and 50% on 800x480.
- A 1024x600 screen now gets its own pixels, not a 720p picture that is scaled down.
- "Picture quality" 1080p adds no sharpness on a screen that fits inside 720p, because the visible part is the same.
- On some CarbitLink screens, one video pixel is not exactly one screen pixel. CarbitLink rounds each side of the picture down to a multiple of 16, so 600 becomes 592 and 1080 becomes 1072. The picture is then scaled by 0.987 on 1024x600, and by 0.993 on 1920x1080 and 1080x1920. The old code was not better there: 0.822 on 1024x600 and 0.993 on the other two. QDLink has scale 1 on these screens. The owner accepted this exception on 2026-12-28.
- With Large, a screen of 1920x1080 gets 800 dp of width, and a 4:3 screen gets 600 dp. We do not know if Android Auto changes the density there.
- Unit tests cover the numbers and the touch positions.
- On 2026-12-28, Android Auto 18.1 on a test phone got a 1920x1080 video with these two margins from Google's desktop head unit. It drew exactly 1760x720, in the middle of the video. So both margins are total pixels.
- Only a drive can show that the size looks right.

## Artifacts

- Issue #234
- `aa/AaServiceDiscovery.kt` (`autoMargin`, `configFromSettings`), `settings/AppSettings.kt` (`UiSize`, `autoVideoDpi`)
- `video/AaPictureGeometry.kt`, `ui/AdvancedScreens.kt`
- `AaSizeOnCarTest.kt`, `AaPictureGeometryTest.kt`
