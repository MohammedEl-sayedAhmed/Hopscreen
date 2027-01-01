"""A made-up phone behind a made-up USB pipe, for the tests of the fake car. No USB, no real time.

The phone follows the wire behaviour of the app's QDLink transport: one `!BIN` AppStatus block first,
an answer to each car command, a heartbeat after 1 s and then every 3 s, the whitelist message every
second from VIDEO_SUP_REQ on, and after VIDEO_CTRL the video: a config frame and a picture frame each
time. The pipe gives the car `read(timeout, size)` and `write(data, timeout)`. A read with nothing to
give moves the clock forward by its timeout."""
import heapq
import itertools
import json
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from fake_car import frames  # noqa: E402
from fake_car.car import PipeGone, WriteTimeout  # noqa: E402

PHONE_MARK = 0
CONFIG = b"\0\0\0\1\x67\x42\x00\x1f" + b"\0\0\0\1\x68\xce\x3c\x80"
WHITELIST = '{"AppID":"Mirror","FunctionID":"WhitelistAppOn","Para":{"WhitelistAppOn":1}}'
# The 18 keys of PHONE_INFO, with a made-up phone.
PHONE_INFO = {
    "PhoneWidth": 2400, "PhoneHeight": 1080, "MirrorWidth": 1600, "MirrorHeight": 720, "PhoneWidthInApp": 1760,
    "PhoneHeightInApp": 720, "MirrorWidthInApp": 1760, "MirrorHeightInApp": 720, "MirrorTypeSupport": 2, "Platform": 0,
    "PlatformVersion": "31", "Version": "1.9.8", "PhoneBrand": "Brand", "PhoneModel": "Model", "PhoneUUID": "",
    "PhoneName": "", "PhoneFeature": {"PassistMobileNum": ""}, "PhoneSystemTime": 0,
}


class Clock:
    """Time that moves only when the pipe or the car's sleep moves it."""

    def __init__(self, now=1000.0):
        self.now = now

    def __call__(self):
        return self.now

    def sleep(self, seconds):
        self.now += seconds


def app_status(sdk):
    """The phone's AppStatus block, in the layout of the app's QdFrames.appStatus."""
    return (b"!BIN" + struct.pack(">7I", 0, 512, 512, 64, 128, 128, 2) + bytes(range(32, 64))
            + struct.pack(">5I", 0, 1, 1, sdk, 2)).ljust(512, b"\0")


def video_ext(width, height, frame_rate, bit_rate, interval, encoding=3):
    """The 32-byte header of a video frame, in the layout of the app's QdFrames.videoExt."""
    return struct.pack(">HBBIIHBBIIIB3x", 32, 1, 0, width, height, 90, 1, encoding, frame_rate, bit_rate, interval, 1)


def picture(n, key):
    """A made-up access unit: a key frame has NAL type 5, any other frame has type 1."""
    return b"\0\0\0\1" + (b"\x65" if key else b"\x41") + bytes([n % 251 + 1]) * (2000 if key else 300)


class FakePhone:
    def __init__(self, clock, first_message=0.1, fps=30.0, sdk=31, encoder_delay=0.14, pause_before=None,
                 restarts=(), gone_at=None, deaf_from=None, repairs=False):
        self.clock = clock
        self.zero = clock()
        self.fps = fps
        self.sdk = sdk
        self.encoder_delay = encoder_delay
        self.pause_before = pause_before or {}  # picture number -> extra seconds before it
        self.gone_at = gone_at  # from this time on, the USB link is gone
        self.deaf_from = deaf_from  # from this time on, the phone takes no write
        self.repairs = repairs  # ticket 233, previews before ticket 282: NeedAutoConnect 0 gets AppStatus again, in the open session
        self.car_frames = []  # (time, Frame) of every car frame the phone took
        self.reads = []  # (time, size asked)
        self.video_sent = []  # the payload of each video frame, as the car should save it
        self._queue = []
        self._order = itertools.count()
        self._wire = bytearray()
        self._epoch = 0
        self._sending = 0  # the session that sends video now
        self._args = None
        self._pictures = 0
        self._key_wanted = True
        self._from_car = frames.Reader()
        self._at(first_message, self._start)
        for t in restarts:
            self._at(t, self._start)

    def at(self, t):
        return self.zero + t

    def _at(self, t, action):
        heapq.heappush(self._queue, (self.at(t), next(self._order), action))

    def _later(self, now, delay, action):
        heapq.heappush(self._queue, (now + delay, next(self._order), action))

    # --- what the phone does by itself ---

    def _start(self, now):
        """A new session: what ran before stops, then AppStatus and the heartbeat timer."""
        self._epoch += 1
        self._args = None
        self._put(app_status(self.sdk))
        self._later(now, 1.0, self._heartbeat(self._epoch))

    def _heartbeat(self, epoch):
        def beat(now):
            if epoch == self._epoch:
                self._json(frames.TYPE_CMD, '{"CMD":"HEARTBEAT"}')
                self._later(now, 3.0, beat)
        return beat

    def _whitelist(self, epoch):
        def send(now):
            if epoch == self._epoch:
                self._json(frames.TYPE_APP, WHITELIST)
                self._later(now, 1.0, send)
        return send

    def _picture(self, epoch):
        def send(now):
            if epoch != self._epoch:
                return
            self._pictures += 1
            key, self._key_wanted = self._key_wanted, False
            ext = video_ext(*self._args)
            for payload in (CONFIG, picture(self._pictures, key)):
                self.video_sent.append(payload)
                self._put(frames.frame(frames.TYPE_VIDEO, frames.FORMAT_H264, payload, ext, PHONE_MARK))
            self._later(now, 1.0 / self.fps + self.pause_before.get(self._pictures + 1, 0.0), send)
        return send

    def _json(self, msg_type, text):
        self._put(frames.frame(msg_type, frames.FORMAT_JSON, text.encode(), mark=PHONE_MARK))

    def _command(self, name, para):
        self._json(frames.TYPE_CMD, json.dumps({"CMD": name, "PARA": para}, separators=(",", ":")))

    def _put(self, data):
        self._wire += data

    # --- the pipe ---

    def _run_until(self, limit):
        """Runs the phone's timers up to `limit`. Stops at the first one that puts bytes on the wire."""
        while not self._wire and self._queue and self._queue[0][0] <= limit:
            due, _, action = heapq.heappop(self._queue)
            self.clock.now = max(self.clock.now, due)
            action(self.clock.now)

    def read(self, timeout, size=512):
        now = self.clock()
        self.reads.append((now, size))
        if self.gone_at is not None and now >= self.at(self.gone_at):
            raise PipeGone("LIBUSB_ERROR_NO_DEVICE")
        self._run_until(now + timeout)
        if not self._wire:
            self.clock.now = now + timeout
            return None
        data = bytes(self._wire[:size])
        del self._wire[:size]
        return data

    def write(self, data, timeout):
        now = self.clock()
        if self.gone_at is not None and now >= self.at(self.gone_at):
            raise PipeGone("LIBUSB_ERROR_NO_DEVICE")
        if self.deaf_from is not None and now >= self.at(self.deaf_from):
            self.clock.now = now + timeout
            raise WriteTimeout("LIBUSB_ERROR_TIMEOUT")
        for item in self._from_car.feed(data):
            self.car_frames.append((now, item))
            if item.payload_format == frames.FORMAT_JSON:
                self._on_command(now, json.loads(item.payload))

    def _on_command(self, now, msg):
        name, para = msg["CMD"], msg.get("PARA") or {}
        if name == "CAR_INFO":
            self._later(now, 0.001, lambda t: (self._command("PHONE_INFO", PHONE_INFO), self._command("UPDATE_NOTIFY", {"UpdateStatus": 5})))
        elif name == "VIDEO_SUP_REQ":
            self._later(now, 0.001, lambda t: self._command("VIDEO_SUP_RSP", {"VideoFormat": 3, "VideoSupport": 1}))
            self._later(now, 1.0, self._whitelist(self._epoch))
        elif name == "VIDEO_ARGS":
            self._args = (para["Width"], para["Height"], para["FrameRate"], para["BitRate"], para["FrameInterval"])
            self._later(now, 0.001, lambda t: self._command(
                "SPEECH_ARGS", {"EncodingType": 1, "SampleRate": 16000, "ChannelConfig": 1, "AudioFormat": 16}))
        elif name == "VIDEO_CTRL" and para.get("PlayStatus") == 1:
            self._key_wanted = True
            if self._sending != self._epoch:  # else the video runs already, and only a key frame is due
                self._sending = self._epoch
                self._later(now, self.encoder_delay, self._picture(self._epoch))
        elif name == "BT_ADDR" and para.get("NeedAutoConnect") == 0 and self.repairs:
            self._later(now, 1.0, lambda t: self._put(app_status(self.sdk)))
        elif name == "KEY_FRAME_REQ":
            self._key_wanted = True

    # --- for the checks ---

    def commands(self):
        """(seconds from the start, command name) of each JSON command the car sent."""
        return [(round(t - self.zero, 3), json.loads(f.payload)["CMD"]) for t, f in self.car_frames
                if f.payload_format == frames.FORMAT_JSON]

    def touches(self):
        """(seconds from the start, action, [(id, finger action, x, y)]) of each touch the car sent."""
        out = []
        for t, f in self.car_frames:
            if f.msg_type == frames.TYPE_TOUCH:
                action, count = struct.unpack_from(">iB", f.payload)
                fingers = [struct.unpack_from(">BBff", f.payload, 5 + 10 * n) for n in range(count)]
                out.append((round(t - self.zero, 3), action, fingers))
        return out
