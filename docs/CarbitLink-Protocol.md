# CarbitLink Protocol Notes

Consolidated, evidence-sourced notes on how a CarbitLink car (or dongle)
and a phone talk. The real `net.easyconn` head-unit app runs on the car
side. Toward the car, Hopscreen plays the **phone** side of this protocol,
as CarbitLink's own phone app does. Toward Android Auto on the same phone
(`127.0.0.1:5277`), Hopscreen plays the head unit. Only that second link
is a head-unit role.

Every fact below cites where it came from. Nothing here is guessed -- if
we don't have a source, it's marked `UNKNOWN`. Wire facts about Hopscreen's
own behavior were last checked against the code on 2026-12-08. Older
measurements are marked as history with their date.

Code paths below are in
`app/src/main/kotlin/io/github/mohammedelsayedahmed/hopscreen/` unless
they start with `app/`.

## Sources

- **Our own code / real captures**: Hopscreen's own `link/AdbTransport.kt`,
  `link/CarSession.kt`, and real logcat captures taken from a phone running
  Hopscreen talking to a real CarbitLink dongle (`CarbitDriverOversea`).
- **`net.easyconn` decompile**: `EasyConnection.apk`, pulled directly off
  a real Jancar/AutoChips head unit (2026-11-04/05), decompiled with
  `jadx`. This is CarbitLink's *own* real head-unit app -- the car-side
  counterpart of what Hopscreen implements. Package `net.easyconn.ecsdk`
  holds its public SDK type system (`ECTypes.java`); these are the IVI
  app's own internal API enums, not necessarily the literal over-the-wire
  byte values (those are confirmed separately, from real captures).
- **Head-unit logcat** (`Reverse engineering Claude/*.txt`, kept outside
  this repo): logcat/shell dumps captured on that same real head unit
  while it was actually mirroring, over both USB-AOA and
  `EC_TRANSPORT_ANDROID_WIFI`.
- **BLECarbitlink** (`docs/protocol.md` in that external repo, GPL-3.0):
  cross-checked for the generic ADB-over-AOA transport layer. Facts
  paraphrased here, not copied.

## Layer 1: USB transport (AOA)

The car (or dongle) is the USB **host**. The phone is the USB
**accessory** (`app/src/main/AndroidManifest.xml` requires
`android.hardware.usb.accessory`). The host sends the AOA accessory strings
(`manufacturer=Carbit`, `model=CarbitDriverOversea`). Android matches them
against `app/src/main/res/xml/accessory_filter.xml` and offers Hopscreen.
The same filter holds a second pair for QDLink cars (model `QDriveLink`).
See Layer 8.

After the accessory opens, the phone side of the ADB-over-AOA link
(`link/AdbTransport.kt`) runs like this:

- The phone waits 300 ms. Then it writes a **zero kick**: 24 zero bytes to
  bulk-OUT. If the write fails, it retries up to 50 times, 20 ms apart.
  If all 50 fail, it stops with "device not responding" and does not read.
  BLECarbitlink's notes describe the same kick for this dongle family. That
  match was not re-checked against the current code.
- The head unit then sends `CNXN`. Its `arg0` is the version (`0x01000000`
  or `0x01000001`). Its `arg1` is `maxData`. Its payload is a banner text.
  The phone takes `maxData` from `arg1`, not from the payload. It does so
  only when the version is one of those two and `arg1` is not `0x1000`.
  Otherwise `maxData` is 4096.
- The phone answers `CNXN` with version `0x01000001` (or `0x01000000` in
  the old case), the same `maxData`, and the banner
  `device::ro.product.name=jadbd`.
- After `CNXN`, this is the standard ADB stream protocol: `OPEN`/`OKAY`/
  `WRTE`/`CLSE`, 24-byte headers (`command/arg0/arg1/data_length/
  data_check/magic`). The car sends `OPEN`. The phone answers `OKAY`, or
  `CLSE` for a service it does not know. The phone sends one `WRTE` per
  remote `OKAY`, in chunks of up to `maxData`, and writes header and
  payload as separate writes. Hopscreen's own implementation already
  matches BLECarbitlink's documented header/checksum facts -- no mismatch
  found when compared directly.
- Real capture: `CNXN from head unit v=0x1000000 maxdata=16384
  'host::tX9U '`. EIO (`write failed: EIO` / `ENODEV`) on this transport
  is a real, recurring, *unresolved* instability -- confirmed independent
  of app-side encoder choice (toggled hardware vs software H.264, same
  EIO behavior either way). Not yet root-caused.

## Layer 2: ADB streams used

Once `CNXN` completes, the car opens several `OPEN` streams over that
same AOA connection, each a distinct logical channel (confirmed from a
real capture). The phone accepts only these three services
(`link/CarSession.kt`, `channels()`):

| Stream (destination) | Purpose |
|---|---|
| `tcp:10922` (×2 opens) | PXC: the main channel (car-to-phone requests) and the P2C channel (phone-to-car, with the heartbeat) |
| `tcp:10921` | `MIRROR ctrl` -- binary control messages for the Mirror channel |
| `tcp:10920` | `MIRROR` data stream -- the actual encoded video. The car opens it. The phone answers the car's frame requests on it. |

(Port numbers are real, taken from our own capture; CarbitLink may use
others in other configurations -- not verified beyond what we've seen.)

## Layer 3: PXC control channel (JSON)

### Framing

Each PXC message has a 16-byte little-endian head, then a body
(`link/PxcChannel.kt`):

```
u32 cmd | u32 total (head + body) | u32 cmd XOR total | u32 extra | body
```

The phone drops the buffered bytes when `cmd XOR total` does not match
the third field, or when `total` is below 16.

### Channels

Two streams carry PXC. The first head on a stream opens a channel. Its
`cmd` is the channel id. The phone answers with `cmd + 1`, an empty body,
and the same `extra`.

- The **main channel** is opened with `0x00010000` (real capture). The car
  sends its requests here.
- The **P2C channel** (phone to car) is opened with `0x00020000`. The phone
  sends its own requests here. The phone never answers messages on this
  channel.

### Heartbeat

The phone sends `0x70000000` (empty body) on the P2C channel every second.
A code comment says the car drops the session about 5 seconds in without
it. That timing was not re-measured for this doc. The car also sends
`0x70000000` on the main channel. The phone answers it with `0x70000001`.

### What the phone answers

A later request on the main channel gets a reply with `cmd + 1` and, by
default, an empty body. Some requests get a body, and some get no reply:

| Car request | Phone reply |
|---|---|
| `0x00010010` `CLIENT_INFO` | JSON: `pxcVersion` ("1.0.2"), `phoneUUID`, `phoneBrand`, `phoneModel`, `phoneOsVersion` (the SDK number as text), `phoneOs` ("android"), `token` (0), `supportH264IFrame` (true) |
| `0x00010430` (GPS) | JSON position: `status`, `longitude`, `latitude`, `speed`, `altitude`, `course`, `time`, and empty address fields. Without a fix it sends `{"status":false}`. |
| `0x00010750` (network check) | JSON `{"status":1}` when the phone has an internet-capable network, else `{"status":0}` |
| `0x00040010`, `0x00030030`, `0x00030020`, `0x00030040`, `0x000102B0`, and any `0x60xxxxxx` | no reply |
| any other | empty body |

The GPS and network answers come from `link/CarFeatures.kt`. The GPS answer
needs the location permission.

### Examples of the car's requests

Real examples from a capture, each prefixed with a message code
(`0xXXXXXXXX`). We have not fully enumerated the codes:

```
0x00010000  PXC channel open
0x00010010  C2P {"HUID":"...", "HUName":"Android_6f01", "bluetoothPolicy":0,
             "btAddress":"", "btName":"", "btPin":"", "carBrand":"...",
             "carConfig":"...", "channel":"37204", "currentHUTime":...}
0x00010690  C2P {"usbSpeed":2048,"wifiSpeed":0}
0x000103A0  C2P {"port":11021,"pwd":"...","userName":"carbit_ec_ftp_ota"}
             -- an FTP-ish credential exchange; purpose beyond that UNKNOWN
0x000103E0  C2P {"client_set":"easy_conn","sn":"..."}
0x00010020  C2P {"autoChangeToBT":true,"music":false,"talkie":false,
             "tts":false,"vr":false}
0x00010040  C2P {"maxNaviIcon":57,"supportFunction":0}
0x00010370  C2P {"key":"content","value":"<long opaque blob>"}
             -- looks encrypted/obfuscated, not JSON; purpose UNKNOWN
0x00010400  C2P {"address":"","name":"","pin":""}       -- Bluetooth info
0x00010450  C2P (empty body)
0x00010460  C2P {"bluetooth":4130}
```

C2P means car to phone. These field names line up with
`net.easyconn.ecsdk.ECTypes` (decompiled):
`ECCarDescription` has `carBrand`/`carModel`/`carConfig`/`btName`/
`btAddress`/`btPin`/`dpi`; `ECBTServiceTransportType`, `ECCarStatusType`
etc. match the shapes above. The exact numeric message codes are
confirmed from our own capture; which SDK call produces which code is
**not** independently confirmed against the decompile (we matched by
field shape, not by tracing the dispatch code) -- treat that mapping as
likely, not proven.

## Layer 4: Mirror video channel

### Control messages

The control stream (`tcp:10921`) uses an 8-byte little-endian head, then a
body (`link/MirrorChannels.kt`):

```
u16 type | u16 length | i32 token | body
```

The phone writes `0` in the token of its replies. It does not read the
token of requests.

| Car request | Phone reply |
|---|---|
| `0x10` `CONFIG_CAPTURE` | `0x11`, with the encoder, width and height (see below) |
| `0x20` screen event (touch or key) | no reply (see Layer 5) |
| `0x30` get version | `0x31`, with two int32 values: 5002 and 1 |
| `0x40` heartbeat | `0x41`, empty |
| `0x70` data start | `0x71`, empty, or `0x7F05` when no encoder exists |
| any other | `0x7F02` (unsupported) |

### Negotiation

The car sends a `CONFIG_CAPTURE` (type `0x10`) describing what it wants,
e.g. (real capture):

```
CaptureConfig(width=1920, height=720, wantFps=0, wantEncoder=2,
              bitRate=4194304, orientation=1, displayId=0,
              supportExtendProtocol=0)
```

The body is little-endian: `u16 width`, `u16 height`, `i32 wantFps`,
`i32 wantEncoder`, `i32 supportCodec`, `u16` minimum quality, `u16` maximum
quality, `i32 bitRate`. When at least 8 bytes remain, six single bytes
follow: capture screen mode, touch mode, `orientation`, `displayId`, video
type, `supportExtendProtocol`.

The reply (`0x11`) is `i32` encoder, `u16` width, `u16` height, and one
extra byte (`supportExtendProtocol`) only when the car sent a non-zero
value. The encoder value is always `2` (H.264). The reply width and height
are the car's values rounded down to a multiple of 16.

- `wantFps=0` means **pull mode**: the car asks for each frame with a
  request, and the phone holds the request until a frame is ready.
  (`wantFps>0` is push mode -- Hopscreen supports both; real captures so
  far are all pull mode.)
- `wantEncoder`: the code reads it and turns `0` into `1`. Nothing uses
  the value after that. The reply always says encoder `2`, and the stream
  is always H.264. The field was presumably `ECVideoType` from the
  decompile (`H264=0, MPEG4=1, JPEG=2, MAX=3`), but **`wantEncoder=2`
  doesn't match `EC_VIDEO_TYPE_JPEG`'s value 2** in every capture we have,
  and the stream is H.264 either way -- so `wantEncoder` is likely a
  different enum (possibly a HW/SW encoder selector rather than codec
  type). What the car means by it is **UNKNOWN**, not confirmed.
- `CONFIG_CAPTURE` can be resent mid-session with no actual change
  (confirmed from a real log, ~9s apart, nothing touched on either end)
  -- Hopscreen must not rebuild the encoder/surface on a no-op repeat of
  this message, or it stomps the live buffer queue and looks like a
  glitch (this was a real, fixed bug).
- The **car** opens the data stream (`tcp:10920`). The phone does not open
  it. When the car sends `0x70` data start on the control stream, the phone
  answers `0x71` and asks the encoder for a key frame. The phone sends
  codec config (SPS/PPS) before the first real frame, in the same write.

### Frame format

The data stream carries one frame per car request. A frame is an int32
little-endian length followed by that many bytes of Annex-B H.264. The
codec config goes out as its own length-prefixed frame. An "empty frame"
is four zero bytes (length 0). The car's request is type `0x72`, with the
same 8-byte head as the control stream. Any other request type gets `0x7F02`.

### Pull-mode frame delivery

Once the data stream is open, the car issues frame requests (`0x72`) that
**wait until a frame is available** -- it does not poll with "none yet"
responses (confirmed from the existing pull-queue design and matches the
observed request/response pairing in every real capture).

**History: measured pull cadence** (real capture, 2026-11-06, ~134s
session, older build): frame requests arrived at **~75-79/s**,
dramatically faster than any reasonable on-screen content rate. Over that
session: `requests=9899 sent=9899 encoded=4373` -- every request got
answered, but **more than half of everything sent was a repeat of
already-sent data**, not a fresh encode, because the encoder was targeting
30fps while the car pulled far faster than that. That build resent the last
frame to fill the gap. This was the measured, log-confirmed mechanism
behind the "TV lag / repeats motion" symptom -- not a corruption bug, a
pacing mismatch. The repeat path is gone from the current code
(`link/CarSession.kt`), and no new measurement replaces these numbers.
Whether the *real* phone-side CarbitLink app also sees this pull rate is
**UNKNOWN** -- we don't have a capture of the real phone app's own encode
cadence to compare against.

### Stall fallback

If the encoder has nothing queued when a request comes in, Hopscreen holds
the request and answers it when the next frame lands. If no frame has gone
out after 200 ms (`ENCODER_STALL_MS`), it answers with an empty frame and
redraws the car screen so the encoder makes a new frame
(`link/CarSession.kt`, `scheduleStarvationCheck`). It does not resend an
old frame, because that makes the picture jump back. Code comments say the
real CarbitLink app also waits up to 200 ms and then answers with an empty
frame. We have no capture of the real phone app to confirm that.

## Layer 5: Touch and keys

The car sends touch and key events as `0x20` screen events on the control
stream. The body is at least 10 bytes, all little-endian 16-bit fields:
event type, `x`, `y`, slot, key. The phone ignores the slot. It sends no
reply.

| Event type | Meaning |
|---|---|
| 1 | touch up |
| 2 | touch down |
| 3 | touch move |
| 4 | key (the key code is in the last field) |

A touch event becomes a one-finger Android touch event. The phone scales
`x` and `y` from the car screen size to the encoder size, then passes the
event to Android Auto. Key `1042` (HOME) and key `1044` (BACK) close
Android Auto. The car screen then shows "Android Auto is closed". The
phone only logs other keys. CarbitLink's wire format has no second finger
in this code. QDLink touch can carry several fingers.

For comparison, the decompile confirms `net.easyconn`'s own touch model:

```
ECTouchEventType: EC_TOUCH_UP(0), EC_TOUCH_DOWN(1), EC_TOUCH_MOVE(2)
ECTouchMode:      EC_TOUCH_MODE_SINGLE_TOUCH(0), EC_TOUCH_MODE_MULTI_TOUCH(1),
                  EC_TOUCH_MODE_NOT_SUPPORT_TOUCH(2)
ECTouchEventData: { pointX, pointY, slot }
```

The SDK numbers for up, down and move are one lower than the wire numbers
above. This doc has not traced how the car app maps one to the other.

## Layer 6: Transport enum

```
ECTransportType: EC_TRANSPORT_ANDROID_USB_ADB(0), EC_TRANSPORT_ANDORID_USB_AOA(1),
                 EC_TRANSPORT_ANDROID_WIFI(2), EC_TRANSPORT_IOS_USB_EAP(3),
                 EC_TRANSPORT_IOS_USB_MUX(4), EC_TRANSPORT_IOS_USB_AIRPLAY(5),
                 EC_TRANSPORT_IOS_WIFI_APP(6), EC_TRANSPORT_IOS_WIFI_AIRPLAY(7)
```

Hopscreen implements the Android USB-AOA path (value `1`, Layers 1 and 2).
It also implements a wireless path over Wi-Fi Direct (Layer 7). A real
head-unit capture over `EC_TRANSPORT_ANDROID_WIFI` (value `2`) was observed
(`Logcat car carbitlink wireless.txt`, kept outside this repo): mDNS
(`_EasyConn._tcp.local.`) discovery and TCP sockets. Hopscreen's wireless
path has the same shape. This doc has not matched the two message by
message.

## Layer 7: Wireless (Wi-Fi Direct)

Over Wi-Fi Direct there is no ADB layer. The PXC and Mirror messages above
travel directly on TCP (`link/SocketTransport.kt`, `wireless/`):

1. The phone scans for Wi-Fi Direct peers. The driver picks the car. The
   phone connects to it (`wireless/WirelessLink.kt`).
2. When the group forms, the phone finds the car's address. If the car owns
   the group, the address is the group owner's. If the phone owns the
   group, the phone looks for the car's mDNS service `_EasyConn._tcp.`.
3. The phone sends a **hello** to the car on TCP 10930
   (`wireless/CarHello.kt`). It uses the same 16-byte head as PXC. The `cmd`
   is `0x70000010`. The body is JSON:
   `{"phoneType":"Android","packageName":"..."}`. The car answers
   `0x70000011`. The phone retries a failed connect up to 10 times, 1
   second apart. It sends Hopscreen's own package name first. If the car
   does not connect back within 3 seconds, it sends CarbitLink's package
   name.
4. The car connects back to the phone on TCP 10922, 10921 and 10920. These
   are the same three ports as in Layer 2. Each connection carries the same
   framing as the stream payloads of the USB path.
5. The phone accepts these connections only on Wi-Fi Direct interfaces
   (names that start with `p2p`). It refuses all others. The session ends
   when the PXC connection (10922) closes.

## Layer 8: QDLink over USB

QDLink cars use a different protocol on the same kind of USB accessory
link. `link/CarSession.kt` picks `link/QdTransport.kt` instead of
`AdbTransport.kt` when the accessory is the QDLink one (the second pair in
`accessory_filter.xml`). This transport has no ADB layer and no PXC. A
QDLink frame has a 16-byte header (magic, total size, extension size,
message type, payload format), then the extension and the payload, padded
with zeros to a multiple of 512 bytes. Message types include command,
video, touch and app. Payload formats are JSON and H.264. An older `!BIN`
format in 512-byte blocks also exists. `QdTransport` drives the same
encoder, display and touch code as the CarbitLink path. This doc does not
describe the QDLink messages further.

## What's still genuinely unknown

- The dispatch table mapping each PXC message code (`0x000103xx` etc.) to
  a named SDK call -- we matched by JSON shape, not by tracing code.
- What the car means by `wantEncoder` in `CONFIG_CAPTURE`. Hopscreen
  ignores it.
- Whether the real phone-side CarbitLink app also waits 200 ms and then
  answers with an empty frame, as code comments say. We have no capture of
  it.
- The exact structure of the `0x00010370` "content"/"value" blob -- looks
  encrypted, not inspected further.
- Audio channel framing (not captured/analyzed this pass).

Do not fill these in from guesswork -- update this file only from a new
capture or decompile finding, same rule as everywhere else in this repo.
