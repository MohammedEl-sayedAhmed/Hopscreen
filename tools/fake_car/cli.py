"""The command line of the fake car: one scenario per run (docs/fake-car.md)."""
import argparse
import math
import sys
import time
from dataclasses import replace

from . import usb
from .car import LINK_GONE, STOPPED, Drag, FakeCar, Scenario, Tap
from .report import render

SCENARIOS = {
    "normal": "the start sequence, heartbeats and video until the time is over",
    "stops-reading": "a normal start, then the car stops reading the phone's bytes",
    "silent": "the car sends nothing: from the start, or with --after from that moment on",
    "replug": "a normal session, then the USB link is cut and opened again",
    "touch": "a normal session with a tap and a drag on the car screen",
    "late-answer": "ticket 158: after a late first message, the car takes 3 pictures and then stops",
    "late-bluetooth": "ticket 233: a normal session, then the car's Bluetooth music link comes up",
    "wait-bluetooth": "ticket 282: two links, one with the phone's Bluetooth coming up after the cable, one with it up already",
}
DURATIONS = {"normal": 30, "stops-reading": 45, "silent": 45, "replug": 20, "touch": 20, "late-answer": 45,
             "late-bluetooth": 60, "wait-bluetooth": 20}
# These scenarios cut the USB link and open it again.
REPLUGS = {"replug": 15.0, "wait-bluetooth": 20.0}
# On the test phone, the first message came 1 to 2 s after the accessory start when nothing held it back.
WAITED_S = 3.0


def _number(text):
    """A time in seconds or a place on the screen. `nan` and `inf` are numbers for float(), and a run with one never ends."""
    try:
        value = float(text)
    except ValueError:
        value = math.nan
    if not math.isfinite(value) or value < 0:
        raise argparse.ArgumentTypeError("give a number that is 0 or more")
    return value


def _count(text):
    try:
        value = int(text)
    except ValueError:
        value = -1
    if value < 0:
        raise argparse.ArgumentTypeError("give a whole number that is 0 or more")
    return value


def _numbers(count, what):
    def parse(text):
        try:
            values = [_number(v) for v in text.split(",")]
        except argparse.ArgumentTypeError:
            values = []
        if len(values) != count:
            raise argparse.ArgumentTypeError(f"give {what}, each number 0 or more")
        return values
    return parse


def _size(text):
    try:
        width, height = (int(v) for v in text.lower().split("x"))
    except ValueError:
        raise argparse.ArgumentTypeError("give the size as WIDTHxHEIGHT, for example 1760x720") from None
    if width <= 0 or height <= 0:
        raise argparse.ArgumentTypeError("the size must be above 0")
    return width, height


def _usb_id(text):
    try:
        vid, pid = (int(v, 16) for v in text.split(":"))
    except ValueError:
        raise argparse.ArgumentTypeError("give the USB ID as VID:PID in hex, for example 18d1:4ee7") from None
    return vid, pid


def _page(text):
    if text == "open":
        return 0.0
    if text == "never":
        return None
    try:
        return _number(text)
    except argparse.ArgumentTypeError:
        raise argparse.ArgumentTypeError("give open, never, or a number of seconds that is 0 or more") from None


def parser():
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--serial", help="the adb serial of the phone. Not needed when one phone is connected")
    common.add_argument("--usb", type=_usb_id, metavar="VID:PID", help="the USB ID of the phone in its normal mode, in place of --serial")
    common.add_argument("--duration", type=_number, metavar="S", help="how long the car runs, in seconds")
    common.add_argument("--size", type=_size, default=(1760, 720), metavar="WxH", help="the car screen (default 1760x720)")
    common.add_argument("--fps", type=int, default=60, help="the frame rate that the car asks for (default 60)")
    common.add_argument("--bitrate", type=int, default=3_801_600, help="the bit rate that the car asks for (default 3801600)")
    common.add_argument("--page", type=_page, default=0.0, metavar="open|never|S",
                        help="the QDLink page on the car: open at link-up (default), never, or opened S seconds after the first picture")
    common.add_argument("--bt-status", type=int, default=0, metavar="N", help="BluetoothStatus in the car's BT_ADDR message (default 0)")
    common.add_argument("--need-auto-connect", type=int, choices=(0, 1), default=1, help="NeedAutoConnect in the car's BT_ADDR message (default 1)")
    common.add_argument("--save-video", metavar="FILE", help="write the H.264 stream to this file")
    common.add_argument("--stay", action="store_true", help="leave the phone in accessory mode at the end")
    common.add_argument("--wait", type=_number, default=10.0, metavar="S", help="how long to wait for the accessory device (default 10)")
    common.add_argument("--verbose", action="store_true", help="print every message, with its JSON text")

    top = argparse.ArgumentParser(prog="fake_car", description="Plays a QDLink car on the USB cable, so the phone side can be tested with no car.")
    sub = top.add_subparsers(dest="scenario", required=True, metavar="scenario")
    for name, text in SCENARIOS.items():
        p = sub.add_parser(name, parents=[common], help=text, description=text)
        if name in ("stops-reading", "silent"):
            p.add_argument("--after", type=_number, default=5.0 if name == "stops-reading" else None, metavar="S",
                           help="seconds after the first picture" + (" (default 5)" if name == "stops-reading" else " (default: silent from the start)"))
        if name == "stops-reading":
            p.add_argument("--no-heartbeats", action="store_true", help="the car also stops sending")
        if name in REPLUGS:
            p.add_argument("--after", type=_number, default=REPLUGS[name], metavar="S",
                           help=f"seconds of each session before the cut (default {REPLUGS[name]:g})")
            p.add_argument("--gap", type=_number, default=3.0, metavar="S", help="seconds between the cut and the next start (default 3)")
            p.add_argument("--times", type=_count, default=1, help="how many cuts (default 1)")
        if name == "touch":
            p.add_argument("--tap", type=_numbers(2, "a tap as X,Y"), action="append", metavar="X,Y", help="a tap at this point of the car screen")
            p.add_argument("--drag", type=_numbers(4, "a drag as X1,Y1,X2,Y2"), action="append", metavar="X1,Y1,X2,Y2", help="a drag between two points")
            p.add_argument("--touch-after", type=_number, default=2.0, metavar="S", help="seconds after the first picture (default 2)")
        if name == "late-bluetooth":
            p.add_argument("--after", type=_number, default=10.0, metavar="S", help="seconds after the first picture (default 10)")
        if name == "late-answer":
            p.add_argument("--limit", type=_number, default=10.0, metavar="S",
                           help="the car's limit in seconds between the accessory start and the phone's first message (default 10; 0 makes every start late)")
    return top


def scenario(args):
    """The car's plan for the parsed command line."""
    width, height = args.size
    sc = Scenario(name=args.scenario, duration=args.duration if args.duration is not None else DURATIONS[args.scenario],
                  width=width, height=height, frame_rate=args.fps, bit_rate=args.bitrate, page_opens=args.page,
                  bluetooth_status=args.bt_status, need_auto_connect=args.need_auto_connect)
    if args.scenario == "stops-reading":
        sc.stop_reading_after = args.after
        sc.heartbeats_after_stop = not args.no_heartbeats
    elif args.scenario == "silent":
        sc.answers = args.after is not None
        sc.silent_after = args.after
    elif args.scenario == "late-bluetooth":
        sc.bluetooth_after = args.after
    elif args.scenario == "touch":
        taps = [Tap(*t) for t in args.tap or []]
        drags = [Drag(*d) for d in args.drag or []]
        if not taps and not drags:
            taps = [Tap(width / 2, height / 2)]
            drags = [Drag(width * 0.25, height / 2, width * 0.75, height / 2)]
        sc.touches = tuple(taps + drags)
        sc.touch_after = args.touch_after
    elif args.scenario == "late-answer":
        sc.late_limit = args.limit
    elif args.scenario == "wait-bluetooth":
        sc.waited_from = WAITED_S
    return sc


CUT_TEXT = {
    "normal": "the phone left accessory mode, as after a pulled cable",
    "accessory": "the phone stayed in accessory mode",
    "gone": "the phone did not come back on its USB port",
}


def _cut(link, clock, sleep):
    """Cuts a link. Returns the text of what the phone did, and whether the user stopped the wait for it.
    The reset is done by then and the link is closed, so the caller must drop the link in both cases."""
    try:
        return CUT_TEXT[link.cut(clock=clock, sleep=sleep)], False
    except KeyboardInterrupt:
        return "the user stopped the tool before the phone came back", True


def run(args, connect, out=print, clock=time.monotonic, sleep=time.sleep, open_file=open):
    """Runs the scenario and prints a report for each link. `connect()` opens a link to the phone.
    Returns the process exit code."""
    plan = scenario(args)
    rounds = args.times + 1 if args.scenario in REPLUGS else 1
    video = open_file(args.save_video, "wb") if args.save_video else None
    link = None
    stopped = False
    try:
        for n in range(1, rounds + 1):
            last = n == rounds
            link = connect()
            car = FakeCar(link.pipe, plan if last else replace(plan, duration=args.after), clock=clock, sleep=sleep,
                          accessory_started=link.accessory_started, video_out=video, log=out, verbose=args.verbose)
            stats = car.run()
            stopped = stats.end_reason == STOPPED
            if stats.end_reason.startswith(LINK_GONE):
                link.close()
                link = None
            cut = not last and link is not None and not stopped
            if cut:
                stats.end_reason = "replug: the tool cut the USB link with a port reset"
                # The link leaves the variable first: the cut closes it, and the end of the run must not cut it again.
                cutting, link = link, None
                text, stopped = _cut(cutting, clock, sleep)
                stats.event(clock(), f"after the reset, {text}")
            out("")
            out(render(stats, plan.name if rounds == 1 else f"{plan.name}, link {n} of {rounds}"))
            if not cut or stopped:
                break
            out("")
            sleep(args.gap)
    finally:
        if video:
            video.close()
        if link is not None and args.stay:
            link.close()
            out("the phone stays in accessory mode (--stay)")
        elif link is not None:
            text, stopped_in_cut = _cut(link, clock, sleep)
            stopped = stopped or stopped_in_cut
            out(f"end: USB port reset, {text}")
    return 130 if stopped else 0


def main(argv=None):
    args = parser().parse_args(argv)
    try:
        with usb.Libusb() as lib:
            def connect():
                return usb.connect(lib, serial=args.serial, usb_id=args.usb, wait=args.wait, log=print)
            return run(args, connect)
    except usb.UsbError as e:
        print(f"fake_car: {e}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("fake_car: stopped by the user", file=sys.stderr)
        return 130
