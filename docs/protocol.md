# Protocol reference

This document describes how Hopscreen talks to the car. It covers the three car links in the code today:

- CarbitLink over USB (ADB over AOA, then PXC and Mirror channels)
- CarbitLink over Wi-Fi Direct (the same channels on plain TCP)
- QDLink over USB (the 5A5A JSON format, and the older `!BIN` format)

It also describes `link/CarSession.kt`, which runs one car session on top of each link.

The code is the truth. This document was checked against the code at commit `f4211e0` on 2026-12-09. When the code and this document differ, trust the code and fix this document.

Code paths are in `app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/` unless they start with `app/`.

## Evidence

Each fact has one of these sources:

| Label | Source |
|-------|--------|
| Code | The code at `f4211e0`. Every section names its files. |
| Car log | Hopscreen session logs from one QDLink car, 2026-12-04 to 2026-12-09. The logs stay outside this repo because they hold car details. |
| History | Older CarbitLink captures and a decompile of the CarbitLink head-unit app. The earlier protocol notes used them. They were not checked again. |

All car logs in hand are QDLink over USB in the 5A5A format. No car log in hand covers CarbitLink over USB, CarbitLink over Wi-Fi Direct, or a `!BIN` QDLink car. Those sections rest on the code only, plus history where marked.

Example values in message shapes are made up. They show the shape of a message, not real car data. The History notes keep the numbers that the earlier notes measured.

## Roles

- **Toward the car**, Hopscreen plays the phone side of CarbitLink or QDLink. The car's screen computer (the head unit) plays the car side.
- **Over USB**, the car is the USB host. The phone is the USB accessory (`app/src/main/AndroidManifest.xml` requires `android.hardware.usb.accessory`).
- **Toward Android Auto**, Hopscreen plays the head unit. It connects to Android Auto's head unit server on `127.0.0.1:5277` on the same phone.

## The links at a glance

| Link | Car app | How the phone finds it | Code | Framing |
|------|---------|------------------------|------|---------|
| CarbitLink over USB | CarbitLink (EasyConnection) | Accessory `Carbit` / `CarbitDriverOversea` | `link/AdbTransport.kt` | ADB packets, then PXC and Mirror messages in ADB streams |
| CarbitLink over Wi-Fi Direct | CarbitLink (EasyConnection) | Wi-Fi Direct peer, then mDNS `_EasyConn._tcp.` when the phone owns the group | `link/SocketTransport.kt`, `wireless/` | PXC and Mirror messages on TCP 10920 to 10922 |
| QDLink over USB | QDLink (Neusoft QDriveLink) | Accessory `Neusoft` / `QDriveLink` | `link/QdTransport.kt`, `link/CarTouch.kt` | 5A5A frames with JSON or H.264, or `!BIN` blocks |

QDLink over Wi-Fi is not in the code. The README says QDLink cars work over cable only.

Both accessory pairs are in `app/src/main/res/xml/accessory_filter.xml`. Android matches the strings that the car sends and offers Hopscreen.

## The car session (`link/CarSession.kt`)

`CarSession` owns one link to the car. It picks the transport, starts the H.264 encoder, draws the car screen, and starts Android Auto.

### Transport choice

- `start()` opens the USB accessory. When the accessory manufacturer is `Neusoft`, it starts `QdTransport`. Otherwise it starts `AdbTransport`.
- `startWireless()` starts `SocketTransport`.
- `AdbTransport` and `SocketTransport` get the same three channel handlers from `channels()`:

| Service | Handler |
|---------|---------|
| `tcp:10922` | `PxcChannel` |
| `tcp:10921` | `MirrorControlChannel` |
| `tcp:10920` | `MirrorDataChannel` |

`QdTransport` has no channels. It calls the same `MirrorHost` callbacks directly.

### What the session does on each callback

The transports call these `MirrorHost` methods (`link/MirrorChannels.kt`):

| Callback | When | What `CarSession` does |
|----------|------|------------------------|
| `onCaptureConfig` | CarbitLink `CONFIG_CAPTURE`, or QDLink video arguments | Starts the encoder and attaches the car screen to it. Skips the rebuild when the request did not change. Opens Android Auto once per session. |
| `onDataStreamOpen` | CarbitLink opens `tcp:10920`, or QDLink `PlayStatus` 1 | Sets the phase to `STREAMING`. Asks the encoder for a key frame. Redraws the car screen. |
| `onStartVideo` | CarbitLink `0x70` data start, or a QDLink key-frame request | Asks the encoder for a key frame. Returns false when no encoder exists. |
| `onFrameRequested` | CarbitLink `0x72` on the data stream | Answers with the next frame (pull mode). |
| `onTouch` | A touch from the car | Scales the point from the car size to the encoder size and passes it to the car screen. |
| `onKey` | A CarbitLink key event | Key 1042 (HOME) or 1044 (BACK) closes Android Auto. Other keys are only logged. |
| `onCarShowsPicture` | A QDLink key-frame request, or any touch | Sets the signal that the car shows the phone's picture (AgDR-0014). |
| `onCarCodes` | QDLink `CAR_INFO`, or CarbitLink `CLIENT_INFO` | Looks up the car's make and model. |

### Encoder settings

- The encoder size is the car size rounded down. CarbitLink rounds to a multiple of 16. QDLink rounds to an even number (`CaptureConfig.align`).
- The frame rate is `wantFps` from the capture config. When it is 0, the encoder runs at 30 frames per second.
- The bit rate is the car's request. When the car sends 0, the app uses the bit rate from Settings.

### Pull mode and push mode

The `wantFps` value in the capture config sets the mode:

- **Pull mode** (`wantFps` is 0). The car asks for each frame. The phone keeps at most 2 frames in a queue. A request with an empty queue waits for the next frame.
- **Push mode** (`wantFps` above 0). The phone writes each frame when the encoder makes it. QDLink sessions always use push mode, because `QdTransport` always passes a frame rate above 0.

Rules:

- The phone sends the codec config (SPS and PPS) as its own frame in the same write as the first frame.
- After a data stream opens, the phone drops frames until a key frame arrives.
- **Stall rule (pull mode).** A request that waits 200 ms (`ENCODER_STALL_MS`) with no frame sent gets an empty frame. The phone also redraws the car screen, so the encoder makes a new frame. It never sends an old frame again, because that makes the picture jump back.
- **Lag rule (push mode).** When the oldest queued write is older than 150 ms (`MAX_PUSH_LAG_MS`), the phone drops frames until the next key frame. Then it clears the queued video.

### Android Auto

`onCaptureConfig` opens Android Auto once per session:

1. The phone shows "Starting" on the car screen.
2. It checks that Android Auto listens on `127.0.0.1:5277`.
3. If not, the car screen shows "Waiting", and a notification asks the driver to start the head unit server. The phone checks again every 2 s.
4. If yes, the phone waits 2 s and starts the Android Auto session.

The Android Auto protocol itself is not in this document. It is in `aa/`.

## CarbitLink over USB

### USB and the ADB layer

Code: `link/AdbTransport.kt`.

1. The car sends the AOA accessory strings `Carbit` and `CarbitDriverOversea`.
2. The phone opens the accessory and waits 300 ms.
3. The phone writes a **zero kick**: 24 zero bytes. A failed write is tried again 20 ms later, up to 50 times in total.
4. If all 50 writes fail, the phone ends the session with "device not responding" and does not read.
5. The car sends `CNXN`.
6. The phone answers with its own `CNXN`.
7. The car opens the streams it needs with `OPEN`.

**`CNXN` rules:**

- `arg0` is the version. `arg1` is `maxData`. The payload is a banner text.
- The phone takes `maxData` from `arg1` when the version is `0x01000000` or `0x01000001` and `arg1` is not `0x1000`. Otherwise `maxData` is 4096.
- In the first case, the phone answers with version `0x01000001`. In the second case, it answers with `0x01000000`.
- The phone's answer has the same `maxData` and the banner `device::ro.product.name=jadbd`.
- A new `CNXN` closes all streams of the old connection.

**Packet format.** Every ADB packet has a 24-byte little-endian header, then the payload:

```text
u32 command | u32 arg0 | u32 arg1 | u32 data_length | u32 data_check | u32 magic
```

- The phone writes `data_check` as the sum of the payload bytes. It writes `magic` as `command XOR 0xFFFFFFFF`.
- The phone checks only `magic` on a received header. It skips one byte at a time until a header is valid.
- The phone writes the header and the payload as two separate writes.

**Streams:**

- The car sends `OPEN` with a service name. The phone answers `OKAY` for a known service. It answers `CLSE` for any other service.
- The phone answers each `WRTE` with `OKAY`, then passes the payload to the stream's handler.
- The phone splits its own data into chunks of at most `maxData`. It sends the next `WRTE` only after the car's `OKAY` for the last one.
- A `WRTE` for an unknown stream gets `CLSE`.

**History.** A capture showed `CNXN` with version `0x1000000` and `maxData` 16384. EIO errors on this link were seen often and are not explained. The EIO errors came with hardware and with software H.264 encoding.

### PXC control channel

Code: `link/PxcChannel.kt`, `link/CarFeatures.kt`.

The car opens `tcp:10922` twice. Each stream carries PXC messages. A PXC message has a 16-byte little-endian head, then a body:

```text
u32 cmd | u32 total (head + body) | u32 cmd XOR total | u32 extra | body
```

The phone drops all buffered bytes of a stream when the third field does not match, or when `total` is below 16.

**Channels.** The first message on a stream opens a channel. Its `cmd` is the channel ID. The phone answers with `cmd + 1`, an empty body and the same `extra`.

| Channel | ID | Use |
|---------|----|-----|
| Main | `0x00010000` | The car sends its requests. The phone answers them. |
| P2C (phone to car) | `0x00020000` | The phone sends its heartbeat. The phone never answers messages on this channel. |

**Heartbeat.** When the P2C channel opens, the phone sends `0x70000000` with an empty body on it, once every second. A code comment says that the car drops the link about 5 s after the heartbeat stops. Nobody measured this again. The car also sends `0x70000000` on the main channel. The phone answers it with `0x70000001`.

**Replies on the main channel.** Each later request gets a reply with `cmd + 1` and an empty body, with these exceptions:

| Car request | Phone reply |
|-------------|-------------|
| `0x00010010` `CLIENT_INFO` | JSON: `pxcVersion` ("1.0.2"), `phoneUUID` (built from the phone model), `phoneBrand`, `phoneModel`, `phoneOsVersion` (the SDK number as text), `phoneOs` ("android"), `token` (0), `supportH264IFrame` (true) |
| `0x00010430` GPS | JSON position: `status`, `longitude`, `latitude`, `speed`, `altitude`, `course`, `time`, and empty address fields. The reply is `{"status":false}` when "Send location to the car" is off or the phone has no fix (AgDR-0017). |
| `0x00010750` network check | `{"status":1}` when the phone has a network with internet, else `{"status":0}` |
| `0x00040010`, `0x00030030`, `0x00030020`, `0x00030040`, `0x000102B0`, and any `0x60xxxxxx` | No reply |

The phone reads these fields of `CLIENT_INFO`: `HUID`, `HUName`, `carBrand`, `carModel`, `screenType`, `supportScreenMirroring` and `supportScreenTouch`. Over Wi-Fi Direct, `CLIENT_INFO` is the first sign that the car is there.

The phone has a method to send its own P2C requests (`sendP2C`). No code calls it today.

**History: car requests seen in a capture.** These are the main-channel requests of one CarbitLink capture, with their body fields. The phone answers `CLIENT_INFO` as above, and each other request with an empty body. Which car feature each code belongs to is a guess from the field names.

| Code | Body fields |
|------|-------------|
| `0x00010010` | `HUID`, `HUName`, `bluetoothPolicy`, `btAddress`, `btName`, `btPin`, `carBrand`, `carConfig`, `channel`, `currentHUTime` |
| `0x00010690` | `usbSpeed`, `wifiSpeed` |
| `0x000103A0` | `port`, `pwd`, `userName` (an FTP-style login, use not known) |
| `0x000103E0` | `client_set`, `sn` |
| `0x00010020` | `autoChangeToBT`, `music`, `talkie`, `tts`, `vr` |
| `0x00010040` | `maxNaviIcon`, `supportFunction` |
| `0x00010370` | `key`, `value` (a long opaque value, not inspected) |
| `0x00010400` | `address`, `name`, `pin` (Bluetooth) |
| `0x00010450` | Empty body |
| `0x00010460` | `bluetooth` |

The log masks IDs and secrets in these bodies (`link/PxcLogText.kt`, `diagnostics/LogMasker.kt`).

### Mirror control channel

Code: `link/MirrorChannels.kt` (`MirrorControlChannel`, `CaptureConfig`).

The car opens `tcp:10921`. Each message has an 8-byte little-endian head, then a body:

```text
u16 type | u16 body length | i32 token | body
```

The phone writes 0 in the token of its replies. It does not read the token of a request.

| Car request | Phone reply |
|-------------|-------------|
| `0x10` `CONFIG_CAPTURE` | `0x11` with the encoder, width and height |
| `0x20` screen event (touch or key) | No reply |
| `0x30` get version | `0x31` with two `i32` values: 5002 and 1 |
| `0x40` heartbeat | `0x41`, empty |
| `0x70` data start | `0x71`, empty. `0x7F05` when no encoder exists yet. |
| Any other type | `0x7F02` (not supported) |

**`CONFIG_CAPTURE` body** (little-endian):

1. `u16 width`, `u16 height`
2. `i32 wantFps`, `i32 wantEncoder`, `i32 supportCodec`
3. `u16` lowest quality, `u16` highest quality
4. `i32 bitRate`
5. When at least 8 bytes remain, six single bytes: capture screen mode, touch mode, `orientation`, `displayId`, video type, `supportExtendProtocol`

The phone turns `wantEncoder` 0 into 1. No code uses `wantEncoder` after that.

**Reply `0x11`:** `i32` encoder, `u16` width, `u16` height. One more byte, `supportExtendProtocol`, follows only when the car sent a value other than 0. The encoder is always 2 (H.264). The width and height are the car's values rounded down to a multiple of 16.

**Repeats.** The car can send the same `CONFIG_CAPTURE` again in the middle of a session. A real log showed this about 9 s apart, with nothing changed. `CarSession` keeps the running encoder when nothing changed. A rebuild broke the picture in an earlier build.

**History: a car request.** A capture showed width 1920, height 720, `wantFps` 0, `wantEncoder` 2, bit rate 4194304, `orientation` 1, `displayId` 0, `supportExtendProtocol` 0.

### Mirror data channel

Code: `link/MirrorChannels.kt` (`MirrorDataChannel`), `link/CarSession.kt`.

- The car opens `tcp:10920`. The phone does not open it.
- The car's frame request is type `0x72`, with the same 8-byte head as the control channel. Any other type gets `0x7F02`.
- A frame on this stream is an `i32` little-endian length, then that many bytes of Annex-B H.264.
- An empty frame is 4 zero bytes (length 0).
- The phone answers one request with one frame. The first answer also carries the codec config as its own frame, in the same write.

Frame delivery follows the pull mode rules in [Pull mode and push mode](#pull-mode-and-push-mode).

### Touch and keys

Code: `link/MirrorChannels.kt`, `link/CarSession.kt`.

The car sends `0x20` screen events on the control channel. The body has at least 10 bytes, five little-endian 16-bit fields: event type, `x`, `y`, slot, key. A shorter body is ignored. The phone ignores the slot.

| Event type | Meaning |
|------------|---------|
| 1 | Touch up |
| 2 | Touch down |
| 3 | Touch move |
| 4 | Key. The key code is in the last field. |

CarbitLink touch has one finger in this code. Key 1042 (HOME) and key 1044 (BACK) close Android Auto, and the car screen shows "Android Auto is closed".

### Sequence: CarbitLink connect over USB

The code accepts the three `OPEN` requests in any order. The diagram shows one possible order.

```mermaid
sequenceDiagram
    participant Car as Car (USB host)
    participant Phone as Hopscreen (USB accessory)
    Car->>Phone: AOA strings Carbit / CarbitDriverOversea
    Note over Phone: Android offers Hopscreen. The phone opens the accessory.
    Phone->>Car: Zero kick, 24 zero bytes, after 300 ms
    Car->>Phone: CNXN (version, maxData, banner)
    Phone->>Car: CNXN (version, maxData, jadbd banner)
    Car->>Phone: OPEN tcp:10922
    Phone->>Car: OKAY
    Car->>Phone: PXC 0x00010000 opens the main channel
    Phone->>Car: PXC 0x00010001
    Car->>Phone: OPEN tcp:10922 (second stream)
    Phone->>Car: OKAY
    Car->>Phone: PXC 0x00020000 opens the P2C channel
    Phone->>Car: PXC 0x00020001
    loop Every 1 s
        Phone->>Car: PXC 0x70000000 heartbeat on P2C
    end
    Car->>Phone: PXC 0x00010010 CLIENT_INFO
    Phone->>Car: PXC 0x00010011 with phone details
    Car->>Phone: OPEN tcp:10921 (mirror control)
    Phone->>Car: OKAY
```

Each PXC message travels in an ADB `WRTE`, and each `WRTE` gets an `OKAY`. The diagram leaves these out.

### Sequence: CarbitLink video start

This flow is the same over USB and over Wi-Fi Direct. The data start must come after `CONFIG_CAPTURE`, or the phone has no encoder and answers `0x7F05`.

```mermaid
sequenceDiagram
    participant Car
    participant Phone as Hopscreen
    participant AA as Android Auto
    Car->>Phone: Control 0x10 CONFIG_CAPTURE (size, fps, bit rate)
    Note over Phone: Start the encoder. Draw the car screen into it.
    Phone->>Car: Control 0x11 (encoder 2, width, height)
    Phone->>AA: Connect to 127.0.0.1:5277 (first time only)
    Car->>Phone: OPEN tcp:10920 (data stream)
    Note over Phone: Phase STREAMING. Ask for a key frame.
    Car->>Phone: Control 0x70 data start
    Phone->>Car: Control 0x71
    loop Pull mode
        Car->>Phone: Data 0x72 frame request
        Phone->>Car: Length + H.264 frame
    end
    Note over Car,Phone: The first answer starts with the SPS/PPS frame.
    opt No frame within 200 ms
        Phone->>Car: Empty frame (length 0)
    end
```

## CarbitLink over Wi-Fi Direct

Code: `wireless/WirelessLink.kt`, `wireless/CarHello.kt`, `wireless/NearbyDevices.kt`, `link/SocketTransport.kt`, `service/UsbLinkForegroundService.kt`.

Over Wi-Fi Direct there is no ADB layer. The PXC and Mirror messages travel on plain TCP. Each TCP connection carries the same bytes as the payload of one ADB stream.

### Steps

1. The phone starts a `CarSession` first. `SocketTransport` listens on TCP 10922, 10921 and 10920.
2. The phone scans for Wi-Fi Direct peers, again every 8 s. A peer with WPS device category 7 (display) or 8 (multimedia) is marked as a car.
3. The phone picks the remembered car by its address. A peer with only the same name is offered as a suggestion.
4. The phone connects with push-button setup when the peer supports it. It lets the system pick the group owner.
5. When the group forms, the phone finds the car's address:
   - If the car owns the group, the address is the group owner's address.
   - If the phone owns the group, the phone looks for the car's mDNS service `_EasyConn._tcp.`.
6. The phone sends a **hello** to the car on TCP 10930, from its own Wi-Fi Direct address.
7. The car connects back to the phone on TCP 10922, 10921 and 10920.
8. From here, the PXC and Mirror flows are the same as over USB.

### The hello

- The hello has the 16-byte PXC head. The `cmd` is `0x70000010`. The `extra` is 0.
- The body is JSON: `{"phoneType":"Android","packageName":"<package>"}`.
- The car answers `0x70000011`. The phone only logs this answer. The car's connection back decides the result.
- A failed TCP connect is tried again 1 s later, with up to 10 tries in total. The connect timeout is 3 s. The read timeout is 5 s.
- The phone first sends Hopscreen's own package name. If the car does not connect back within 3 s, it sends CarbitLink's package name `net.easyconn.carman.wws`.
- If the car does not connect back after both, the attempt fails.

### Rules for the TCP ports

- The phone accepts a connection only on a Wi-Fi Direct interface (a name that starts with `p2p`). It closes all others.
- The session ends when the PXC connection (10922) closes.
- If the Wi-Fi Direct group is still up, the phone starts a new session and sends one more hello.

### Timeouts and reconnect

| Step | Time |
|------|------|
| Search for the car | 30 s |
| Connect after the car is found | 30 s |
| Reconnect after a link that streamed is lost | Up to 120 s. A failed attempt scans again inside this window. |

### Sequence: CarbitLink connect over Wi-Fi Direct

```mermaid
sequenceDiagram
    participant Car
    participant Phone as Hopscreen
    Note over Phone: Start a session. Listen on TCP 10922, 10921 and 10920.
    Phone->>Car: Wi-Fi Direct scan, then connect (push button)
    Car-->>Phone: Group formed
    opt The phone owns the group
        Phone->>Car: mDNS query _EasyConn._tcp.
        Car-->>Phone: Car address
    end
    Phone->>Car: TCP 10930 hello 0x70000010 (own package name)
    Car->>Phone: 0x70000011
    Car->>Phone: Connect to TCP 10922, 10921 and 10920
    Note over Car,Phone: PXC and Mirror flows as over USB
    opt No connection back within 3 s
        Phone->>Car: TCP 10930 hello 0x70000010 (CarbitLink package name)
    end
```

## QDLink over USB

Code: `link/QdTransport.kt`, `link/CarTouch.kt` (`QdTouch`), `service/UsbLinkForegroundService.kt`.

The car sends the AOA accessory strings `Neusoft` and `QDriveLink`. `CarSession` then uses `QdTransport`. This link has no ADB layer and no PXC. QDLink has two formats:

- **5A5A**: 16-byte frames that carry JSON commands, H.264 video and touch.
- **`!BIN`**: an older format in 512-byte blocks.

The phone always sends one `!BIN` AppStatus block first. It can wait with this block ([below](#bluetooth-after-the-link)). When the car's first frame is `!BIN`, the phone uses `!BIN` for video and heartbeats. A `!BIN` block in a session that started with 5A5A is logged and ignored.

All car logs in hand use 5A5A.

### 5A5A frame format

All numbers in 5A5A are big-endian. A frame has a 16-byte header, then an extension, then the payload:

| Offset | Size | Field |
|--------|------|-------|
| 0 | 4 | Magic `0x35413541` (the text "5A5A") |
| 4 | 4 | Total size: header, extension and payload, without padding |
| 8 | 2 | Extension size |
| 10 | 1 | Message type |
| 11 | 1 | The phone writes 0. Car frames in the car log carry 1. The code does not read it. |
| 12 | 1 | 0 |
| 13 | 1 | Payload format |
| 14 | 2 | 0 |

- Message types: 0 command, 1 video, 2 touch, 13 app.
- Payload formats: 1 JSON, 2 H.264.
- The phone pads each frame with zeros to a multiple of 512 bytes. In the car log, each car frame was also padded to 512 bytes.
- The reader skips zero bytes between frames. It reports other bytes before a magic as junk. It also accepts frames with no padding.
- The reader treats a header as junk when its total size is above 4 MiB, or below 16 plus the extension size. Then it searches for the next magic.

### JSON commands

A JSON command is a message of type 0 with format 1. The body is `{"CMD":"<name>","PARA":{...}}`. `PARA` can be `null`.

**Car to phone:**

| Command | Fields the code reads | Phone action |
|---------|-----------------------|--------------|
| `CAR_INFO` | `CarWidth`, `CarHeight`, `MirrorTypeReq`, `CarFeature.legal_app_watch`, `CarFactory`, `CarType`, `HUFactory`, `CarName`, `CarUUID` | Sends `PHONE_INFO` and `UPDATE_NOTIFY`. Looks up the car's make and model (AgDR-0004). |
| `VIDEO_SUP_REQ` | None | Sends `VIDEO_SUP_RSP`. Starts the app whitelist message when the car asked for it. |
| `VIDEO_ARGS` | `EncodingType`, `FrameRate`, `BitRate`, `FrameInterval` | Sends `SPEECH_ARGS`. Starts the encoder (`onCaptureConfig`). |
| `VIDEO_CTRL` | `PlayStatus` | With `PlayStatus` 1: opens the video stream (`onDataStreamOpen`). Other values do nothing. |
| `KEY_FRAME_REQ` | None | Asks the encoder for a key frame. Sets the signal that the car shows the picture. |
| `LAND_MODE_REQ` | `Orientation` | Sends `LAND_MODE_RSP`. |
| `BT_ADDR` | `BluetoothStatus`, `NeedAutoConnect` | Logs the two numbers. Sends no reply. The meaning is not documented (#131). `NeedAutoConnect` 0 is one of the two signs of a late Bluetooth connection ([below](#bluetooth-after-the-link)). |
| `HEARTBEAT` | None | Before `CAR_INFO`: sends the AppStatus block again. After `CAR_INFO`: nothing. |

The car also sends these `CAR_INFO` fields, which the code does not read: `Version`, `ProjectID`, `Platform`, `PlatformVersion`, `CarSystemTime`. `CarUUID` and `ProjectID` can identify one car.

**Phone to car:**

| Command | Fields |
|---------|--------|
| `PHONE_INFO` | `PhoneWidth`, `PhoneHeight` (the phone's long and short side), `MirrorWidth`, `MirrorHeight` (the car-shaped area that fits on the phone), `PhoneWidthInApp`, `PhoneHeightInApp`, `MirrorWidthInApp`, `MirrorHeightInApp` (the car's `CarWidth` and `CarHeight`), `MirrorTypeSupport` (the car's `MirrorTypeReq`), `Platform` 0, `PlatformVersion` (the SDK number as text), `Version` "1.9.8", `PhoneBrand`, `PhoneModel`, `PhoneUUID` "", `PhoneName` "", `PhoneFeature` `{"PassistMobileNum":""}`, `PhoneSystemTime` 0 |
| `UPDATE_NOTIFY` | `UpdateStatus` 5 |
| `VIDEO_SUP_RSP` | `VideoFormat` 3, `VideoSupport` 1 |
| `SPEECH_ARGS` | `EncodingType` 1, `SampleRate` 16000, `ChannelConfig` 1, `AudioFormat` 16. The phone sends no speech data after it. |
| `LAND_MODE_RSP` | `Orientation` (the car's value), `Authority` 1, `StatusArg` 0 |
| `HEARTBEAT` | No `PARA` |

**App whitelist.** When `CAR_INFO` has `CarFeature.legal_app_watch` 1, the phone sends a type 13 JSON message once every second, from `VIDEO_SUP_REQ` on: `{"AppID":"Mirror","FunctionID":"WhitelistAppOn","Para":{"WhitelistAppOn":1}}`. The car in the logs asks for it. No car log shows an answer from the car.

### Order of the messages

The code answers each command when it arrives. It does not check the order. The car log shows steps 1 to 5 in this order in every session:

1. Phone: AppStatus (`!BIN`).
2. Car: `CAR_INFO`. Phone: `PHONE_INFO`, `UPDATE_NOTIFY`.
3. Car: `VIDEO_SUP_REQ`. Phone: `VIDEO_SUP_RSP`.
4. Car: `VIDEO_ARGS`. Phone: `SPEECH_ARGS`, then the encoder starts.
5. Car: `VIDEO_CTRL` with `PlayStatus` 1. The phone starts to send video.
6. Car: `KEY_FRAME_REQ` with a `BT_ADDR`, when the QDLink page is open on the car. A `BT_ADDR` can also come alone, before or after it.

Steps 2 to 5 came 0.0 to 0.34 s after the link came up (AgDR-0014). Step 6 came 0.3 to 0.6 s after link-up when the QDLink page was already open. Otherwise it came when the driver opened the page, 15 to 202 s after link-up. In sessions where the driver never opened the page, step 6 did not come. More `KEY_FRAME_REQ` messages can come in the middle of a session, without `BT_ADDR`. Their meaning is not known.

### Bluetooth after the link

The numbers in the first three points come from 73 links with one car, from 10 December 2026 on.

- **`NeedAutoConnect` 0.** The phone's Bluetooth music output (A2DP) and hands-free output (SCO) both came up inside an open link 11 times. In all 11, the car sent 0, at most 1.2 s before or after A2DP. In 5 more links, only A2DP came up, 0.9 to 1.3 s after the link opened. The car sent 1, and the music was normal. So a late A2DP alone is not enough. The other 57 links have no 0. The other value is 1. It comes when the driver opens the QDLink page, also after a 0. So a 1 after a 0 is no sign that the music works again.
- **The music.** In 10 of the 11 links with a 0, the car stopped the music by itself a few seconds after its start. In the other one, a call was on and no music played.
- **Two AppStatus blocks at the start.** Two times, the app opened the accessory twice within 24 ms, so the car got two AppStatus blocks. It answered both with all its start messages, steps 2 to 5.
- **AppStatus again in an open session.** Older previews sent it after a late Bluetooth connection, 4 times in the logs until 1 January 2027. It has no proven success, and the app does not send it any more (AgDR-0026).

**The wait.** The phone can hold AppStatus back until A2DP and SCO are both up, at most until 12 s after the plug-in (`link/BluetoothWait.kt`, AgDR-0038). During the wait it reads the car's messages and sends nothing. The heartbeat and the watchdog start with AppStatus. The setting "Wait for Bluetooth before connecting to the car" controls the wait. It is on in preview builds and off in releases. **No car has shown yet that the wait keeps the music.**

**How late AppStatus can come.** It was fine 5.7 s after the car opened the link. At 19.8 s, the car answered the first messages and then stopped reading (#158). Nothing is known between the two.

When the start messages come again, the phone answers each one again. It keeps the encoder when the video values are the same. Android Auto goes on. After `VIDEO_CTRL`, the codec config and a key frame go first.

### Video frames

- Each video frame is type 1 with format 2. Its payload is one H.264 access unit in Annex-B form.
- Each video frame has a 32-byte extension (big-endian):

| Offset | Size | Value |
|--------|------|-------|
| 0 | 2 | 32 (the extension size) |
| 2 | 1 | 1 |
| 3 | 1 | 0 |
| 4 | 4 | Car width |
| 8 | 4 | Car height |
| 12 | 2 | 90 (a code comment says landscape) |
| 14 | 1 | 1 (a code comment says in-app presentation) |
| 15 | 1 | The car's `EncodingType` (3 when the car sent none) |
| 16 | 4 | The car's `FrameRate` |
| 20 | 4 | The car's `BitRate` |
| 24 | 4 | The car's `FrameInterval` |
| 28 | 1 | 1 |
| 29 | 3 | 0 |

- The phone sends the SPS and PPS as their own video frame before every frame. A code comment says QDLink 1.9.8 does the same over USB.
- The stream is always H.264. The car asks for `EncodingType` 3 and `VideoFormat` 3. What 3 means is not known.
- The encoder runs at the car's `FrameRate`, or 24 when the car sends none. It uses the car's `BitRate`, or 4,000,000 when the car sends none.
- The car size comes from `CarWidth` and `CarHeight` in `CAR_INFO`, rounded up to an even number. Without them, it is 800 x 480.
- The code does not read `Width` and `Height` in `VIDEO_ARGS`. In the car log, they were the same as `CarWidth` and `CarHeight`.
- The lag rule can drop queued video. It never drops queued commands or heartbeats.

### Touch

A touch is type 2. The code does not check the payload format. The payload is big-endian:

| Offset | Size | Field |
|--------|------|-------|
| 0 | 4 | Action, an Android `MotionEvent` action with the finger index in bits 8 to 15 |
| 4 | 1 | Finger count |
| 5 + 10 n | 1 | Finger ID |
| 6 + 10 n | 1 | Finger action: 1 down, 2 up, 3 move |
| 7 + 10 n | 4 | `x`, float32, in car screen pixels |
| 11 + 10 n | 4 | `y`, float32, in car screen pixels |

- With one finger, the finger action decides the event. The action field is the fallback.
- With more fingers, the phone uses the action field when Android accepts it. Otherwise it builds the action from the finger actions.
- The phone drops a touch that Android would refuse: more than 16 fingers, an ID above 31, or one ID twice.
- The car log shows the action values 0, 1, 5 + 256 n (another finger down) and 6 + 256 n (a finger up), with up to 3 fingers. The log counts moves but does not list them.

### Heartbeat, watchdog and reconnect

- Unless the car uses `!BIN`, the phone sends `{"CMD":"HEARTBEAT"}` every 3 s. The first goes 1 s after the link comes up, before the car says anything.
- In the car log, the car sends `{"CMD":"HEARTBEAT","PARA":null}` every 3 s.
- The phone does not check the car's heartbeat. It watches for any bytes from the car.

The watchdog ends the session in these cases:

| Case | Time |
|------|------|
| The car sent bytes before, and then nothing | 15 s |
| A write is stuck, and the car is silent for 5 s | 10 s |
| A write is stuck, and the car still sends | 20 s |
| No `CAR_INFO` (or `!BIN` Version) | 12 s after AppStatus |

The car sends no close message. Every session end in the car log was a USB read error (EIO).

After a read error, a write error or a watchdog end, the service opens the accessory again. For QDLink, it waits 6, 6, 10, 30 and then 60 s between tries. It keeps trying while the cable is in. A code comment says QDLink ignores a cable session within 6 s of the last one. For CarbitLink, it waits 2, 4, 8 and 16 s, then stops.

### Sequence: QDLink connect

```mermaid
sequenceDiagram
    participant Car as Car (USB host)
    participant Phone as Hopscreen (USB accessory)
    Car->>Phone: AOA strings Neusoft / QDriveLink
    Note over Phone: Android offers Hopscreen. The phone opens the accessory.
    opt Bluetooth is on, and an earlier link had both outputs
        Note over Phone: Wait until A2DP and SCO are up, at most until 12 s after the plug-in.
    end
    Phone->>Car: AppStatus (!BIN block)
    Car->>Phone: CAR_INFO (car size, codes, features)
    Phone->>Car: PHONE_INFO
    Phone->>Car: UPDATE_NOTIFY (UpdateStatus 5)
    loop Every 3 s, both sides
        Phone->>Car: HEARTBEAT
        Car->>Phone: HEARTBEAT
    end
    opt No CAR_INFO yet, and the car sends HEARTBEAT
        Phone->>Car: AppStatus again (up to 3 times, 2.5 s apart)
    end
```

### Sequence: QDLink video start

```mermaid
sequenceDiagram
    participant Car
    participant Phone as Hopscreen
    participant AA as Android Auto
    Car->>Phone: VIDEO_SUP_REQ (VideoFormat 3)
    Phone->>Car: VIDEO_SUP_RSP (VideoFormat 3, VideoSupport 1)
    opt legal_app_watch is 1
        loop Every 1 s
            Phone->>Car: Type 13 WhitelistAppOn
        end
    end
    Car->>Phone: VIDEO_ARGS (frame rate, bit rate, interval)
    Phone->>Car: SPEECH_ARGS
    Note over Phone: Start the encoder. Draw the car screen into it.
    Phone->>AA: Connect to 127.0.0.1:5277 (first time only)
    Car->>Phone: VIDEO_CTRL (PlayStatus 1)
    Note over Phone: Phase STREAMING. Ask for a key frame.
    loop Each encoded frame (push mode)
        Phone->>Car: Video frame with SPS/PPS
        Phone->>Car: Video frame with the access unit
    end
    Car->>Phone: KEY_FRAME_REQ when the QDLink page opens
    Car->>Phone: BT_ADDR
    Note over Phone: Ask for a key frame. The car shows the picture.
```

### The older `!BIN` format

No car log in hand uses `!BIN`. The unit tests cover it (`QdFramesTest`, `QdLoopGuardsTest`). A code comment says the layouts come from QDLink 1.5.0.

**Block.** A `!BIN` block is 512 bytes. All numbers are big-endian.

| Offset | Size | Field |
|--------|------|-------|
| 0 | 4 | The text `!BIN` |
| 4 | 4 | Type: 0 command, 1 screen, 3 head-unit message, 10 touch, 12 speech |
| 8 | 4 | Total size: the block and the data after it |
| 12 | 4 | 512 |
| 16 | 4 | 64 |
| 20 | 4 | Request size |
| 24 | 4 | Response size |
| 28 | 4 | Action. Car requests have 1. |
| 32 | 32 | In phone blocks: the bytes `0x20` to `0x3F` |
| 64 | 448 | Body |

To answer a car request, the phone copies its first 72 or 76 bytes, sets the rest to 0, and writes the answer from offset 192.

**Commands** (type 0, action 1). The command ID is at offset 68. A value is at offset 72.

| ID | Name | Phone action |
|----|------|--------------|
| 3 | Version | Reads the car size at 128 and 132. Answers with the SDK number, the phone's long and short side, and the mirror size at 192 to 208. Then sends Upgrade (ID 13, value 5). |
| 5 | LandMode | Answers with the value and 1. |
| 10 | Heartbeat | Answers with 1 when the value is 1. |
| 12 | PlayStatus | With value 1: opens the video stream. |
| 16 | CaptureSupport | Answers "yes" after 2.5 s, as if the user accepted a capture dialog. Sends the head-unit message `phoneready` after 300 ms and `phonereadynew` 300 ms later. |
| 17 | KeyFrame | Asks the encoder for a key frame. Sets the signal that the car shows the picture. |

**Screen requests** (type 1):

- Action 18 carries encoder arguments: frame rate at 64, bit rate at 68, interval at 72.
- Any other action is the capture request. It has the size at 64 and 68, the encoding at 80, and the frame rate, bit rate and interval at 180, 184 and 188. The phone answers with a speech block.
- If the car sends `PlayStatus` 1 with no capture request, the phone uses the last capture request it saw. The phone keeps it across a reopen of the link. A Version command clears it.

**Head-unit messages** (type 3). The car's message has action 1 and A6A6 text after the block. The text length is at offset 64. The phone's message has action 2, the same layout, and the text padded to 512 bytes.

The A6A6 text is ASCII:

1. `A6A6`, then a flow field (`00` from the phone, `01` from the car in a capture), then the total length as 8 hex digits
2. The app ID `QDRIVE_ASSISTANT`, behind its length as 2 hex digits
3. The logic ID, behind its length as 2 hex digits
4. The number of arguments as 2 hex digits, then each argument behind its length as 8 hex digits
5. A CRC-16/XMODEM of all the text before it, as 4 hex digits

Arguments are small JSON values, for example `{"D":0,"T":"i","V":1}` for the number 1.

| Car logic ID | Phone answer |
|--------------|--------------|
| `HUINFO` | Waits 500 ms. Sends `phoneinitok` and `NEEDUPGRADE` with 1. Starts `LEGAL_APP_ON` with 1, once every second, when the text has `legal_app_watch` 1. |
| `BTADDRESS` | Sends `BTADDRESS` with the address `00:00:00:00:00:00` |
| `CARBTADDRESS` | Sends `COMPARE_OK`. The phone always says that it is on the car's Bluetooth. |

**Video** (`!BIN`). Each frame is a 512-byte header, then the access unit padded to 512 bytes. The header is the car's capture request, with the phone's sizes, rates and frame size written in. The phone sends the SPS and PPS before each frame whose first NAL unit is not type 1. A code comment says some encoders start a key frame with an SEI or AUD unit.

**Touch** (type 10). The finger count is at 64, the event at 66, and `x` and `y` at 68 and 70, as 16-bit numbers. Event `0x8000` is down, `0x8001` is move, and any other is up. The phone reads one finger only. Where a second finger sits in this format is not known.

In `!BIN` mode the phone sends no JSON heartbeat.

### Where the code and the car log differ

| Item | Code | Car log |
|------|------|---------|
| Byte 11 of the 5A5A header | The phone writes 0 and does not read it. | Car frames carry 1. |
| Car size | Taken from `CAR_INFO` only. | `VIDEO_ARGS` also has `Width` and `Height`. They had the same values. |
| `LAND_MODE_REQ` | Handled. | Never seen. |
| App whitelist message | Sent once every second. | The car never answered it. |
| End of a session | The code waits for a read error or a watchdog case. | The car sent no close message. Every logged session end was EIO. |
| `KEY_FRAME_REQ` | Any time. | With `BT_ADDR` when the QDLink page opens. Also alone in the middle of a session. |

## History

These facts come from older captures and a decompile of the CarbitLink head-unit app. They do not describe the current code. Nobody checked them again.

- **Pull rate, 2026-11-06.** In a 134 s session on an older build, the car asked for frames about 75 to 79 times a second. That build sent the last frame again when no new frame was ready. More than half of all sent frames were repeats. The current code has no repeat path. No new measurement replaces these numbers.
- **`wantEncoder`.** Every capture had `wantEncoder` 2, and the stream was H.264. In the decompiled video type list, 2 is JPEG. So `wantEncoder` is probably a different list. Its meaning on the car side is not known.
- **Touch numbers.** In the decompiled touch list, up is 0, down is 1 and move is 2. The wire values in this code are one higher. How the car app maps one to the other is not known.
- **Wireless.** A head-unit log over CarbitLink's Wi-Fi transport showed mDNS `_EasyConn._tcp.local.` and TCP sockets. Hopscreen's Wi-Fi path has the same shape. Nobody compared them message by message.
- **Stall wait.** Code comments say that the real CarbitLink phone app also waits up to 200 ms and then sends an empty frame. No capture of the real phone app confirms this.

## Open questions

- Which car feature each PXC request code belongs to. The table above matches codes by field names only.
- What the car means by `wantEncoder` (CarbitLink), and by `EncodingType` 3 and `VideoFormat` 3 (QDLink).
- The format of the `0x00010370` value.
- Audio on any of the links. The phone does not send audio to the car. Music and calls go over the phone's Bluetooth.
- What byte 11 of a QDLink 5A5A header means.
- The meaning of `BluetoothStatus` and `NeedAutoConnect` in `BT_ADDR` (#131).
- If the car plays the music when AppStatus waits for the phone's Bluetooth, and how late AppStatus can come (#282).
- Whether a second QDLink car or another QDLink version keeps the order in this document.
- Where a second finger sits in a `!BIN` touch block.

Update this document only from the code, a car log or a capture. Do not fill a gap with a guess.

## Glossary

| Term | Meaning |
|------|---------|
| AOA | Android Open Accessory. A USB mode where the car is the host and the phone is the accessory. |
| ADB | Android Debug Bridge. Its stream protocol (`OPEN`, `OKAY`, `WRTE`, `CLSE`) carries the CarbitLink channels over USB. |
| Annex-B | The H.264 byte-stream form, where each unit starts with a start code. |
| SPS, PPS | The H.264 units that set up the decoder (codec config). |
| Key frame | A frame that the decoder can show without earlier frames. |
| Access unit | All H.264 data of one frame. |
| PXC | The CarbitLink control protocol on `tcp:10922`, with a 16-byte head. |
| P2C, C2P | Phone to car, and car to phone. |
| Mirror control, Mirror data | The CarbitLink video channels, `tcp:10921` and `tcp:10920`. |
| Pull mode | The car asks for each frame. |
| Push mode | The phone sends each frame when the encoder makes it. |
| 5A5A | The QDLink frame format, named after its magic text. |
| `!BIN` | The older QDLink block format, named after its magic text. |
| A6A6 | The text format of `!BIN` head-unit messages. |
| Wi-Fi Direct | A Wi-Fi link between two devices with no router. One device owns the group. |
| mDNS | A way to find a named service on a local network. |
| Head unit | The car's screen computer. |
