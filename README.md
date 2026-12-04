<p align="center">
  <a href="#download"><img src="docs/social-preview.png" alt="Hopscreen: your phone, on the big screen. Android Auto on CarbitLink and QDLink car screens." width="100%" /></a>
</p>

<p align="center">
  <a href="https://github.com/MohammedEl-sayedAhmed/Hopscreen/stargazers"><img src="https://img.shields.io/github/stars/MohammedEl-sayedAhmed/Hopscreen?style=flat&color=111214" alt="Stars" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/MohammedEl-sayedAhmed/Hopscreen?color=111214" alt="License: GPL-3.0" /></a>
</p>

Hopscreen brings Android Auto to cars whose screen only supports CarbitLink (also called EasyConnection) or QDLink phone mirroring.

The app runs on your phone. It starts a local Android Auto session and sends it to the car, over a USB cable or wirelessly over Wi-Fi Direct. Touches on the car screen go back to Android Auto.

## Download

Hopscreen has no release yet. Until the first one, build it from source (see [Building](#building)). Releases will appear on the [Releases](../../releases) page, and the app checks for updates by itself.

If Hopscreen works in your car, star this repo. It helps other owners find it.

## Screenshots

<p align="center">
  <img src="docs/screenshots/android-auto-starting.webp" alt="Android Auto starting on the screen of a 2026 Geely Emgrand" width="480" />
</p>
<p align="center"><sub>2026 Geely Emgrand (head unit EC-KY-4350).</sub></p>
<p align="center">
  <img src="docs/screenshots/home-searching.png" alt="The home screen while it looks for the car" height="280" />
  <img src="docs/screenshots/home-connected.jpg" alt="The home screen when connected, with Android Auto on the car screen" height="280" />
</p>
<p align="center"><sub>Phone screenshots from AA Bridge 1.3.0, before the rename. New ones come with the Hopscreen redesign.</sub></p>

## Will it work in my car?

Hopscreen uses the same car link as AA Bridge 1.3.0, so these AA Bridge results apply:

- **Tested:** 2026 Geely Emgrand (Egypt, head unit EC-KY-4350), over cable and wireless. One other CarbitLink head unit over cable. A 2026 Geely Emgrand with QDLink over cable.
- **Reported working by owners:** Geely Atlas Pro 2023 (CarbitLink, cable), Livan X3 Pro (CarbitLink), Chery Tiggo 8 (QDLink), BAIC BJ30 and Changan CS35 Plus.
- **Likely to work:** cars from Geely, Chery, Jetour, BAIC, JAC, GAC and Proton whose screen has CarbitLink, EasyConnection or a "phone link" app. This list comes from adapter listings and owner guides, not from our own tests.
- **Tried it in your car?** Open an [issue](../../issues) with the car model and year, the name of the phone-link app on the car screen, cable or wireless, and whether it worked.

## What you need

- An Android 10 or newer phone with Android Auto
- A car whose screen has CarbitLink, EasyConnection or QDLink
- A USB data cable, or Wi-Fi turned on for wireless

## Setup

If AA Bridge is on the phone, uninstall it first. Both apps answer the same car, so they must not run at the same time.

The app walks you through this the first time:

1. Allow notifications, location and the microphone.
2. Turn on Android Auto developer mode: open Android Auto settings and tap Version 10 times.
3. Start Android Auto's server: tap ⋮, then Start head unit server.
4. Connect to your car:
   - **Cable:** plug the phone into the car's USB port, then choose Hopscreen and Always.
   - **Wireless:** tap Connect without a cable, then tap your car. Keep the car screen on the phone-link page.

## Every drive

- **Cable:** plug in. Android Auto opens on the car screen by itself.
- **Wireless:** open Hopscreen. It finds your car and connects. You can close the app after that.

Plugging in the cable while connected wirelessly switches over without restarting Android Auto. Music, navigation voice and calls play through the phone's Bluetooth to the car, so keep the phone paired with the car.

## If something goes wrong

- **"Android Auto needs a tap":** Android Auto's server stops when the phone restarts. Tap the notification, then ⋮ and Start head unit server.
- **Stuck on "Starting…":** go to Settings → Apps → Android Auto → Force stop, then start the server again.
- **The QDLink app opens instead:** go to Settings → Apps → QDLink → Open by default, clear it, then plug in again and choose Hopscreen.
- **Can't find your car:** make sure the car screen is on and showing the phone-link page, Wi-Fi is on, and the phone is close by.

## Known limits

- Android Auto's developer mode is not an official feature, so an Android Auto update can break it.
- QDLink cars work over cable only.

## Building

Needs JDK 17 and the Android SDK.

```bash
./gradlew assembleDebug
```

Release builds are signed only when `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword) is in the project root. It is gitignored.

## Credits

Hopscreen is based on [AA Bridge](https://github.com/alimorgaan/AA-Bridge) by Ali Morgan, which is based on [CarAALink](https://github.com/JObersi10/CarAALink) by JObersi10. The Android Auto head unit certificate comes from aasdk, see [PROVENANCE.md](app/src/main/assets/aa/PROVENANCE.md).

## License

GPL-3.0, see [LICENSE](LICENSE).

Android Auto is a trademark of Google LLC. Hopscreen is not affiliated with Google or the makers of CarbitLink or QDLink.
