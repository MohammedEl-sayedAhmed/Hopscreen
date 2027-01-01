"""The car side of a QDLink session in the JSON (5A5A) format.

The car answers each phone message when it arrives, as the recorded head unit does (docs/protocol.md,
"Order of the messages"): AppStatus gets CAR_INFO, PHONE_INFO gets VIDEO_SUP_REQ, VIDEO_SUP_RSP gets
VIDEO_ARGS, SPEECH_ARGS gets VIDEO_CTRL with PlayStatus 1. Then the car reads the video. When its
QDLink page is open, it asks for a key frame and sends BT_ADDR. It sends a heartbeat every 3 s.

The engine has one thread. It talks to a pipe with `read(timeout, size)` and `write(data, timeout)`, and
it takes its clock from outside, so the unit tests run it against a made-up phone with no USB.
Every car value here is made up."""
import heapq
import itertools
import json
import time
from dataclasses import dataclass

from . import frames
from .report import Stats

# Gaps of the recorded head unit, rounded. The phone does not depend on them.
CAR_INFO_S = 0.005
VIDEO_SUP_REQ_S = 0.005
VIDEO_ARGS_S = 0.003
VIDEO_CTRL_S = 0.1
KEY_FRAME_S = 0.11  # after the first picture, when the QDLink page is already open
BT_ADDR_S = 0.006
HEARTBEAT_S = 3.0
# A tap is down and up; a drag has a move about every 70 ms.
TAP_S = 0.09
MOVE_S = 0.07
DRAG_S = 0.6
GESTURE_GAP_S = 1.0

PHONE_SILENT_S = 5.0
POLL_S = 0.05
# A timer counts as due this close before its time, so a rounding error in the clock costs no extra turn of the loop.
EARLY_S = 1e-6
WRITE_TIMEOUT_S = 0.25
# How a run can end early.
LINK_GONE = "the USB link went away"
STOPPED = "stopped by the user"
QUIET = ("HEARTBEAT", "WhitelistAppOn", "video", "video config", "touch move")


class PipeGone(Exception):
    """The USB link is gone: the cable is out, or the phone left accessory mode."""


class WriteTimeout(Exception):
    """The phone did not take a write in time: nothing reads on its side."""


@dataclass(frozen=True)
class Tap:
    x: float
    y: float


@dataclass(frozen=True)
class Drag:
    x1: float
    y1: float
    x2: float
    y2: float


@dataclass
class Scenario:
    """What the car does. The defaults are a normal session."""
    name: str = "normal"
    duration: float = 30.0
    width: int = 1760
    height: int = 720
    frame_rate: int = 60
    bit_rate: int = 3_801_600
    frame_interval: int = 2
    # Seconds after the first picture at which the driver opens the QDLink page; 0: it is open at link-up; None: never.
    page_opens: float | None = 0.0
    # False: the car sends nothing at all.
    answers: bool = True
    # Seconds after the first picture at which the car stops sending. It goes on reading.
    silent_after: float | None = None
    # Seconds after the first picture at which the car stops reading.
    stop_reading_after: float | None = None
    heartbeats_after_stop: bool = True
    # Ticket 158: when the phone's first message comes later than this after the accessory start,
    # the car answers the start, takes `late_pictures` pictures and then stops reading and sending.
    late_limit: float | None = None
    late_pictures: int = 3
    touches: tuple = ()
    touch_after: float = 2.0
    # The two numbers of BT_ADDR. The recorded car sends 0 or 1 in each.
    bluetooth_status: int = 0
    need_auto_connect: int = 1
    # Ticket 233: seconds after the first picture at which the car's Bluetooth music link comes up. The car then sends
    # BT_ADDR with NeedAutoConnect 0.
    bluetooth_after: float | None = None
    # Ticket 282: a first message later than this after the accessory start shows that the phone waited. None: no verdict.
    waited_from: float | None = None


def car_info(scenario):
    """CAR_INFO in the recorded key order. The codes, the ID and the project ID are made up."""
    return {
        "Version": "9.9", "ProjectID": "0" * 32, "CarUUID": "000000X00000001", "CarName": "", "CarType": "XYZ",
        "CarFactory": "999", "HUFactory": "998", "Platform": 0, "PlatformVersion": "", "CarSystemTime": 1700000000,
        "CarWidth": scenario.width, "CarHeight": scenario.height, "MirrorTypeReq": 2, "CarFeature": {"legal_app_watch": 1},
    }


def video_args(scenario):
    return {"Width": scenario.width, "Height": scenario.height, "EncodingType": 3, "FrameRate": scenario.frame_rate,
            "BitRate": scenario.bit_rate, "FrameInterval": scenario.frame_interval}


def bt_addr(scenario, need_auto_connect=None):
    """BT_ADDR with a made-up address (the locally administered bit is set). The meaning of the two numbers is not known (#131)."""
    return {"BluetoothStatus": scenario.bluetooth_status, "BluetoothAddr": "02:00:00:00:00:01",
            "NeedAutoConnect": scenario.need_auto_connect if need_auto_connect is None else need_auto_connect}


def gesture_steps(gesture):
    """(seconds from the start of the gesture, name, frame) for each touch message of a tap or a drag."""
    if isinstance(gesture, Tap):
        return [
            (0.0, "touch down", frames.touch(frames.ACTION_DOWN, [(0, frames.FINGER_DOWN, gesture.x, gesture.y)])),
            (TAP_S, "touch up", frames.touch(frames.ACTION_UP, [(0, frames.FINGER_UP, gesture.x, gesture.y)])),
        ]
    moves = round(DRAG_S / MOVE_S)
    steps = [(0.0, "touch down", frames.touch(frames.ACTION_DOWN, [(0, frames.FINGER_DOWN, gesture.x1, gesture.y1)]))]
    for i in range(1, moves + 1):
        x = gesture.x1 + (gesture.x2 - gesture.x1) * i / moves
        y = gesture.y1 + (gesture.y2 - gesture.y1) * i / moves
        steps.append((i * MOVE_S, "touch move", frames.touch(frames.ACTION_MOVE, [(0, frames.FINGER_MOVE, x, y)])))
    steps.append(((moves + 1) * MOVE_S, "touch up", frames.touch(frames.ACTION_UP, [(0, frames.FINGER_UP, gesture.x2, gesture.y2)])))
    return steps


class FakeCar:
    """One run of the car on one accessory link. `run()` returns the statistics."""

    def __init__(self, pipe, scenario, clock=time.monotonic, sleep=time.sleep, accessory_started=None,
                 video_out=None, log=None, verbose=False):
        self.pipe = pipe
        self.sc = scenario
        self.clock = clock
        self.sleep = sleep
        self.video_out = video_out
        self.verbose = verbose
        self._log = log
        self.stats = Stats(clock() if accessory_started is None else accessory_started)
        self.stats.accessory_started = accessory_started
        self.reader = frames.Reader()
        self.reading = True
        self.sending = scenario.answers
        self.late = False
        self._timers = []
        self._order = itertools.count()
        self._heartbeat_due = None
        self._last_rx = None
        self._phone_silent = False
        self._start_pictures = 0
        self._page_open = False
        self._page_planned = False
        self._again_since = None  # when the last AppStatus came that followed a picture
        self._again_video_ctrl = None  # when the car answered it with VIDEO_CTRL

    # --- the loop ---

    def run(self):
        end = self.clock() + self.sc.duration
        try:
            while True:
                now = self.clock()
                if now >= end - EARLY_S:
                    return self._finish(now, f"duration reached ({self.sc.duration:g} s)")
                self._tick(now)
                wait = max(min(self._next_due(now), end - now, POLL_S), 0.001)
                if self.reading:
                    # One chunk for a new frame, then the rest of that frame in one read, as its header gives the size.
                    data = self.pipe.read(wait, self.reader.missing or frames.CHUNK)
                    if data:
                        self._on_bytes(data)
                else:
                    self.sleep(wait)
        except PipeGone as e:
            return self._finish(self.clock(), f"{LINK_GONE}: {e}")
        except KeyboardInterrupt:
            return self._finish(self.clock(), STOPPED)

    def _finish(self, now, reason):
        self.stats.junk_bytes = self.reader.junk
        self.stats.end_reason = reason
        self.stats.ended = now
        return self.stats

    def _after(self, now, delay, action):
        heapq.heappush(self._timers, (now + delay, next(self._order), action))

    def _next_due(self, now):
        due = [self._timers[0][0]] if self._timers else []
        if self._heartbeat_due is not None:
            due.append(self._heartbeat_due)
        return min(due) - now if due else POLL_S

    def _tick(self, now):
        while self._timers and self._timers[0][0] <= now + EARLY_S:
            heapq.heappop(self._timers)[2](now)
        if self._heartbeat_due is not None and now >= self._heartbeat_due - EARLY_S:
            self._send(now, "HEARTBEAT", frames.command("HEARTBEAT"))
            self._heartbeat_due = now + HEARTBEAT_S
        if self.reading and not self._phone_silent and self._last_rx is not None and now - self._last_rx >= PHONE_SILENT_S:
            self._phone_silent = True
            self._event(now, f"no bytes from the phone for {PHONE_SILENT_S:g} s (the last came at "
                             f"{self.stats.rel(self._last_rx):.3f} s): the phone closed its session, or it cannot write")

    # --- car to phone ---

    def _send(self, now, name, data, text=""):
        if not self.sending:
            return
        try:
            self.pipe.write(data, WRITE_TIMEOUT_S)
        except WriteTimeout:
            self.stats.writes_not_taken += 1
            if self.stats.writes_not_taken <= 3:
                self._event(now, f"the phone did not take {name}: nothing reads on its side")
            return
        self.stats.to_phone[name] += 1
        self.stats.bytes_written += len(data)
        self._line(now, "car to phone", name, text)

    def _command(self, now, name, para=None):
        self._send(now, name, frames.command(name, para), frames.command_text(name, para))

    def _open_page(self, now):
        """The QDLink page is open on the car: it asks for a key frame, then says its Bluetooth state."""
        self._page_open = True
        self._page_planned = False
        self._command(now, "KEY_FRAME_REQ")
        self._after(now, BT_ADDR_S, lambda t: self._command(t, "BT_ADDR", bt_addr(self.sc)))
        if self._heartbeat_due is not None:
            self._heartbeat_due = now + HEARTBEAT_S

    def _send_video_args(self, now):
        self._command(now, "VIDEO_ARGS", video_args(self.sc))
        # The recorded car counts its 3 s from its first VIDEO_ARGS.
        if self._heartbeat_due is None:
            self._heartbeat_due = now + HEARTBEAT_S

    def _send_video_ctrl(self, now):
        self._command(now, "VIDEO_CTRL", {"PlayStatus": 1})
        self._again_video_ctrl = now if self._again_since is not None else None

    # --- phone to car ---

    def _on_bytes(self, data):
        now = self.clock()
        self.stats.bytes_read += len(data)
        if self._phone_silent:
            self._phone_silent = False
            self._event(now, f"the phone sends again, after {now - self._last_rx:.1f} s of silence")
        self._last_rx = now
        for item in self.reader.feed(data):
            self._on_item(now, item)
            if not self.reading:
                break  # the car stopped: what the phone sent after that stays unread

    def _on_item(self, now, item):
        if isinstance(item, frames.BinBlock):
            sdk = frames.app_status_sdk(item.data)
            if sdk is None:
                self._seen(now, "!BIN block")
            else:
                self._seen(now, "AppStatus")
                self._on_app_status(now, sdk)
        elif item.payload_format == frames.FORMAT_JSON:
            self._on_json(now, item)
        elif item.msg_type == frames.TYPE_VIDEO:
            self._on_video(now, item)
        else:
            self._seen(now, f"type {item.msg_type}")

    def _seen(self, now, name, text=""):
        if self.stats.first_message is None:
            self.stats.first_message = now
            self.stats.first_message_name = name
        self.stats.from_phone[name] += 1
        self._line(now, "phone to car", name, text)

    def _on_app_status(self, now, sdk):
        st = self.stats
        self._again_since = now if st.first_picture is not None else None
        self._again_video_ctrl = None
        st.new_phone_start()
        self._start_pictures = 0
        self._event(now, f"phone start {st.phone_starts}: AppStatus, Android SDK {sdk}")
        if st.phone_starts == 1 and self.sc.late_limit is not None:
            waited = now - st.zero
            self.late = waited > self.sc.late_limit
            verdict = (f"late, so the car stops after {self.sc.late_pictures} pictures" if self.late
                       else "in time, so this is a normal session")
            self._event(now, f"the first message came {waited:.3f} s after the accessory start, "
                             f"limit {self.sc.late_limit:g} s: {verdict}")
        if st.phone_starts == 1 and self.sc.waited_from is not None:
            took = now - st.zero
            verdict = "the phone waited" if took > self.sc.waited_from else "the phone did not wait"
            before = sum(st.from_phone.values()) - 1
            self._event(now, f"the first message came {took:.3f} s after the accessory start: {verdict}. "
                             f"Messages before AppStatus: {before}")
        self._after(now, CAR_INFO_S, lambda t: self._command(t, "CAR_INFO", car_info(self.sc)))

    def _on_json(self, now, item):
        text = item.payload.decode("utf-8", "replace")
        try:
            msg = json.loads(text)
        except ValueError:
            msg = None
        if not isinstance(msg, dict):
            self._seen(now, "unreadable JSON")
            return
        if item.msg_type == frames.TYPE_APP:
            self._seen(now, str(msg.get("FunctionID") or "app message"), text)
            return
        if item.msg_type != frames.TYPE_CMD:
            self._seen(now, f"type {item.msg_type} JSON", text)
            return
        name = str(msg.get("CMD") or "command with no name")
        self._seen(now, name, text)
        if name == "PHONE_INFO":
            self._after(now, VIDEO_SUP_REQ_S, lambda t: self._command(t, "VIDEO_SUP_REQ", {"VideoFormat": 3}))
        elif name == "VIDEO_SUP_RSP":
            self._after(now, VIDEO_ARGS_S, self._send_video_args)
        elif name == "SPEECH_ARGS":
            self._after(now, VIDEO_CTRL_S, self._send_video_ctrl)

    def _on_video(self, now, item):
        st = self.stats
        st.video_bytes += len(item.payload)
        if self.video_out is not None:
            self.video_out.write(item.payload)
        if st.first_video is None:
            st.first_video = now
            st.video_header = frames.video_header(item.ext)
        types = frames.nal_types(item.payload)
        if types[:1] == [frames.NAL_SPS]:
            self._seen(now, "video config")
            return
        self._seen(now, "video")
        first_of_run = st.first_picture is None
        key = frames.NAL_KEY in types
        if key and self._again_video_ctrl is not None:
            # A phone that starts from nothing sends no picture before VIDEO_CTRL. An open session goes on with its video.
            kept = f"{self._start_pictures} pictures came before it" if self._start_pictures else "no picture came before it"
            self._event(now, f"key frame {now - self._again_since:.3f} s after AppStatus {st.phone_starts}, "
                             f"{now - self._again_video_ctrl:.3f} s after VIDEO_CTRL; {kept}")
            self._again_since = self._again_video_ctrl = None
        st.picture(now, key)
        self._start_pictures += 1
        if first_of_run:
            self._event(now, "first picture")
            self._plan_scenario(now)
        # A late car never shows the picture: the recorded one sent no KEY_FRAME_REQ and no BT_ADDR.
        if self._start_pictures == 1 and not self.late and self.sc.page_opens is not None and not self._page_planned:
            self._page_planned = True
            self._after(now, KEY_FRAME_S if self._page_open or not self.sc.page_opens else self.sc.page_opens, self._open_page)
        if self.late and self._start_pictures == self.sc.late_pictures:
            self.reading = False
            self.sending = False
            st.reading_stopped = now
            self._event(now, f"the car took {self.sc.late_pictures} pictures, then it stopped reading and sending")

    # --- the scenario ---

    def _plan_scenario(self, now):
        sc = self.sc
        if sc.silent_after is not None:
            self._after(now, sc.silent_after, self._go_silent)
        if sc.stop_reading_after is not None:
            self._after(now, sc.stop_reading_after, self._stop_reading)
        if sc.bluetooth_after is not None:
            self._after(now, sc.bluetooth_after, self._bluetooth_connects)
        at = sc.touch_after
        for gesture in sc.touches:
            steps = gesture_steps(gesture)
            self._after(now, at, lambda t, g=gesture: self._event(t, f"touch: {g}"))
            for offset, name, data in steps:
                self._after(now, at + offset, lambda t, n=name, d=data: self._send(t, n, d))
            at += steps[-1][0] + GESTURE_GAP_S

    def _bluetooth_connects(self, now):
        self._event(now, "the car's Bluetooth music link came up: BT_ADDR with NeedAutoConnect 0")
        self._command(now, "BT_ADDR", bt_addr(self.sc, need_auto_connect=0))

    def _go_silent(self, now):
        self.sending = False
        self._event(now, "the car stopped sending. It still reads")

    def _stop_reading(self, now):
        self.reading = False
        self.stats.reading_stopped = now
        self.sending = self.sending and self.sc.heartbeats_after_stop
        self._event(now, "the car stopped reading. " + ("It still sends heartbeats" if self.sending else "It sends nothing"))

    # --- the live log ---

    def _event(self, now, text):
        self.stats.event(now, text)
        if self._log:
            self._log(f"{self.stats.rel(now):9.3f} s  {text}")

    def _line(self, now, direction, name, text):
        if self._log and (self.verbose or name not in QUIET):
            self._log(f"{self.stats.rel(now):9.3f} s  {direction}: {text if self.verbose and text else name}")
